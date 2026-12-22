package in.gov.nmc.eauction.common.crypto;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaCertStore;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.CMSSignedDataGenerator;
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

class DscVerificationServiceTest {

    static {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @TempDir
    Path tempCaDir;

    @Test
    void verifiesRealPkcs7CmsSignatureWithCcaRootAndSerialBinding() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);

        // 1. Create Test CCA Root CA Certificate
        KeyPair rootKp = kpg.generateKeyPair();
        X500Name rootDn = new X500Name("CN=Test Indian CCA Root CA, O=CCA India, C=IN");
        Instant now = Instant.now();
        JcaX509v3CertificateBuilder rootBuilder = new JcaX509v3CertificateBuilder(
                rootDn,
                BigInteger.valueOf(1),
                Date.from(now.minus(1, ChronoUnit.DAYS)),
                Date.from(now.plus(365, ChronoUnit.DAYS)),
                rootDn,
                rootKp.getPublic());
        JcaX509ExtensionUtils extUtils = new JcaX509ExtensionUtils();
        rootBuilder.addExtension(Extension.basicConstraints, true, new BasicConstraints(true));
        rootBuilder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign));
        ContentSigner rootSigner = new JcaContentSignerBuilder("SHA256withRSA")
                .setProvider("BC").build(rootKp.getPrivate());
        X509Certificate rootCert = new JcaX509CertificateConverter()
                .setProvider("BC").getCertificate(rootBuilder.build(rootSigner));

        Files.write(tempCaDir.resolve("cca-root.cer"), rootCert.getEncoded());

        // 2. Create Class-3 Leaf Signing Certificate issued by Test CCA Root
        KeyPair leafKp = kpg.generateKeyPair();
        X500Name leafDn = new X500Name("CN=DMC Nashik Municipal Corp, serialNumber=ABCDE1234F, O=NMC, C=IN");
        BigInteger leafSerial = new BigInteger("1A2B3C4D", 16);
        JcaX509v3CertificateBuilder leafBuilder = new JcaX509v3CertificateBuilder(
                rootDn,
                leafSerial,
                Date.from(now.minus(1, ChronoUnit.HOURS)),
                Date.from(now.plus(90, ChronoUnit.DAYS)),
                leafDn,
                leafKp.getPublic());
        leafBuilder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        leafBuilder.addExtension(Extension.keyUsage, true,
                new KeyUsage(KeyUsage.digitalSignature | KeyUsage.nonRepudiation));
        leafBuilder.addExtension(Extension.authorityKeyIdentifier, false,
                extUtils.createAuthorityKeyIdentifier(rootCert));
        X509CertificateHolder leafHolder = leafBuilder.build(rootSigner);
        X509Certificate leafCert = new JcaX509CertificateConverter()
                .setProvider("BC").getCertificate(leafHolder);

        // 3. Produce Detached PKCS#7 / CMS Signature over canonical payload
        String payload = "{\"auctionId\":1,\"tenderNo\":\"NMC/PNC/2026/001\"}";
        CMSSignedDataGenerator gen = new CMSSignedDataGenerator();
        ContentSigner leafSigner = new JcaContentSignerBuilder("SHA256withRSA")
                .setProvider("BC").build(leafKp.getPrivate());
        gen.addSignerInfoGenerator(new JcaSignerInfoGeneratorBuilder(
                new JcaDigestCalculatorProviderBuilder().setProvider("BC").build())
                .build(leafSigner, leafCert));
        gen.addCertificates(new JcaCertStore(List.of(leafCert, rootCert)));

        CMSSignedData cms = gen.generate(
                new CMSProcessableByteArray(payload.getBytes(StandardCharsets.UTF_8)),
                false);
        String pkcs7Base64 = Base64.getEncoder().encodeToString(cms.getEncoded());

        CryptoService crypto = new CryptoService("", new ObjectMapper());
        DscVerificationService service = new DscVerificationService(
                crypto,
                "development",
                tempCaDir.toString(),
                true,
                false);

        // Verify valid PKCS#7 + CCA Chain + Serial Binding
        var result = service.verifyOrSimulate(
                payload, pkcs7Base64, "PKCS7_CMS", "1A2B3C4D", "ABCDE1234F");
        assertEquals("PKCS7_CMS", result.mode());
        assertEquals("1A2B3C4D", result.serialHex());
        assertTrue(result.ccaChainVerified());
        assertTrue(result.signerSubject().contains("DMC Nashik Municipal Corp"));

        // Mismatched serial must reject with 403
        assertThrows(ResponseStatusException.class,
                () -> service.verifyOrSimulate(payload, pkcs7Base64, "PKCS7_CMS", "DEADBEEF"));
        assertThrows(ResponseStatusException.class,
                () -> service.verifyOrSimulate(
                        payload, pkcs7Base64, "PKCS7_CMS", "1A2B3C4D", "ABCDE1234G"));

        // Tampered payload must reject with 400
        assertThrows(ResponseStatusException.class,
                () -> service.verifyOrSimulate("{\"auctionId\":999}", pkcs7Base64, "PKCS7_CMS", "1A2B3C4D"));

        // Aadhaar eSign must not be accepted as verified without an ESP integration.
        var esignException = assertThrows(
                ResponseStatusException.class,
                () -> service.verifyOrSimulate(payload, "OTP-TXN-998877", "AADHAAR_ESIGN", null));
        assertEquals(501, esignException.getStatusCode().value());

        DscVerificationService revocationRequired = new DscVerificationService(
                crypto,
                "development",
                tempCaDir.toString(),
                true,
                true);
        assertThrows(ResponseStatusException.class,
                () -> revocationRequired.verifyOrSimulate(payload, pkcs7Base64, "PKCS7_CMS"));

        DscVerificationService productionRequiresRevocation = new DscVerificationService(
                crypto,
                "production",
                tempCaDir.toString(),
                true,
                false);
        assertThrows(ResponseStatusException.class,
                () -> productionRequiresRevocation.verifyOrSimulate(payload, pkcs7Base64, "PKCS7_CMS"));

        Path emptyCaDir = Files.createDirectory(tempCaDir.resolve("empty-ca"));
        DscVerificationService productionWithoutTrustStore = new DscVerificationService(
                crypto,
                "production",
                emptyCaDir.toString(),
                false,
                false);
        var trustStoreException = assertThrows(
                ResponseStatusException.class,
                () -> productionWithoutTrustStore.verifyOrSimulate(payload, pkcs7Base64, "PKCS7_CMS"));
        assertEquals(503, trustStoreException.getStatusCode().value());
    }
}
