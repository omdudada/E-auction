package in.gov.nmc.eauction.modules.allotments;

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
import in.gov.nmc.eauction.modules.bidding.BiddingService;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class PdfReportService {
    private static final DateTimeFormatter IST_FMT =
            DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss.SSS 'IST'").withZone(ZoneId.of("Asia/Kolkata"));
    private static final Color NMC_NAVY = new Color(27, 54, 93);

    private final CryptoService crypto;

    public PdfReportService(CryptoService crypto) {
        this.crypto = crypto;
    }

    public byte[] generateComparativeBidStatement(
            Map<String, Object> auction,
            List<Map<String, Object>> bids) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 36, 36, 40, 40);
            PdfWriter.getInstance(doc, out);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 14, NMC_NAVY);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.DARK_GRAY);
            Font normalFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.BLACK);
            Font headFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);

            Paragraph header = new Paragraph("NASHIK MUNICIPAL CORPORATION (NMC)", titleFont);
            header.setAlignment(Element.ALIGN_CENTER);
            doc.add(header);

            Paragraph subtitle = new Paragraph("COMPARATIVE BID STATEMENT (CBS) - STQC AUDIT REPORT", subFont);
            subtitle.setAlignment(Element.ALIGN_CENTER);
            subtitle.setSpacingAfter(12);
            doc.add(subtitle);

            Long auctionId = ((Number) auction.get("auction_id")).longValue();
            doc.add(new Paragraph("Tender Reference: " + auction.get("tender_no"), normalFont));
            doc.add(new Paragraph("Auction Title: " + auction.get("auction_title"), normalFont));
            doc.add(new Paragraph(
                    "Property: " + auction.get("division_name") + " - " + auction.get("complex_name")
                            + " (Shop " + auction.get("shop_no") + ")",
                    normalFont));
            doc.add(new Paragraph("Base Reserve Price: INR " + auction.get("base_reserve_price")
                    + " | EMD: INR " + auction.get("emd_amount"), normalFont));
            doc.add(new Paragraph("Final Status: " + auction.get("auction_status")
                    + " | Highest Bid (H1): INR " + auction.get("current_highest_bid"), normalFont));
            doc.add(new Paragraph("Generated At: " + IST_FMT.format(Instant.now()), normalFont));
            doc.add(new Paragraph(" ", normalFont));

            PdfPTable table = new PdfPTable(new float[]{1.0f, 1.8f, 2.0f, 3.0f, 1.8f, 2.4f});
            table.setWidthPercentage(100);

            for (String col : List.of("Rank", "Masked Code", "Bid (INR)", "Server Timestamp (IST)", "Client IP", "DSC / Proxy Hash")) {
                PdfPCell cell = new PdfPCell(new Phrase(col, headFont));
                cell.setBackgroundColor(NMC_NAVY);
                cell.setPadding(5);
                table.addCell(cell);
            }

            int rank = 1;
            for (Map<String, Object> b : bids) {
                Long cid = ((Number) b.get("citizen_id")).longValue();
                Timestamp ts = (Timestamp) b.get("bid_timestamp");
                String hash = (String) b.get("dsc_signature_hash");
                String shortHash = (hash != null && hash.length() > 14) ? hash.substring(0, 14) + "..." : String.valueOf(hash);

                table.addCell(new Phrase("H" + rank++, normalFont));
                table.addCell(new Phrase(BiddingService.maskBidderCode(auctionId, cid), normalFont));
                table.addCell(new Phrase(String.valueOf(b.get("bid_amount")), normalFont));
                table.addCell(new Phrase(IST_FMT.format(ts.toInstant()), normalFont));
                table.addCell(new Phrase(String.valueOf(b.get("client_ip")), normalFont));
                table.addCell(new Phrase(shortHash, normalFont));
            }
            doc.add(table);

            String checksum = crypto.sha256Hex(auction.get("tender_no") + "|" + bids.size() + "|" + auction.get("current_highest_bid"));
            Paragraph footer = new Paragraph("\nCBS Tamper-Check SHA-256: " + checksum, normalFont);
            doc.add(footer);

            doc.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate CBS PDF", ex);
        }
    }

    public byte[] generateAllotmentLetter(
            Map<String, Object> allotment,
            String dscHash,
            String signerSubject) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4, 42, 42, 45, 45);
            PdfWriter.getInstance(doc, out);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 15, NMC_NAVY);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, Color.DARK_GRAY);
            Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.BLACK);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.BLACK);

            Paragraph header = new Paragraph("NASHIK MUNICIPAL CORPORATION (NMC)", titleFont);
            header.setAlignment(Element.ALIGN_CENTER);
            doc.add(header);

            Paragraph dept = new Paragraph("Estate & Commercial Property Department", subFont);
            dept.setAlignment(Element.ALIGN_CENTER);
            dept.setSpacingAfter(14);
            doc.add(dept);

            Paragraph title = new Paragraph("PROVISIONAL ALLOTMENT & DEMAND LETTER", boldFont);
            title.setAlignment(Element.ALIGN_CENTER);
            title.setSpacingAfter(14);
            doc.add(title);

            doc.add(new Paragraph("Allotment Letter No: " + allotment.get("allotment_letter_no"), boldFont));
            doc.add(new Paragraph("Tender Reference No: " + allotment.get("tender_no"), bodyFont));
            doc.add(new Paragraph("Issued Date: " + IST_FMT.format(Instant.now()), bodyFont));
            doc.add(new Paragraph(" ", bodyFont));

            doc.add(new Paragraph("To,", bodyFont));
            doc.add(new Paragraph(String.valueOf(allotment.get("winner_name")), boldFont));
            if (allotment.get("firm_name") != null) {
                doc.add(new Paragraph("Firm: " + allotment.get("firm_name"), bodyFont));
            }
            doc.add(new Paragraph("Mobile: " + allotment.get("mobile") + " | Email: " + allotment.get("email"), bodyFont));
            doc.add(new Paragraph(" ", bodyFont));

            doc.add(new Paragraph(
                    "Subject: Provisional Allotment of NMC Shop " + allotment.get("shop_no")
                            + " at " + allotment.get("complex_name")
                            + " (" + allotment.get("division_name") + ")",
                    boldFont));
            doc.add(new Paragraph(" ", bodyFont));

            BigDecimal winAmount = (BigDecimal) allotment.get("winning_bid_amount");
            BigDecimal emdAmount = (BigDecimal) allotment.get("emd_amount");
            BigDecimal balancePayable = winAmount.subtract(emdAmount).max(BigDecimal.ZERO);

            doc.add(new Paragraph("1. Winning H1 Bid Amount: INR " + winAmount, bodyFont));
            doc.add(new Paragraph("2. Earnest Money Deposit (EMD) Adjusted: INR " + emdAmount, bodyFont));
            doc.add(new Paragraph("3. Balance Lease Premium Payable (within 15 days): INR " + balancePayable, boldFont));
            doc.add(new Paragraph("4. Lease Tenure: " + allotment.get("lease_start_date") + " to " + allotment.get("lease_end_date"), bodyFont));
            doc.add(new Paragraph(" ", bodyFont));

            doc.add(new Paragraph("Digitally Signed & Authorized By: Deputy Municipal Commissioner (DMC), NMC", boldFont));
            doc.add(new Paragraph("DSC Signer: " + signerSubject, bodyFont));
            doc.add(new Paragraph("Class-3 DSC Signature Hash: " + dscHash, bodyFont));

            doc.close();
            return out.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate Allotment Letter PDF", ex);
        }
    }
}
