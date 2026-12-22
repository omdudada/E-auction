package in.gov.nmc.eauction.modules.allotments;

import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.common.security.RequirePermission;
import in.gov.nmc.eauction.modules.allotments.AllotmentDtos.ApproveAllotmentDscRequest;
import jakarta.servlet.http.HttpServletRequest;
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
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AllotmentController {
    private final AllotmentService allotmentService;

    public AllotmentController(AllotmentService allotmentService) {
        this.allotmentService = allotmentService;
    }

    @GetMapping("/auctions/{auctionId}/cbs-pdf")
    public ResponseEntity<byte[]> downloadCbs(
            @PathVariable Long auctionId,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        byte[] pdf = allotmentService.generateCbsPdf(auctionId, actor, extractIp(req));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"CBS-Auction-" + auctionId + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @PostMapping("/allotments/auctions/{auctionId}/provisional")
    @RequirePermission(resource = "allotments", action = "create")
    public Map<String, Object> createProvisional(
            @PathVariable Long auctionId,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return allotmentService.createProvisionalAllotment(auctionId, actor, extractIp(req));
    }

    @PostMapping("/allotments/{allotmentId}/approve-dsc")
    @RequirePermission(resource = "allotments", action = "approve")
    public Map<String, Object> approveDsc(
            @PathVariable Long allotmentId,
            @RequestBody(required = false) ApproveAllotmentDscRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return allotmentService.approveAllotmentWithDsc(allotmentId, dto, actor, extractIp(req));
    }

    @GetMapping("/allotments")
    public Map<String, Object> listAll(@AuthenticationPrincipal AuthPrincipal actor) {
        return Map.of("allotments", allotmentService.listAllotments(actor));
    }

    @GetMapping("/allotments/{allotmentId}/pdf")
    public ResponseEntity<byte[]> downloadAllotmentPdf(
            @PathVariable Long allotmentId,
            @AuthenticationPrincipal AuthPrincipal actor) {
        byte[] pdf = allotmentService.downloadAllotmentPdf(allotmentId, actor);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"Allotment-Letter-" + allotmentId + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    @PostMapping("/allotments/auctions/{auctionId}/refund-non-winners")
    @RequirePermission(resource = "payments", action = "refund_emd")
    public Map<String, Object> refundNonWinners(
            @PathVariable Long auctionId,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return allotmentService.refundNonWinnerEmds(auctionId, actor, extractIp(req));
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }
}
