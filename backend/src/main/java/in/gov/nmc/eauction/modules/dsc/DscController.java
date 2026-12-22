package in.gov.nmc.eauction.modules.dsc;

import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.crypto.CryptoService;
import in.gov.nmc.eauction.common.crypto.DscVerificationService;
import in.gov.nmc.eauction.common.crypto.DscVerificationService.DscVerifyResult;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/dsc")
public class DscController {
    private final DscVerificationService dscService;
    private final CryptoService crypto;
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final StringRedisTemplate redis;
    private final String bridgeWsUrl;
    private final String bridgeWssUrl;

    public DscController(
            DscVerificationService dscService,
            CryptoService crypto,
            JdbcTemplate jdbc,
            AuditService audit,
            StringRedisTemplate redis,
            @Value("${app.dsc.bridge-ws-url:ws://localhost:8080}") String bridgeWsUrl,
            @Value("${app.dsc.bridge-wss-url:wss://localhost:8080}") String bridgeWssUrl) {
        this.dscService = dscService;
        this.crypto = crypto;
        this.jdbc = jdbc;
        this.audit = audit;
        this.redis = redis;
        this.bridgeWsUrl = bridgeWsUrl;
        this.bridgeWssUrl = bridgeWssUrl;
    }

    public record VerifyPreviewRequest(
            @NotBlank String canonicalPayload,
            String pkcs7SignatureBase64,
            String signatureMode
    ) {}

    public record BindStaffDscRequest(
            @NotBlank String challengePayload,
            @NotBlank String pkcs7SignatureBase64
    ) {}

    @GetMapping("/config")
    public Map<String, Object> getBridgeConfig(@RequestParam(required = false) String payload) {
        String digest = payload != null ? crypto.sha256Hex(payload) : null;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("bridgeWsUrl", bridgeWsUrl);
        out.put("bridgeWssUrl", bridgeWssUrl);
        out.put("aadhaarEsignEnabled", false);
        out.put("supportedProviders", new String[]{"eMudhra emSigner"});
        out.put("signerIntegrationStatus", "vendor protocol configuration required");
        if (digest != null) {
            out.put("sha256Digest", digest);
        }
        return out;
    }

    @PostMapping("/verify-preview")
    public DscVerifyResult verifyPreview(@Valid @RequestBody VerifyPreviewRequest dto) {
        return dscService.verifyOrSimulate(
                dto.canonicalPayload(),
                dto.pkcs7SignatureBase64(),
                dto.signatureMode());
    }

    @PostMapping("/bind-challenge")
    public Map<String, Object> createBindChallenge(@AuthenticationPrincipal AuthPrincipal actor) {
        if (actor == null || (!"STAFF".equals(actor.actorType()) && !"CITIZEN".equals(actor.actorType()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Authenticated user required to bind a DSC");
        }

        String challenge = "NMC-DSC-BIND|" + actor.actorType() + "|" + actor.sub() + "|" + UUID.randomUUID();
        String key = "dsc:bind:" + crypto.sha256Hex(challenge);
        redis.opsForValue().set(key, actor.actorType() + ":" + actor.sub(), Duration.ofMinutes(5));
        return Map.of("challengePayload", challenge, "expiresInSeconds", 300);
    }

    @PostMapping("/bind-staff")
    public Map<String, Object> bindStaffDsc(
            @Valid @RequestBody BindStaffDscRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        if (actor == null || !"STAFF".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only NMC Staff officers can bind a DSC token");
        }
        consumeBindChallenge(dto.challengePayload(), actor);

        DscVerifyResult verified = dscService.verifyOrSimulate(
                dto.challengePayload(),
                dto.pkcs7SignatureBase64(),
                "PKCS7_CMS");

        jdbc.update(
                "UPDATE ea_users SET dsc_serial_no = ?, updated_by = ?, updated_at = CURRENT_TIMESTAMP WHERE user_id = ?",
                verified.serialHex(),
                actor.sub(),
                actor.sub());

        audit.log(
                "STAFF",
                actor.sub(),
                "STAFF_DSC_TOKEN_BOUND",
                "ea_users",
                actor.sub(),
                null,
                Map.of(
                        "dscSerialNo", verified.serialHex(),
                        "signerSubject", verified.signerSubject(),
                        "ccaChainVerified", verified.ccaChainVerified()),
                extractIp(req));

        return Map.of(
                "bound", true,
                "dscSerialNo", verified.serialHex(),
                "signerSubject", verified.signerSubject(),
                "issuerSubject", verified.issuerSubject(),
                "validTo", verified.validTo(),
                "ccaChainVerified", verified.ccaChainVerified());
    }

    @PostMapping("/bind-citizen")
    public Map<String, Object> bindCitizenDsc(
            @Valid @RequestBody BindStaffDscRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        if (actor == null || !"CITIZEN".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only bidders can bind a DSC token");
        }
        consumeBindChallenge(dto.challengePayload(), actor);

        String pan = jdbc.queryForObject(
                "SELECT pan_no FROM ea_citizens WHERE citizen_id = ? AND deleted_at IS NULL",
                String.class,
                actor.sub());
        DscVerifyResult verified = dscService.verifyOrSimulate(
                dto.challengePayload(),
                dto.pkcs7SignatureBase64(),
                "PKCS7_CMS",
                null,
                pan);

        jdbc.update(
                "UPDATE ea_citizens SET dsc_serial_no = ?, updated_at = CURRENT_TIMESTAMP WHERE citizen_id = ?",
                verified.serialHex(),
                actor.sub());
        audit.log(
                "CITIZEN",
                actor.sub(),
                "CITIZEN_DSC_TOKEN_BOUND",
                "ea_citizens",
                actor.sub(),
                null,
                Map.of(
                        "dscSerialNo", verified.serialHex(),
                        "signerSubject", verified.signerSubject(),
                        "ccaChainVerified", verified.ccaChainVerified()),
                extractIp(req));

        return Map.of(
                "bound", true,
                "dscSerialNo", verified.serialHex(),
                "signerSubject", verified.signerSubject(),
                "issuerSubject", verified.issuerSubject(),
                "validTo", verified.validTo(),
                "ccaChainVerified", verified.ccaChainVerified());
    }

    private void consumeBindChallenge(String challenge, AuthPrincipal actor) {
        String key = "dsc:bind:" + crypto.sha256Hex(challenge);
        String owner = redis.opsForValue().getAndDelete(key);
        String expectedOwner = actor.actorType() + ":" + actor.sub();
        if (!expectedOwner.equals(owner)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "DSC binding challenge is invalid, expired, or already used");
        }
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }
}
