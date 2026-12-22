package in.gov.nmc.eauction.modules.payments;

import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.common.security.RequirePermission;
import in.gov.nmc.eauction.modules.payments.PaymentDtos.ConfirmPaymentRequest;
import in.gov.nmc.eauction.modules.payments.PaymentDtos.InitiatePaymentRequest;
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

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {
    private final PaymentService paymentService;
    private final PaymentReceiptPdfService receiptPdfService;

    public PaymentController(PaymentService paymentService, PaymentReceiptPdfService receiptPdfService) {
        this.paymentService = paymentService;
        this.receiptPdfService = receiptPdfService;
    }

    @PostMapping("/initiate")
    public Map<String, Object> initiate(
            @Valid @RequestBody InitiatePaymentRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return paymentService.initiatePayment(dto, actor, extractIp(req));
    }

    @PostMapping("/{paymentId}/confirm")
    public Map<String, Object> confirm(
            @PathVariable Long paymentId,
            @Valid @RequestBody ConfirmPaymentRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return paymentService.confirmPayment(paymentId, dto, actor, extractIp(req));
    }

    @GetMapping("/my")
    public Map<String, Object> listMine(@AuthenticationPrincipal AuthPrincipal actor) {
        return Map.of("payments", paymentService.listMyPayments(actor));
    }

    @GetMapping
    @RequirePermission(resource = "payments", action = "read")
    public Map<String, Object> listAll(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String purpose) {
        return Map.of("payments", paymentService.listAllPayments(status, purpose));
    }

    @GetMapping("/summary")
    @RequirePermission(resource = "payments", action = "read")
    public Map<String, Object> summary() {
        return paymentService.getSplitLedgerSummary();
    }

    @GetMapping("/{paymentId}/receipt")
    public ResponseEntity<byte[]> downloadReceipt(
            @PathVariable Long paymentId,
            @AuthenticationPrincipal AuthPrincipal actor) {
        byte[] pdf = receiptPdfService.generateReceiptPdf(paymentId, actor);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=NMC-Receipt-" + paymentId + ".pdf")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }
}
