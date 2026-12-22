package in.gov.nmc.eauction.common.crypto;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.Security;
import java.security.cert.CertPathBuilder;
import java.security.cert.CertStore;
import java.security.cert.CertificateFactory;
import java.security.cert.CollectionCertStoreParameters;
import java.security.cert.PKIXBuilderParameters;
import java.security.cert.PKIXRevocationChecker;
import java.security.cert.TrustAnchor;
import java.security.cert.X509CertSelector;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import org.bouncycastle.asn1.x500.RDN;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cms.CMSProcessableByteArray;
import org.bouncycastle.cms.CMSSignedData;
import org.bouncycastle.cms.SignerInformation;
import org.bouncycastle.cms.SignerInformationStore;
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.util.Store;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DscVerificationService {
    private static final Logger log = LoggerFactory.getLogger(DscVerificationService.class);

    private final CryptoService crypto;
    private final String appEnv;
    private final String ccaCertsDir;
    private final boolean requireCcaChain;
    private final boolean checkRevocation;

    static {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    public DscVerificationService(
            CryptoService crypto,
            @Value("${app.env:development}") String appEnv,
            @Value("${app.dsc.cca-certs-dir:}") String ccaCertsDir,
            @Value("${app.dsc.require-cca-chain:false}") boolean requireCcaChain,
            @Value("${app.dsc.check-revocation:false}") boolean checkRevocation) {
        this.crypto = crypto;
        this.appEnv = appEnv;
        this.ccaCertsDir = ccaCertsDir;
        this.requireCcaChain = requireCcaChain;
        this.checkRevocation = checkRevocation;
    }

    public record DscVerifyResult(
            String signatureHash,
            String signerSubject,
            String mode,
            String serialHex,
            String issuerSubject,
            String validFrom,
            String validTo,
            boolean ccaChainVerified,
            boolean revocationChecked
    ) {}

    public DscVerifyResult verifyOrSimulate(
            String canonicalPayload,
            String pkcs7SignatureBase64,
            String signatureMode) {
        return verifyOrSimulate(canonicalPayload, pkcs7SignatureBase64, signatureMode, null);
    }

    /**
     * Verifies a detached Base64 PKCS#7/CMS Class-3 DSC signature using BouncyCastle,
     * validates X.509 validity, KeyUsage, configured identity bindings, and CCA trust.
     * Development simulation is permitted only outside production; Aadhaar eSign remains
     * unavailable until a real ESP response verifier is configured.
     */
    public DscVerifyResult verifyOrSimulate(
            String canonicalPayload,
            String pkcs7SignatureBase64,
            String signatureMode,
            String expectedSerialHex) {
        return verifyOrSimulate(canonicalPayload, pkcs7SignatureBase64, signatureMode, expectedSerialHex, null);
    }

    public DscVerifyResult verifyOrSimulate(
            String canonicalPayload,
            String pkcs7SignatureBase64,
            String signatureMode,
            String expectedSerialHex,
            String expectedPan) {
        String payloadDigest = crypto.sha256Hex(canonicalPayload);

        if ("DEV_SIMULATED".equalsIgnoreCase(signatureMode)) {
            if (isProduction()) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Simulated DSC signing is disabled in production");
            }
            String simHash = crypto.sha256Hex("DEV-CLASS3-DSC|" + payloadDigest);
            return new DscVerifyResult(
                    simHash,
                    "CN=DEV-CLASS3-DSC-TEST, O=NMC Development, C=IN",
                    "DEV_SIMULATED",
                    "DEV0001",
                    "CN=NMC Dev Test CA, C=IN",
                    null,
                    null,
                    false,
                    false);
        }

        if ("AADHAAR_ESIGN".equalsIgnoreCase(signatureMode)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_IMPLEMENTED,
                    "Aadhaar eSign verification is unavailable until an approved ESP integration is configured");
        }

        if (pkcs7SignatureBase64 == null || pkcs7SignatureBase64.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Class-3 DSC PKCS#7 signature is required");
        }

        try {
            byte[] cmsBytes = Base64.getDecoder().decode(pkcs7SignatureBase64.trim());
            CMSSignedData cms = new CMSSignedData(
                    new CMSProcessableByteArray(canonicalPayload.getBytes(StandardCharsets.UTF_8)),
                    cmsBytes);
            Store<X509CertificateHolder> certStore = cms.getCertificates();
            SignerInformationStore signers = cms.getSignerInfos();
            if (signers.size() != 1) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "DSC signature must contain exactly one signer");
            }

            List<X509Certificate> embeddedCerts = convertAllCertificates(certStore);

            for (SignerInformation signer : signers.getSigners()) {
                @SuppressWarnings("unchecked")
                Collection<X509CertificateHolder> matches = certStore.getMatches(signer.getSID());
                if (matches.isEmpty()) {
                    continue;
                }
                X509CertificateHolder holder = matches.iterator().next();
                X509Certificate cert = new JcaX509CertificateConverter()
                        .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                        .getCertificate(holder);

                cert.checkValidity();
                validateSigningKeyUsage(cert);

                boolean verified = signer.verify(
                        new JcaSimpleSignerInfoVerifierBuilder()
                                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                                .build(cert));
                if (!verified) {
                    continue;
                }

                if (expectedPan != null && !expectedPan.isBlank()) {
                    validateCertificatePan(cert, expectedPan);
                }

                String serialHex = normalizeSerial(cert.getSerialNumber().toString(16));
                if (expectedSerialHex != null && !expectedSerialHex.isBlank()) {
                    String expectedNorm = normalizeSerial(expectedSerialHex);
                    if (!expectedNorm.equalsIgnoreCase(serialHex)) {
                        throw new ResponseStatusException(
                                HttpStatus.FORBIDDEN,
                                "Signing DSC serial (" + serialHex
                                        + ") does not match registered officer DSC serial (" + expectedNorm + ")");
                    }
                }

                boolean ccaVerified = validateCcaChain(cert, embeddedCerts);
                String sigHash = crypto.sha256Hex(pkcs7SignatureBase64.trim());
                boolean revocationVerified = ccaVerified && isRevocationRequired();

                return new DscVerifyResult(
                        sigHash,
                        cert.getSubjectX500Principal().getName(),
                        "PKCS7_CMS",
                        serialHex,
                        cert.getIssuerX500Principal().getName(),
                        cert.getNotBefore().toInstant().toString(),
                        cert.getNotAfter().toInstant().toString(),
                        ccaVerified,
                        revocationVerified);
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Class-3 DSC signature");
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "DSC PKCS#7 verification failed: " + ex.getMessage());
        }
    }

    private void validateSigningKeyUsage(X509Certificate cert) {
        boolean[] ku = cert.getKeyUsage();
        if (ku == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "DSC certificate must declare digitalSignature or nonRepudiation KeyUsage");
        }
        boolean digitalSig = ku.length > 0 && ku[0];
        boolean nonRepudiation = ku.length > 1 && ku[1];
        if (!digitalSig && !nonRepudiation) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "DSC certificate KeyUsage does not permit digitalSignature/nonRepudiation");
        }
    }

    private void validateCertificatePan(X509Certificate cert, String expectedPan) {
        String certificatePan = extractPan(cert);
        String normalizedExpected = normalizePan(expectedPan);
        if (certificatePan == null || normalizedExpected == null) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "DSC certificate does not contain a valid PAN identity");
        }

        byte[] expectedHash = crypto.sha256Hex(normalizedExpected).getBytes(StandardCharsets.US_ASCII);
        byte[] certificateHash = crypto.sha256Hex(certificatePan).getBytes(StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(expectedHash, certificateHash)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "DSC certificate PAN does not match the registered bidder");
        }
    }

    private String extractPan(X509Certificate cert) {
        // Indian DSC identity profiles encode the holder PAN in the X.500 serialNumber attribute.
        RDN[] serialNumberRdns = X500Name.getInstance(cert.getSubjectX500Principal().getEncoded())
                .getRDNs(BCStyle.SERIALNUMBER);
        if (serialNumberRdns.length != 1 || serialNumberRdns[0].getFirst() == null) {
            return null;
        }
        return normalizePan(IETFUtils.valueToString(serialNumberRdns[0].getFirst().getValue()));
    }

    private String normalizePan(String pan) {
        if (pan == null) {
            return null;
        }
        String normalized = pan.trim().toUpperCase(Locale.ROOT);
        return normalized.matches("^[A-Z]{5}[0-9]{4}[A-Z]$") ? normalized : null;
    }

    private boolean validateCcaChain(X509Certificate leafCert, List<X509Certificate> embeddedCerts) {
        boolean requireChain = isCcaChainRequired();
        boolean requireRevocation = isRevocationRequired();
        Set<TrustAnchor> trustAnchors = loadTrustedCcaRoots();
        if (trustAnchors.isEmpty()) {
            if (requireChain || requireRevocation) {
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "CCA trust store is required for certificate-chain and revocation validation");
            }
            return false;
        }

        try {
            X509CertSelector selector = new X509CertSelector();
            selector.setCertificate(leafCert);
            PKIXBuilderParameters params = new PKIXBuilderParameters(trustAnchors, selector);
            params.setRevocationEnabled(requireRevocation);

            CertStore intermediates = CertStore.getInstance(
                    "Collection",
                    new CollectionCertStoreParameters(embeddedCerts),
                    BouncyCastleProvider.PROVIDER_NAME);
            params.addCertStore(intermediates);

            CertPathBuilder builder = CertPathBuilder.getInstance("PKIX", BouncyCastleProvider.PROVIDER_NAME);
            if (requireRevocation) {
                PKIXRevocationChecker revChecker = (PKIXRevocationChecker) builder.getRevocationChecker();
                revChecker.setOptions(EnumSet.of(PKIXRevocationChecker.Option.PREFER_CRLS));
                params.addCertPathChecker(revChecker);
            }
            builder.build(params);
            return true;
        } catch (Exception ex) {
            if (requireChain || requireRevocation) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Indian CCA certificate-chain or revocation validation failed");
            }
            log.debug("CCA chain check did not match trust store: {}", ex.getMessage());
            return false;
        }
    }

    private Set<TrustAnchor> loadTrustedCcaRoots() {
        Set<TrustAnchor> anchors = new HashSet<>();
        if (ccaCertsDir == null || ccaCertsDir.isBlank()) {
            return anchors;
        }
        Path dir = Path.of(ccaCertsDir);
        if (!Files.isDirectory(dir)) {
            return anchors;
        }
        try (Stream<Path> files = Files.list(dir)) {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            for (Path p : files.toList()) {
                String name = p.getFileName().toString().toLowerCase();
                if (Files.isRegularFile(p)
                        && (name.endsWith(".cer") || name.endsWith(".crt") || name.endsWith(".pem"))) {
                    byte[] bytes = Files.readAllBytes(p);
                    X509Certificate root = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(bytes));
                    anchors.add(new TrustAnchor(root, null));
                }
            }
        } catch (Exception ex) {
            anchors.clear();
            if (isCcaChainRequired() || isRevocationRequired()) {
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Unable to load the configured CCA trust store");
            }
            log.warn("Failed loading CCA root certificates from {}: {}", ccaCertsDir, ex.getMessage());
        }
        return anchors;
    }

    private boolean isCcaChainRequired() {
        return requireCcaChain || isProduction();
    }

    private boolean isRevocationRequired() {
        return checkRevocation || isProduction();
    }

    private boolean isProduction() {
        return "production".equalsIgnoreCase(appEnv) || "prod".equalsIgnoreCase(appEnv);
    }

    private List<X509Certificate> convertAllCertificates(Store<X509CertificateHolder> certStore) throws Exception {
        List<X509Certificate> list = new ArrayList<>();
        JcaX509CertificateConverter converter = new JcaX509CertificateConverter()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME);
        for (X509CertificateHolder holder : certStore.getMatches(null)) {
            list.add(converter.getCertificate(holder));
        }
        return list;
    }

    public static String normalizeSerial(String serial) {
        if (serial == null) return "";
        return serial.replaceAll("[:\\s-]", "").replaceFirst("^0+(?!$)", "").toUpperCase();
    }
}
