package in.gov.nmc.eauction.modules.payments;

import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.notifications.EmailGatewayService;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.modules.payments.PaymentDtos.ConfirmPaymentRequest;
import in.gov.nmc.eauction.modules.payments.PaymentDtos.InitiatePaymentRequest;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentService {
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final PaymentGatewayService gatewayService;
    private final PaymentReceiptPdfService receiptPdfService;
    private final EmailGatewayService emailService;

    public PaymentService(
            JdbcTemplate jdbc,
            AuditService audit,
            PaymentGatewayService gatewayService,
            PaymentReceiptPdfService receiptPdfService,
            EmailGatewayService emailService) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.gatewayService = gatewayService;
        this.receiptPdfService = receiptPdfService;
        this.emailService = emailService;
    }

    @Transactional
    public Map<String, Object> initiatePayment(
            InitiatePaymentRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        if (!"CITIZEN".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only bidders can initiate payments");
        }

        List<Map<String, Object>> apps = jdbc.queryForList(
                """
                SELECT app.application_id, app.auction_id, app.citizen_id,
                       app.tender_fee_paid, app.emd_paid,
                       a.tender_fee, a.emd_amount, a.current_highest_bid
                FROM ea_bidder_applications app
                JOIN ea_auctions a ON a.auction_id = app.auction_id
                WHERE app.application_id = ?
                FOR UPDATE OF app
                """,
                dto.applicationId());
        if (apps.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found");
        }

        Map<String, Object> app = apps.get(0);
        Long ownerId = ((Number) app.get("citizen_id")).longValue();
        if (!ownerId.equals(actor.sub())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not own this application");
        }

        Long auctionId = ((Number) app.get("auction_id")).longValue();
        BigDecimal amount;
        if ("TENDER_FEE".equals(dto.paymentPurpose())) {
            if (Boolean.TRUE.equals(app.get("tender_fee_paid"))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Tender fee is already paid");
            }
            amount = (BigDecimal) app.get("tender_fee");
        } else if ("EMD".equals(dto.paymentPurpose())) {
            if (Boolean.TRUE.equals(app.get("emd_paid"))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "EMD is already paid");
            }
            amount = (BigDecimal) app.get("emd_amount");
        } else {
            BigDecimal h1Bid = (BigDecimal) app.get("current_highest_bid");
            BigDecimal emd = (BigDecimal) app.get("emd_amount");
            if (h1Bid == null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "No H1 winning bid recorded");
            }
            amount = h1Bid.subtract(emd).max(BigDecimal.ONE);
        }

        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment amount must be greater than 0");
        }

        String gatewayTxnId = dto.gatewayName() + "-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();

        Long paymentId = jdbc.queryForObject(
                """
                INSERT INTO ea_payments (
                    application_id, auction_id, citizen_id, payment_purpose,
                    amount, gateway_name, gateway_txn_id, payment_status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 'INITIATED')
                RETURNING payment_id
                """,
                Long.class,
                dto.applicationId(),
                auctionId,
                actor.sub(),
                dto.paymentPurpose(),
                amount,
                dto.gatewayName(),
                gatewayTxnId);

        String targetAccount = "TENDER_FEE".equals(dto.paymentPurpose())
                ? "NMC_REVENUE_ACCOUNT"
                : "NMC_ESCROW_NODAL_ACCOUNT";

        Map<String, Object> orderInfo = "NEFT_CHALLAN".equals(dto.gatewayName())
                ? Map.of("checkoutMode", "OFFLINE_CHALLAN")
                : gatewayService.createSandboxOrder(paymentId, gatewayTxnId, dto.gatewayName(), amount, dto.paymentPurpose());

        audit.log(
                "CITIZEN",
                actor.sub(),
                "PAYMENT_INITIATED",
                "ea_payments",
                paymentId,
                null,
                Map.of(
                        "applicationId", dto.applicationId(),
                        "purpose", dto.paymentPurpose(),
                        "amount", amount,
                        "gatewayName", dto.gatewayName(),
                        "splitLedgerTarget", targetAccount,
                        "checkoutMode", orderInfo.get("checkoutMode")),
                ipAddress);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("paymentId", paymentId);
        out.put("gatewayTxnId", gatewayTxnId);
        out.put("amount", amount);
        out.put("paymentPurpose", dto.paymentPurpose());
        out.put("gatewayName", dto.gatewayName());
        out.put("splitLedgerTarget", targetAccount);
        out.put("paymentStatus", "INITIATED");
        out.putAll(orderInfo);
        return out;
    }

    @Transactional
    public Map<String, Object> confirmPayment(
            Long paymentId,
            ConfirmPaymentRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT p.payment_id, p.application_id, p.auction_id, p.citizen_id,
                       p.payment_purpose, p.amount, p.gateway_name, p.payment_status
                FROM ea_payments p
                WHERE p.payment_id = ?
                FOR UPDATE OF p
                """,
                paymentId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment record not found");
        }

        Map<String, Object> payment = rows.get(0);
        Long citizenId = ((Number) payment.get("citizen_id")).longValue();
        if ("CITIZEN".equals(actor.actorType())) {
            if (!citizenId.equals(actor.sub())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not own this payment");
            }
            if ("NEFT_CHALLAN".equals(payment.get("gateway_name"))) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "NEFT Challan reconciliation must be confirmed by NMC Accounts Officer");
            }
        } else if (!actor.hasPermission("payments", "reconcile")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing permission: payments:reconcile");
        }

        String oldStatus = (String) payment.get("payment_status");
        if (!"INITIATED".equals(oldStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment already finalized with status " + oldStatus);
        }

        if ("SUCCESS".equals(dto.paymentStatus())) {
            gatewayService.verifyCallbackSignatureIfPresent(
                    (String) payment.get("gateway_name"),
                    dto.gatewayOrderId(),
                    dto.gatewayPaymentId(),
                    dto.gatewaySignature());
        }

        String utr = (dto.bankUtrNo() != null && !dto.bankUtrNo().isBlank())
                ? dto.bankUtrNo().trim()
                : "UTR" + System.currentTimeMillis();

        jdbc.update(
                """
                UPDATE ea_payments
                SET payment_status = ?,
                    bank_utr_no = ?,
                    paid_at = CASE WHEN ? = 'SUCCESS' THEN CURRENT_TIMESTAMP ELSE paid_at END
                WHERE payment_id = ?
                """,
                dto.paymentStatus(),
                utr,
                dto.paymentStatus(),
                paymentId);

        boolean isEligible = false;
        if ("SUCCESS".equals(dto.paymentStatus())) {
            Long appId = ((Number) payment.get("application_id")).longValue();
            String purpose = (String) payment.get("payment_purpose");
            if ("TENDER_FEE".equals(purpose)) {
                jdbc.update(
                        "UPDATE ea_bidder_applications SET tender_fee_paid = TRUE, updated_at = CURRENT_TIMESTAMP WHERE application_id = ?",
                        appId);
            } else if ("EMD".equals(purpose)) {
                Boolean eligibleOut = jdbc.queryForObject(
                        """
                        UPDATE ea_bidder_applications
                        SET emd_paid = TRUE,
                            is_eligible_to_bid = (scrutiny_status = 'APPROVED'),
                            updated_at = CURRENT_TIMESTAMP
                        WHERE application_id = ?
                        RETURNING is_eligible_to_bid
                        """,
                        Boolean.class,
                        appId);
                isEligible = Boolean.TRUE.equals(eligibleOut);
            } else if ("H1_BALANCE_PAYMENT".equals(purpose)) {
                Long auctionId = ((Number) payment.get("auction_id")).longValue();
                List<Long> shopIds = jdbc.queryForList(
                        """
                        UPDATE ea_allotments
                        SET allotment_status = 'ALLOTTED'
                        WHERE auction_id = ? AND winner_citizen_id = ? AND allotment_status = 'PAYMENT_PENDING'
                        RETURNING shop_id
                        """,
                        Long.class,
                        auctionId,
                        citizenId);
                if (!shopIds.isEmpty()) {
                    jdbc.update(
                            "UPDATE ea_shops SET shop_status = 'ALLOTTED', updated_at = CURRENT_TIMESTAMP WHERE shop_id = ?",
                            shopIds.get(0));
                }
            }
        }

        audit.log(
                actor.actorType(),
                actor.sub(),
                "PAYMENT_" + dto.paymentStatus(),
                "ea_payments",
                paymentId,
                Map.of("paymentStatus", oldStatus),
                Map.of("paymentStatus", dto.paymentStatus(), "bankUtrNo", utr, "isEligibleToBid", isEligible),
                ipAddress);

        if ("SUCCESS".equals(dto.paymentStatus())) {
            try {
                Map<String, Object> cInfo = jdbc.queryForMap(
                        "SELECT name, email FROM ea_citizens WHERE citizen_id = ?",
                        citizenId);
                byte[] pdf = receiptPdfService.generateReceiptPdfSystem(paymentId);
                emailService.sendWithPdfAttachment(
                        (String) cInfo.get("email"),
                        "NMC E-Auction Payment Receipt #" + paymentId + " (" + payment.get("payment_purpose") + ")",
                        "Dear " + cInfo.get("name") + ",\n\nYour payment of INR " + payment.get("amount")
                                + " for " + payment.get("payment_purpose") + " (UTR: " + utr
                                + ") has been confirmed. Please find your official receipt attached.\n\nRegards,\nNMC Estate Dept",
                        "NMC-Receipt-" + paymentId + ".pdf",
                        pdf);
            } catch (Exception ignored) {
                // Email notification failure must not roll back confirmed payment
            }
        }

        return Map.of(
                "paymentId", paymentId,
                "paymentStatus", dto.paymentStatus(),
                "bankUtrNo", utr,
                "isEligibleToBid", isEligible);
    }

    public List<Map<String, Object>> listMyPayments(AuthPrincipal actor) {
        if (!"CITIZEN".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Citizen access only");
        }
        return fetchPayments("WHERE p.citizen_id = ?", List.of(actor.sub()), false);
    }

    public List<Map<String, Object>> listAllPayments(String status, String purpose) {
        StringBuilder where = new StringBuilder("WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            where.append(" AND p.payment_status = ?");
            params.add(status.trim().toUpperCase());
        }
        if (purpose != null && !purpose.isBlank()) {
            where.append(" AND p.payment_purpose = ?");
            params.add(purpose.trim().toUpperCase());
        }
        return fetchPayments(where.toString(), params, true);
    }

    public Map<String, Object> getSplitLedgerSummary() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT payment_purpose, payment_status, COUNT(*) AS tx_count, COALESCE(SUM(amount), 0) AS total_amount
                FROM ea_payments
                GROUP BY payment_purpose, payment_status
                ORDER BY payment_purpose, payment_status
                """);

        BigDecimal revenueTotal = BigDecimal.ZERO;
        BigDecimal escrowTotal = BigDecimal.ZERO;
        BigDecimal refundedTotal = BigDecimal.ZERO;

        for (Map<String, Object> row : rows) {
            String purpose = (String) row.get("payment_purpose");
            String status = (String) row.get("payment_status");
            BigDecimal total = (BigDecimal) row.get("total_amount");
            if ("TENDER_FEE".equals(purpose) && "SUCCESS".equals(status)) {
                revenueTotal = revenueTotal.add(total);
            } else if ("EMD".equals(purpose) && "SUCCESS".equals(status)) {
                escrowTotal = escrowTotal.add(total);
            } else if ("EMD_REFUND".equals(purpose) && "REFUNDED".equals(status)) {
                refundedTotal = refundedTotal.add(total);
            }
        }

        BigDecimal netEscrow = escrowTotal.subtract(refundedTotal).max(BigDecimal.ZERO);
        return Map.of(
                "nmcRevenueTenderFees", revenueTotal,
                "nmcEscrowEmdHeld", netEscrow,
                "emdRefundedTotal", refundedTotal,
                "breakdown", rows);
    }

    private List<Map<String, Object>> fetchPayments(
            String whereClause,
            List<Object> params,
            boolean includeCitizen) {
        String sql = """
                SELECT p.payment_id, p.application_id, p.auction_id, p.citizen_id,
                       p.payment_purpose, p.amount, p.gateway_name, p.gateway_txn_id,
                       p.bank_utr_no, p.payment_status, p.paid_at, p.created_at,
                       app.application_no, a.tender_no,
                       c.name AS citizen_name, c.mobile
                FROM ea_payments p
                JOIN ea_bidder_applications app ON app.application_id = p.application_id
                JOIN ea_auctions a ON a.auction_id = p.auction_id
                JOIN ea_citizens c ON c.citizen_id = p.citizen_id
                """ + whereClause + " ORDER BY p.payment_id DESC";

        return jdbc.query(sql, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("paymentId", rs.getLong("payment_id"));
            row.put("applicationId", rs.getLong("application_id"));
            row.put("auctionId", rs.getLong("auction_id"));
            row.put("paymentPurpose", rs.getString("payment_purpose"));
            row.put("amount", rs.getBigDecimal("amount"));
            row.put("gatewayName", rs.getString("gateway_name"));
            row.put("gatewayTxnId", rs.getString("gateway_txn_id"));
            row.put("bankUtrNo", rs.getString("bank_utr_no"));
            row.put("paymentStatus", rs.getString("payment_status"));
            Timestamp paidAt = rs.getTimestamp("paid_at");
            row.put("paidAt", paidAt != null ? paidAt.toInstant().toString() : null);
            row.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
            row.put("applicationNo", rs.getString("application_no"));
            row.put("tenderNo", rs.getString("tender_no"));
            if (includeCitizen) {
                row.put("citizenName", rs.getString("citizen_name"));
                row.put("mobile", rs.getString("mobile"));
            }
            return row;
        }, params.toArray());
    }
}
