package in.gov.nmc.eauction.modules.applications;

import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.common.security.RequirePermission;
import in.gov.nmc.eauction.modules.applications.ApplicationDtos.CreateApplicationRequest;
import in.gov.nmc.eauction.modules.applications.ApplicationDtos.ScrutinyDecisionRequest;
import in.gov.nmc.eauction.modules.applications.ApplicationDtos.VerifyDocumentRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class ApplicationController {
    private final ApplicationService applicationService;

    public ApplicationController(ApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    @PostMapping("/applications")
    public Map<String, Object> apply(
            @Valid @RequestBody CreateApplicationRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return applicationService.applyToAuction(dto.auctionId(), actor, extractIp(req));
    }

    @GetMapping("/applications/my")
    public Map<String, Object> listMine(@AuthenticationPrincipal AuthPrincipal actor) {
        return Map.of("applications", applicationService.listMyApplications(actor));
    }

    @GetMapping("/applications")
    @RequirePermission(resource = "applications", action = "read")
    public Map<String, Object> listAll(
            @RequestParam(required = false) Long auctionId,
            @RequestParam(required = false) String scrutinyStatus) {
        return Map.of("applications", applicationService.listAllApplications(auctionId, scrutinyStatus));
    }

    @PostMapping(value = "/applications/{applicationId}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadDoc(
            @PathVariable Long applicationId,
            @RequestParam("docType") String docType,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return applicationService.uploadDocument(applicationId, docType, file, actor, extractIp(req));
    }

    @GetMapping("/documents/{docId}/download")
    public ResponseEntity<byte[]> downloadDoc(
            @PathVariable Long docId,
            @AuthenticationPrincipal AuthPrincipal actor) {
        var doc = applicationService.downloadDocument(docId, actor);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + doc.fileName() + "\"")
                .header("X-File-SHA256", doc.sha256())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(doc.bytes());
    }

    @PostMapping("/documents/{docId}/verify")
    @RequirePermission(resource = "documents", action = "verify")
    public Map<String, Object> verifyDoc(
            @PathVariable Long docId,
            @Valid @RequestBody VerifyDocumentRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return applicationService.verifyDocument(docId, dto, actor, extractIp(req));
    }

    @PostMapping("/applications/{applicationId}/scrutiny")
    @RequirePermission(resource = "applications", action = "scrutinize")
    public Map<String, Object> decideScrutiny(
            @PathVariable Long applicationId,
            @Valid @RequestBody ScrutinyDecisionRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return applicationService.decideScrutiny(applicationId, dto, actor, extractIp(req));
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }
}
