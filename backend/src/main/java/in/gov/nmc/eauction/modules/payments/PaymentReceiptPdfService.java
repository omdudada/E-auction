package in.gov.nmc.eauction.modules.payments;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import in.gov.nmc.eauction.common.crypto.CryptoService;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentReceiptPdfService {
    private static final DateTimeFormatter IST_FMT = DateTimeFormatter
            .ofPattern("dd MMM yyyy, hh:mm:ss a z")
            .withZone(ZoneId.of("Asia/Kolkata"));

    private final JdbcTemplate jdbc;
    private final CryptoService crypto;

    public PaymentReceiptPdfService(JdbcTemplate jdbc, CryptoService crypto) {
        this.jdbc = jdbc;
        this.crypto = crypto;
    }

    public byte[] generateReceiptPdf(Long paymentId, AuthPrincipal actor) {
        return generateReceiptPdfInternal(paymentId, actor);
    }

    public byte[] generateReceiptPdfSystem(Long paymentId) {
        return generateReceiptPdfInternal(paymentId, null);
    }

    private byte[] generateReceiptPdfInternal(Long paymentId, AuthPrincipal actor) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT p.payment_id, p.application_id, p.auction_id, p.citizen_id,
                       p.payment_purpose, p.amount, p.gateway_name, p.gateway_txn_id,
                       p.bank_utr_no, p.payment_status, p.paid_at, p.created_at,
                       app.application_no,
                       a.tender_no,
                       s.shop_no, s.complex_name,
                       c.name AS citizen_name, c.firm_name, c.mobile, c.email, c.pan_no
                FROM ea_payments p
                JOIN ea_bidder_applications app ON app.application_id = p.application_id
                JOIN ea_auctions a ON a.auction_id = p.auction_id
                JOIN ea_shops s ON s.shop_id = a.shop_id
                JOIN ea_citizens c ON c.citizen_id = p.citizen_id
                WHERE p.payment_id = ?
                """,
                paymentId);

        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment record not found");
        }

        Map<String, Object> row = rows.get(0);
        Long ownerId = ((Number) row.get("citizen_id")).longValue();
        if (actor != null) {
            if ("CITIZEN".equals(actor.actorType())) {
                if (!ownerId.equals(actor.sub())) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not own this payment receipt");
                }
            } else if (!actor.hasPermission("payments", "read")) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing permission: payments:read");
            }
        }

        String status = (String) row.get("payment_status");
        if (!"SUCCESS".equals(status) && !"REFUNDED".equals(status)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Receipt is available only for completed or refunded payments (current status: " + status + ")");
        }

        String purpose = (String) row.get("payment_purpose");
        boolean isRefund = "EMD_REFUND".equals(purpose) || "REFUNDED".equals(status);
        String splitLedger = "TENDER_FEE".equals(purpose) ? "NMC_REVENUE_ACCOUNT" : "NMC_ESCROW_NODAL_ACCOUNT";
        BigDecimal amount = (BigDecimal) row.get("amount");
        Timestamp paidTs = (Timestamp) (row.get("paid_at") != null ? row.get("paid_at") : row.get("created_at"));
        String paidIst = IST_FMT.format(paidTs.toInstant());
        String receiptNo = (isRefund ? "NMC-REF-" : "NMC-RCP-") + String.format("%06d", paymentId);
        String verificationHash = crypto.sha256Hex(
                receiptNo + "|" + row.get("gateway_txn_id") + "|" + row.get("bank_utr_no") + "|" + amount);

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 36, 36, 36, 36);
            PdfWriter.getInstance(doc, out);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, new Color(15, 39, 71));
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, new Color(180, 83, 9));
            Font labelFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.DARK_GRAY);
            Font valueFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.BLACK);
            Font noteFont = FontFactory.getFont(FontFactory.HELVETICA_OBLIQUE, 8, Color.GRAY);

            Paragraph header = new Paragraph("NASHIK MUNICIPAL CORPORATION (NMC)", titleFont);
            header.setAlignment(Element.ALIGN_CENTER);
            doc.add(header);

            Paragraph subHeader = new Paragraph(
                    isRefund ? "OFFICIAL EMD REFUND RECEIPT" : "OFFICIAL E-AUCTION PAYMENT RECEIPT",
                    subFont);
            subHeader.setAlignment(Element.ALIGN_CENTER);
            subHeader.setSpacingAfter(14f);
            doc.add(subHeader);

            PdfPTable table = new PdfPTable(2);
            table.setWidthPercentage(100);
            table.setWidths(new float[]{38f, 62f});

            addRow(table, "Receipt Number", receiptNo, labelFont, valueFont);
            addRow(table, "Payment Status", status, labelFont, valueFont);
            addRow(table, "Payment Purpose", purpose, labelFont, valueFont);
            addRow(table, "Amount (INR)", "INR " + amount.toPlainString(), labelFont, valueFont);
            addRow(table, "Gateway / Channel", String.valueOf(row.get("gateway_name")), labelFont, valueFont);
            addRow(table, "Gateway Transaction ID", String.valueOf(row.get("gateway_txn_id")), labelFont, valueFont);
            addRow(table, "Bank UTR / Reference", String.valueOf(row.get("bank_utr_no")), labelFont, valueFont);
            addRow(table, "Split-Ledger Account", splitLedger, labelFont, valueFont);
            addRow(table, "Payment Timestamp (IST)", paidIst, labelFont, valueFont);
            addRow(table, "Tender / Auction No", String.valueOf(row.get("tender_no")), labelFont, valueFont);
            addRow(table, "Shop No & Complex", row.get("shop_no") + " - " + row.get("complex_name"), labelFont, valueFont);
            addRow(table, "Application No", String.valueOf(row.get("application_no")), labelFont, valueFont);
            addRow(table, "Payer Name", String.valueOf(row.get("citizen_name")), labelFont, valueFont);
            if (row.get("firm_name") != null) {
                addRow(table, "Firm / Business Name", String.valueOf(row.get("firm_name")), labelFont, valueFont);
            }
            addRow(table, "Registered Mobile", String.valueOf(row.get("mobile")), labelFont, valueFont);
            addRow(table, "Masked PAN", maskPan((String) row.get("pan_no")), labelFont, valueFont);
            addRow(table, "STQC Receipt Hash (SHA-256)", verificationHash, labelFont, valueFont);

            doc.add(table);

            Paragraph footer = new Paragraph(
                    "\nThis is a system-generated official payment receipt from the NMC Commercial Shop E-Auction Portal. "
                            + "No physical signature is required.",
                    noteFont);
            footer.setSpacingBefore(12f);
            doc.add(footer);

            doc.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate payment receipt PDF", ex);
        }
    }

    private void addRow(PdfPTable table, String label, String value, Font labelFont, Font valueFont) {
        PdfPCell c1 = new PdfPCell(new Phrase(label, labelFont));
        c1.setBackgroundColor(new Color(248, 250, 252));
        c1.setPadding(6f);
        PdfPCell c2 = new PdfPCell(new Phrase(value != null ? value : "-", valueFont));
        c2.setPadding(6f);
        table.addCell(c1);
        table.addCell(c2);
    }

    private String maskPan(String pan) {
        if (pan == null || pan.length() != 10) return "**********";
        return pan.substring(0, 2) + "****" + pan.substring(6);
    }
}
