package in.gov.nmc.eauction.modules.allotments;

import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.crypto.CryptoService;
import in.gov.nmc.eauction.common.crypto.DscVerificationService;
import in.gov.nmc.eauction.common.notifications.EmailGatewayService;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.common.storage.MinioStorageService;
import in.gov.nmc.eauction.modules.allotments.AllotmentDtos.ApproveAllotmentDscRequest;
import in.gov.nmc.eauction.modules.payments.PaymentReceiptPdfService;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AllotmentService {
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final CryptoService crypto;
    private final DscVerificationService dsc;
    private final PdfReportService pdfService;
    private final MinioStorageService storage;
    private final EmailGatewayService emailService;
    private final PaymentReceiptPdfService receiptPdfService;

    public AllotmentService(
            JdbcTemplate jdbc,
            AuditService audit,
            CryptoService crypto,
            DscVerificationService dsc,
            PdfReportService pdfService,
            MinioStorageService storage,
            EmailGatewayService emailService,
            PaymentReceiptPdfService receiptPdfService) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.crypto = crypto;
        this.dsc = dsc;
        this.pdfService = pdfService;
        this.storage = storage;
        this.emailService = emailService;
        this.receiptPdfService = receiptPdfService;
    }

    public byte[] generateCbsPdf(Long auctionId, AuthPrincipal actor, String ipAddress) {
        if (!actor.hasPermission("reports", "cbs") && !actor.hasPermission("allotments", "read")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing permission for CBS report");
        }

        List<Map<String, Object>> auctions = jdbc.queryForList(
                """
                SELECT a.auction_id, a.tender_no, a.auction_title, a.emd_amount,
                       a.current_highest_bid, a.auction_status,
                       s.shop_no, s.complex_name, s.base_reserve_price,
                       d.division_name
                FROM ea_auctions a
                JOIN ea_shops s ON s.shop_id = a.shop_id
                JOIN ea_divisions d ON d.division_id = s.division_id
                WHERE a.auction_id = ?
                """,
                auctionId);
        if (auctions.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }

        List<Map<String, Object>> bids = jdbc.queryForList(
                """
                SELECT bid_id, citizen_id, bid_amount, bid_timestamp,
                       host(client_ip) AS client_ip, dsc_signature_hash
                FROM ea_bids
                WHERE auction_id = ? AND bid_status = 'VALID'
                ORDER BY bid_amount DESC, bid_timestamp ASC
                """,
                auctionId);

        byte[] pdfBytes = pdfService.generateComparativeBidStatement(auctions.get(0), bids);
        audit.log(
                "STAFF",
                actor.sub(),
                "CBS_PDF_GENERATED",
                "ea_auctions",
                auctionId,
                null,
                Map.of("bidCount", bids.size()),
                ipAddress);
        return pdfBytes;
    }

    @Transactional
    public Map<String, Object> createProvisionalAllotment(
            Long auctionId,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> auctions = jdbc.queryForList(
                """
                SELECT auction_id, shop_id, tender_no, current_highest_bid, h1_citizen_id, auction_status
                FROM ea_auctions
                WHERE auction_id = ?
                FOR UPDATE
                """,
                auctionId);
        if (auctions.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }

        Map<String, Object> a = auctions.get(0);
        if (!"CLOSED".equals(a.get("auction_status"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Auction must be CLOSED before creating provisional allotment");
        }
        if (a.get("h1_citizen_id") == null || a.get("current_highest_bid") == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot create allotment: no winning H1 bid recorded");
        }

        List<Long> existing = jdbc.queryForList(
                "SELECT allotment_id FROM ea_allotments WHERE auction_id = ?",
                Long.class,
                auctionId);
        if (!existing.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Allotment already exists for this auction");
        }

        Long shopId = ((Number) a.get("shop_id")).longValue();
        Long winnerId = ((Number) a.get("h1_citizen_id")).longValue();
        BigDecimal winAmount = (BigDecimal) a.get("current_highest_bid");
        String letterNo = "NMC/ALLOT/" + LocalDate.now().getYear() + "/" + String.format("%04d", auctionId);

        Long allotmentId = jdbc.queryForObject(
                """
                INSERT INTO ea_allotments (
                    auction_id, shop_id, winner_citizen_id, winning_bid_amount,
                    allotment_letter_no, allotment_status
                ) VALUES (?, ?, ?, ?, ?, 'PROVISIONAL')
                RETURNING allotment_id
                """,
                Long.class,
                auctionId,
                shopId,
                winnerId,
                winAmount,
                letterNo);

        audit.log(
                "STAFF",
                actor.sub(),
                "PROVISIONAL_ALLOTMENT_CREATED",
                "ea_allotments",
                allotmentId,
                null,
                Map.of("auctionId", auctionId, "winnerCitizenId", winnerId, "winningBidAmount", winAmount),
                ipAddress);

        return Map.of(
                "allotmentId", allotmentId,
                "allotmentLetterNo", letterNo,
                "allotmentStatus", "PROVISIONAL",
                "winnerCitizenId", winnerId,
                "winningBidAmount", winAmount);
    }

    @Transactional
    public Map<String, Object> approveAllotmentWithDsc(
            Long allotmentId,
            ApproveAllotmentDscRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT al.allotment_id, al.auction_id, al.shop_id, al.winner_citizen_id,
                       al.winning_bid_amount, al.allotment_letter_no, al.allotment_status,
                       a.tender_no, a.emd_amount,
                       s.shop_no, s.complex_name, d.division_name,
                       c.name AS winner_name, c.firm_name, c.mobile, c.email
                FROM ea_allotments al
                JOIN ea_auctions a ON a.auction_id = al.auction_id
                JOIN ea_shops s ON s.shop_id = al.shop_id
                JOIN ea_divisions d ON d.division_id = s.division_id
                JOIN ea_citizens c ON c.citizen_id = al.winner_citizen_id
                WHERE al.allotment_id = ?
                FOR UPDATE OF al
                """,
                allotmentId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Allotment not found");
        }

        Map<String, Object> al = rows.get(0);
        if (!"PROVISIONAL".equals(al.get("allotment_status"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only PROVISIONAL allotments can be approved by DMC");
        }

        LocalDate leaseStart = (dto != null && dto.leaseStartDate() != null)
                ? dto.leaseStartDate()
                : LocalDate.now().plusDays(15);
        LocalDate leaseEnd = (dto != null && dto.leaseEndDate() != null)
                ? dto.leaseEndDate()
                : leaseStart.plusYears(3);

        Map<String, Object> signPayload = new LinkedHashMap<>();
        signPayload.put("allotmentId", allotmentId);
        signPayload.put("allotmentLetterNo", al.get("allotment_letter_no"));
        signPayload.put("auctionId", al.get("auction_id"));
        signPayload.put("winnerCitizenId", al.get("winner_citizen_id"));
        signPayload.put("winningBidAmount", String.valueOf(al.get("winning_bid_amount")));
        signPayload.put("leaseStartDate", leaseStart.toString());
        signPayload.put("leaseEndDate", leaseEnd.toString());

        String expectedSerial = jdbc.queryForObject(
                "SELECT dsc_serial_no FROM ea_users WHERE user_id = ?",
                String.class,
                actor.sub());
        String signatureMode = dto != null ? dto.signatureMode() : null;
        if (!"DEV_SIMULATED".equalsIgnoreCase(signatureMode)
                && (expectedSerial == null || expectedSerial.isBlank())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bind your Class-3 DSC token before signing allotment letters");
        }
        var dscRes = dsc.verifyOrSimulate(
                crypto.canonicalJson(signPayload),
                dto != null ? dto.pkcs7SignatureBase64() : null,
                signatureMode,
                expectedSerial);

        al.put("lease_start_date", leaseStart);
        al.put("lease_end_date", leaseEnd);
        byte[] pdfBytes = pdfService.generateAllotmentLetter(al, dscRes.signatureHash(), dscRes.signerSubject());
        String objectKey = "allotments/" + al.get("auction_id") + "/letter-" + allotmentId + ".pdf.enc";
        try {
            storage.putEncryptedObject(storage.getAllotmentBucket(), objectKey, pdfBytes, "application/pdf");
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to store Allotment PDF in MinIO: " + ex.getMessage());
        }

        Long auctionId = ((Number) al.get("auction_id")).longValue();
        jdbc.update(
                """
                UPDATE ea_allotments
                SET allotment_pdf_path = ?,
                    approved_by_dmc = ?,
                    approved_at = CURRENT_TIMESTAMP,
                    lease_start_date = ?,
                    lease_end_date = ?,
                    allotment_status = 'PAYMENT_PENDING'
                WHERE allotment_id = ?
                """,
                objectKey,
                actor.sub(),
                Date.valueOf(leaseStart),
                Date.valueOf(leaseEnd),
                allotmentId);

        jdbc.update(
                "UPDATE ea_auctions SET auction_status = 'AWARDED', updated_by = ?, updated_at = CURRENT_TIMESTAMP WHERE auction_id = ?",
                actor.sub(),
                auctionId);

        audit.log(
                "STAFF",
                actor.sub(),
                "ALLOTMENT_APPROVED_DSC",
                "ea_allotments",
                allotmentId,
                Map.of("allotmentStatus", "PROVISIONAL"),
                Map.of(
                        "allotmentStatus", "PAYMENT_PENDING",
                        "pdfPath", objectKey,
                        "dscHash", dscRes.signatureHash()),
                ipAddress);

        emailService.sendWithPdfAttachment(
                (String) al.get("email"),
                "NMC E-Auction Winner Allotment Letter - " + al.get("allotment_letter_no"),
                "Congratulations " + al.get("winner_name") + ",\n\nYou are the H1 winning bidder for "
                        + al.get("complex_name") + " Shop " + al.get("shop_no") + " (Tender: " + al.get("tender_no")
                        + "). Please find your Provisional Allotment Letter PDF attached and pay the remaining balance in your Bidder Workspace.\n\nRegards,\nNMC Estate Dept",
                "Allotment-" + allotmentId + ".pdf",
                pdfBytes);

        return Map.of(
                "allotmentId", allotmentId,
                "allotmentStatus", "PAYMENT_PENDING",
                "allotmentPdfPath", objectKey,
                "dscHash", dscRes.signatureHash(),
                "leaseStartDate", leaseStart.toString(),
                "leaseEndDate", leaseEnd.toString());
    }

    public byte[] downloadAllotmentPdf(Long allotmentId, AuthPrincipal actor) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT allotment_id, winner_citizen_id, allotment_pdf_path FROM ea_allotments WHERE allotment_id = ?",
                allotmentId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Allotment not found");
        }
        Map<String, Object> al = rows.get(0);
        Long winnerId = ((Number) al.get("winner_citizen_id")).longValue();
        if ("CITIZEN".equals(actor.actorType())) {
            if (!winnerId.equals(actor.sub())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
            }
        } else if (!actor.hasPermission("allotments", "read")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing permission: allotments:read");
        }

        String pdfPath = (String) al.get("allotment_pdf_path");
        if (pdfPath == null || pdfPath.isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Allotment Letter PDF not yet issued by DMC");
        }
        try {
            return storage.getDecryptedObject(storage.getAllotmentBucket(), pdfPath);
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to fetch Allotment PDF: " + ex.getMessage());
        }
    }

    @Transactional
    public void autoSettleClosedAuctionSystem(Long auctionId) {
        List<Map<String, Object>> auctions = jdbc.queryForList(
                """
                SELECT a.auction_id, a.shop_id, a.tender_no, a.emd_amount,
                       a.current_highest_bid, a.h1_citizen_id, a.auction_status,
                       s.shop_no, s.complex_name, d.division_name,
                       c.name AS winner_name, c.firm_name, c.mobile, c.email
                FROM ea_auctions a
                JOIN ea_shops s ON s.shop_id = a.shop_id
                JOIN ea_divisions d ON d.division_id = s.division_id
                LEFT JOIN ea_citizens c ON c.citizen_id = a.h1_citizen_id
                WHERE a.auction_id = ?
                """,
                auctionId);
        if (auctions.isEmpty()) {
            return;
        }
        Map<String, Object> a = auctions.get(0);
        if (a.get("h1_citizen_id") != null && a.get("current_highest_bid") != null) {
            List<Long> existing = jdbc.queryForList(
                    "SELECT allotment_id FROM ea_allotments WHERE auction_id = ?",
                    Long.class,
                    auctionId);
            if (existing.isEmpty()) {
                Long shopId = ((Number) a.get("shop_id")).longValue();
                Long winnerId = ((Number) a.get("h1_citizen_id")).longValue();
                BigDecimal winAmount = (BigDecimal) a.get("current_highest_bid");
                String letterNo = "NMC/ALLOT/" + LocalDate.now().getYear() + "/" + String.format("%04d", auctionId);

                Long allotmentId = jdbc.queryForObject(
                        """
                        INSERT INTO ea_allotments (
                            auction_id, shop_id, winner_citizen_id, winning_bid_amount,
                            allotment_letter_no, allotment_status
                        ) VALUES (?, ?, ?, ?, ?, 'PROVISIONAL')
                        RETURNING allotment_id
                        """,
                        Long.class,
                        auctionId, shopId, winnerId, winAmount, letterNo);

                LocalDate leaseStart = LocalDate.now().plusDays(15);
                LocalDate leaseEnd = leaseStart.plusYears(3);

                Map<String, Object> signPayload = new LinkedHashMap<>();
                signPayload.put("allotmentId", allotmentId);
                signPayload.put("allotmentLetterNo", letterNo);
                signPayload.put("auctionId", auctionId);
                signPayload.put("winnerCitizenId", winnerId);
                signPayload.put("winningBidAmount", String.valueOf(winAmount));
                signPayload.put("leaseStartDate", leaseStart.toString());
                signPayload.put("leaseEndDate", leaseEnd.toString());

                var dscRes = dsc.verifyOrSimulate(crypto.canonicalJson(signPayload), null, "DEV_SIMULATED");

                Map<String, Object> letterData = new LinkedHashMap<>(a);
                letterData.put("allotment_id", allotmentId);
                letterData.put("allotment_letter_no", letterNo);
                letterData.put("winning_bid_amount", winAmount);
                letterData.put("lease_start_date", leaseStart);
                letterData.put("lease_end_date", leaseEnd);

                byte[] pdfBytes = pdfService.generateAllotmentLetter(
                        letterData, dscRes.signatureHash(), dscRes.signerSubject());
                String objectKey = "allotments/" + auctionId + "/letter-" + allotmentId + ".pdf.enc";
                try {
                    storage.putEncryptedObject(storage.getAllotmentBucket(), objectKey, pdfBytes, "application/pdf");
                    jdbc.update(
                            """
                            UPDATE ea_allotments
                            SET allotment_pdf_path = ?,
                                approved_at = CURRENT_TIMESTAMP,
                                lease_start_date = ?,
                                lease_end_date = ?,
                                allotment_status = 'PAYMENT_PENDING'
                            WHERE allotment_id = ?
                            """,
                            objectKey, Date.valueOf(leaseStart), Date.valueOf(leaseEnd), allotmentId);
                    jdbc.update(
                            "UPDATE ea_auctions SET auction_status = 'AWARDED', updated_at = CURRENT_TIMESTAMP WHERE auction_id = ?",
                            auctionId);
                    audit.log(
                            "SYSTEM",
                            null,
                            "AUTO_ALLOTMENT_ISSUED",
                            "ea_allotments",
                            allotmentId,
                            null,
                            Map.of("auctionId", auctionId, "winnerCitizenId", winnerId, "pdfPath", objectKey),
                            "127.0.0.1");
                    emailService.sendWithPdfAttachment(
                            (String) a.get("email"),
                            "NMC E-Auction Winner Allotment Letter - " + letterNo,
                            "Congratulations " + a.get("winner_name") + ",\n\nYou have won "
                                    + a.get("complex_name") + " Shop " + a.get("shop_no") + " (Tender: " + a.get("tender_no")
                                    + ") with a winning bid of INR " + winAmount
                                    + ". Your Allotment Letter PDF is attached and available in your Bidder Workspace.\n\nRegards,\nNMC Estate Dept",
                            "Allotment-" + allotmentId + ".pdf",
                            pdfBytes);
                } catch (Exception ignored) {
                    // Keep PROVISIONAL record even if storage/email fails
                }
            }
        }

        refundNonWinnerEmdsInternal(auctionId, "SYSTEM", null, "127.0.0.1");
    }

    @Transactional
    public Map<String, Object> refundNonWinnerEmdsSystem(Long auctionId) {
        return refundNonWinnerEmdsInternal(auctionId, "SYSTEM", null, "127.0.0.1");
    }

    @Transactional
    public Map<String, Object> refundNonWinnerEmds(
            Long auctionId,
            AuthPrincipal actor,
            String ipAddress) {
        return refundNonWinnerEmdsInternal(auctionId, "STAFF", actor.sub(), ipAddress);
    }

    private Map<String, Object> refundNonWinnerEmdsInternal(
            Long auctionId,
            String actorType,
            Long actorId,
            String ipAddress) {
        List<Map<String, Object>> auctions = jdbc.queryForList(
                "SELECT auction_id, h1_citizen_id, auction_status FROM ea_auctions WHERE auction_id = ? FOR UPDATE",
                auctionId);
        if (auctions.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }
        Map<String, Object> auction = auctions.get(0);
        String aucStatus = (String) auction.get("auction_status");
        if (!"CLOSED".equals(aucStatus) && !"AWARDED".equals(aucStatus) && !"CANCELLED".equals(aucStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "EMD refunds can only run after auction is CLOSED, AWARDED, or CANCELLED");
        }

        Long winnerId = auction.get("h1_citizen_id") != null
                ? ((Number) auction.get("h1_citizen_id")).longValue()
                : -1L;

        // Find all successful EMD payments for non-winners without an existing EMD_REFUND
        List<Map<String, Object>> refundable = jdbc.queryForList(
                """
                SELECT p.payment_id, p.application_id, p.citizen_id, p.amount,
                       c.name AS citizen_name, c.email, c.ifsc_code
                FROM ea_payments p
                JOIN ea_citizens c ON c.citizen_id = p.citizen_id
                WHERE p.auction_id = ?
                  AND p.payment_purpose = 'EMD'
                  AND p.payment_status = 'SUCCESS'
                  AND p.citizen_id <> ?
                  AND NOT EXISTS (
                      SELECT 1 FROM ea_payments r
                      WHERE r.auction_id = p.auction_id
                        AND r.citizen_id = p.citizen_id
                        AND r.payment_purpose = 'EMD_REFUND'
                        AND r.payment_status = 'REFUNDED'
                  )
                """,
                auctionId,
                winnerId);

        List<Map<String, Object>> processed = new ArrayList<>();
        for (Map<String, Object> row : refundable) {
            Long appId = ((Number) row.get("application_id")).longValue();
            Long cid = ((Number) row.get("citizen_id")).longValue();
            BigDecimal amount = (BigDecimal) row.get("amount");
            String txnId = "REFUND-AU" + auctionId + "-C" + cid + "-" + System.currentTimeMillis();
            String utr = "NEFT-REF-" + auctionId + "-" + cid;

            Long refundId = jdbc.queryForObject(
                    """
                    INSERT INTO ea_payments (
                        application_id, auction_id, citizen_id, payment_purpose,
                        amount, gateway_name, gateway_txn_id, bank_utr_no,
                        payment_status, paid_at, refund_initiated_at
                    ) VALUES (?, ?, ?, 'EMD_REFUND', ?, 'NEFT_CHALLAN', ?, ?, 'REFUNDED', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                    RETURNING payment_id
                    """,
                    Long.class,
                    appId,
                    auctionId,
                    cid,
                    amount,
                    txnId,
                    utr);

            audit.log(
                    actorType,
                    actorId,
                    "EMD_REFUND_INITIATED",
                    "ea_payments",
                    refundId,
                    null,
                    Map.of(
                            "auctionId", auctionId,
                            "citizenId", cid,
                            "amount", amount,
                            "utr", utr),
                    ipAddress);

            try {
                byte[] refundPdf = receiptPdfService.generateReceiptPdfSystem(refundId);
                emailService.sendWithPdfAttachment(
                        (String) row.get("email"),
                        "NMC E-Auction EMD Refund Receipt #" + refundId + " (INR " + amount + ")",
                        "Dear " + row.get("citizen_name") + ",\n\nYour EMD of INR " + amount
                                + " has been refunded to your registered bank account (UTR: " + utr
                                + "). Your official EMD Refund Receipt PDF is attached and available in your Bidder Workspace.\n\nRegards,\nNMC Finance & Estate Dept",
                        "NMC-Refund-Receipt-" + refundId + ".pdf",
                        refundPdf);
            } catch (Exception ignored) {
                // Do not roll back refund DB record if email fails
            }

            processed.add(Map.of(
                    "refundPaymentId", refundId,
                    "citizenId", cid,
                    "citizenName", row.get("citizen_name"),
                    "amount", amount,
                    "bankUtrNo", utr));
        }

        return Map.of(
                "auctionId", auctionId,
                "refundedCount", processed.size(),
                "refunds", processed);
    }

    public List<Map<String, Object>> listAllotments(AuthPrincipal actor) {
        if ("CITIZEN".equals(actor.actorType())) {
            return fetchAllotments("WHERE al.winner_citizen_id = ?", List.of(actor.sub()));
        }
        if (!actor.hasPermission("allotments", "read")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing permission: allotments:read");
        }
        return fetchAllotments("", List.of());
    }

    private List<Map<String, Object>> fetchAllotments(String whereClause, List<Object> params) {
        String sql = """
                SELECT al.allotment_id, al.auction_id, al.shop_id, al.winner_citizen_id,
                       al.winning_bid_amount, al.allotment_letter_no, al.allotment_pdf_path,
                       al.approved_at, al.lease_start_date, al.lease_end_date, al.allotment_status,
                       a.tender_no, a.auction_title, a.emd_amount,
                       s.shop_no, s.complex_name, d.division_name,
                       c.name AS winner_name, c.firm_name, c.mobile
                FROM ea_allotments al
                JOIN ea_auctions a ON a.auction_id = al.auction_id
                JOIN ea_shops s ON s.shop_id = al.shop_id
                JOIN ea_divisions d ON d.division_id = s.division_id
                JOIN ea_citizens c ON c.citizen_id = al.winner_citizen_id
                """ + whereClause + " ORDER BY al.allotment_id DESC";

        return jdbc.query(sql, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("allotmentId", rs.getLong("allotment_id"));
            row.put("auctionId", rs.getLong("auction_id"));
            row.put("shopId", rs.getLong("shop_id"));
            row.put("winnerCitizenId", rs.getLong("winner_citizen_id"));
            row.put("winningBidAmount", rs.getBigDecimal("winning_bid_amount"));
            row.put("emdAmount", rs.getBigDecimal("emd_amount"));
            BigDecimal balance = rs.getBigDecimal("winning_bid_amount")
                    .subtract(rs.getBigDecimal("emd_amount"))
                    .max(BigDecimal.ZERO);
            row.put("balancePayable", balance);
            row.put("allotmentLetterNo", rs.getString("allotment_letter_no"));
            row.put("hasPdf", rs.getString("allotment_pdf_path") != null);
            Timestamp appTs = rs.getTimestamp("approved_at");
            row.put("approvedAt", appTs != null ? appTs.toInstant().toString() : null);
            Date ls = rs.getDate("lease_start_date");
            Date le = rs.getDate("lease_end_date");
            row.put("leaseStartDate", ls != null ? ls.toString() : null);
            row.put("leaseEndDate", le != null ? le.toString() : null);
            row.put("allotmentStatus", rs.getString("allotment_status"));
            row.put("tenderNo", rs.getString("tender_no"));
            row.put("auctionTitle", rs.getString("auction_title"));
            row.put("shopNo", rs.getString("shop_no"));
            row.put("complexName", rs.getString("complex_name"));
            row.put("divisionName", rs.getString("division_name"));
            row.put("winnerName", rs.getString("winner_name"));
            row.put("firmName", rs.getString("firm_name"));
            row.put("mobile", rs.getString("mobile"));
            return row;
        }, params.toArray());
    }
}
