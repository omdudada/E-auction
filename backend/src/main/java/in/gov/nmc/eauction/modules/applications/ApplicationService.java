package in.gov.nmc.eauction.modules.applications;

import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.crypto.CryptoService;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.common.storage.MinioStorageService;
import in.gov.nmc.eauction.modules.applications.ApplicationDtos.ScrutinyDecisionRequest;
import in.gov.nmc.eauction.modules.applications.ApplicationDtos.VerifyDocumentRequest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ApplicationService {
    private static final Set<String> ALLOWED_DOC_TYPES = Set.of(
            "PAN", "AADHAAR", "CASTE_CERT", "DOMICILE", "SOLVENCY", "AFFIDAVIT");

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final CryptoService crypto;
    private final MinioStorageService storage;

    public ApplicationService(
            JdbcTemplate jdbc,
            AuditService audit,
            CryptoService crypto,
            MinioStorageService storage) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.crypto = crypto;
        this.storage = storage;
    }

    @Transactional
    public Map<String, Object> applyToAuction(Long auctionId, AuthPrincipal actor, String ipAddress) {
        if (!"CITIZEN".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only registered citizens can apply");
        }

        List<Map<String, Object>> auctions = jdbc.queryForList(
                """
                SELECT a.auction_id, a.tender_no, a.auction_status, s.reserved_category
                FROM ea_auctions a
                JOIN ea_shops s ON s.shop_id = a.shop_id
                WHERE a.auction_id = ?
                """,
                auctionId);
        if (auctions.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }

        Map<String, Object> auction = auctions.get(0);
        String aucStatus = (String) auction.get("auction_status");
        if (!"PUBLISHED".equals(aucStatus) && !"SCRUTINY".equals(aucStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Applications are only accepted when auction is PUBLISHED or SCRUTINY");
        }

        String shopCategory = (String) auction.get("reserved_category");
        String citizenCategory = jdbc.queryForObject(
                "SELECT reservation_category FROM ea_citizens WHERE citizen_id = ?",
                String.class,
                actor.sub());
        if (!"OPEN".equals(shopCategory) && !shopCategory.equalsIgnoreCase(citizenCategory)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Shop is reserved for category " + shopCategory + " (your profile: " + citizenCategory + ")");
        }

        List<Long> existing = jdbc.queryForList(
                "SELECT application_id FROM ea_bidder_applications WHERE auction_id = ? AND citizen_id = ?",
                Long.class,
                auctionId,
                actor.sub());
        if (!existing.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You have already applied for this auction");
        }

        String appNo = "APP-" + auctionId + "-" + actor.sub() + "-"
                + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        Long applicationId = jdbc.queryForObject(
                """
                INSERT INTO ea_bidder_applications (auction_id, citizen_id, application_no)
                VALUES (?, ?, ?)
                RETURNING application_id
                """,
                Long.class,
                auctionId,
                actor.sub(),
                appNo);

        audit.log(
                "CITIZEN",
                actor.sub(),
                "APPLICATION_SUBMITTED",
                "ea_bidder_applications",
                applicationId,
                null,
                Map.of("auctionId", auctionId, "applicationNo", appNo),
                ipAddress);

        return Map.of(
                "applicationId", applicationId,
                "applicationNo", appNo,
                "scrutinyStatus", "PENDING",
                "isEligibleToBid", false);
    }

    public List<Map<String, Object>> listMyApplications(AuthPrincipal actor) {
        if (!"CITIZEN".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Citizen access only");
        }
        return fetchApplications("WHERE app.citizen_id = ?", List.of(actor.sub()), false);
    }

    public List<Map<String, Object>> listAllApplications(Long auctionId, String scrutinyStatus) {
        StringBuilder where = new StringBuilder("WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (auctionId != null) {
            where.append(" AND app.auction_id = ?");
            params.add(auctionId);
        }
        if (scrutinyStatus != null && !scrutinyStatus.isBlank()) {
            where.append(" AND app.scrutiny_status = ?");
            params.add(scrutinyStatus.trim().toUpperCase());
        }
        return fetchApplications(where.toString(), params, true);
    }

    private List<Map<String, Object>> fetchApplications(
            String whereClause,
            List<Object> params,
            boolean includeBidderDetails) {
        String sql = """
                SELECT app.application_id, app.auction_id, app.citizen_id, app.application_no,
                       app.tender_fee_paid, app.emd_paid, app.scrutiny_status, app.scrutiny_remarks,
                       app.shortfall_deadline, app.shortfall_count,
                       app.scrutinized_at, app.is_eligible_to_bid, app.created_at,
                       a.tender_no, a.auction_title, a.tender_fee, a.emd_amount, a.auction_status,
                       s.shop_no, s.complex_name, s.reserved_category,
                       c.name AS citizen_name, c.firm_name, c.mobile, c.pan_no, c.reservation_category AS citizen_category
                FROM ea_bidder_applications app
                JOIN ea_auctions a ON a.auction_id = app.auction_id
                JOIN ea_shops s ON s.shop_id = a.shop_id
                JOIN ea_citizens c ON c.citizen_id = app.citizen_id
                """ + whereClause + " ORDER BY app.application_id DESC";

        List<Map<String, Object>> apps = jdbc.query(sql, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            long appId = rs.getLong("application_id");
            row.put("applicationId", appId);
            row.put("auctionId", rs.getLong("auction_id"));
            row.put("citizenId", rs.getLong("citizen_id"));
            row.put("applicationNo", rs.getString("application_no"));
            row.put("tenderFeePaid", rs.getBoolean("tender_fee_paid"));
            row.put("emdPaid", rs.getBoolean("emd_paid"));
            row.put("scrutinyStatus", rs.getString("scrutiny_status"));
            row.put("scrutinyRemarks", rs.getString("scrutiny_remarks"));
            Timestamp sfTs = rs.getTimestamp("shortfall_deadline");
            row.put("shortfallDeadline", sfTs != null ? sfTs.toInstant().toString() : null);
            row.put("shortfallCount", rs.getInt("shortfall_count"));
            Timestamp scrTs = rs.getTimestamp("scrutinized_at");
            row.put("scrutinizedAt", scrTs != null ? scrTs.toInstant().toString() : null);
            row.put("isEligibleToBid", rs.getBoolean("is_eligible_to_bid"));
            row.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
            row.put("tenderNo", rs.getString("tender_no"));
            row.put("auctionTitle", rs.getString("auction_title"));
            row.put("tenderFee", rs.getBigDecimal("tender_fee"));
            row.put("emdAmount", rs.getBigDecimal("emd_amount"));
            row.put("auctionStatus", rs.getString("auction_status"));
            row.put("shopNo", rs.getString("shop_no"));
            row.put("complexName", rs.getString("complex_name"));
            row.put("reservedCategory", rs.getString("reserved_category"));
            if (includeBidderDetails) {
                row.put("citizenName", rs.getString("citizen_name"));
                row.put("firmName", rs.getString("firm_name"));
                row.put("mobile", rs.getString("mobile"));
                String pan = rs.getString("pan_no");
                row.put("panMasked", pan != null && pan.length() == 10
                        ? pan.substring(0, 2) + "****" + pan.substring(6)
                        : "**********");
                row.put("citizenCategory", rs.getString("citizen_category"));
            }
            return row;
        }, params.toArray());

        for (Map<String, Object> app : apps) {
            Long appId = (Long) app.get("applicationId");
            List<Map<String, Object>> docs = jdbc.query(
                    """
                    SELECT doc_id, doc_type, file_path, file_sha256, verification_status, verified_at, created_at
                    FROM ea_bidder_documents
                    WHERE application_id = ?
                    ORDER BY doc_id DESC
                    """,
                    (rs, rowNum) -> {
                        Map<String, Object> d = new LinkedHashMap<>();
                        d.put("docId", rs.getLong("doc_id"));
                        d.put("docType", rs.getString("doc_type"));
                        d.put("filePath", rs.getString("file_path"));
                        d.put("fileSha256", rs.getString("file_sha256"));
                        d.put("verificationStatus", rs.getString("verification_status"));
                        Timestamp vTs = rs.getTimestamp("verified_at");
                        d.put("verifiedAt", vTs != null ? vTs.toInstant().toString() : null);
                        d.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
                        return d;
                    },
                    appId);
            app.put("documents", docs);
        }
        return apps;
    }

    @Transactional
    public Map<String, Object> uploadDocument(
            Long applicationId,
            String docType,
            MultipartFile file,
            AuthPrincipal actor,
            String ipAddress) {
        if (!"CITIZEN".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only citizens can upload KYC documents");
        }
        String normalizedType = docType != null ? docType.trim().toUpperCase() : "";
        if (!ALLOWED_DOC_TYPES.contains(normalizedType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported docType: " + docType);
        }
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Uploaded file cannot be empty");
        }

        List<Map<String, Object>> apps = jdbc.queryForList(
                """
                SELECT application_id, citizen_id, scrutiny_status, shortfall_deadline
                FROM ea_bidder_applications
                WHERE application_id = ?
                FOR UPDATE
                """,
                applicationId);
        if (apps.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found");
        }
        Map<String, Object> appRow = apps.get(0);
        Long ownerId = ((Number) appRow.get("citizen_id")).longValue();
        if (!ownerId.equals(actor.sub())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not own this application");
        }
        String currentScrutiny = (String) appRow.get("scrutiny_status");
        if ("APPROVED".equals(currentScrutiny) || "REJECTED".equals(currentScrutiny)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "KYC documents cannot be modified after scrutiny is " + currentScrutiny);
        }
        if ("SHORTFALL_RAISED".equals(currentScrutiny)) {
            Timestamp sfDeadline = (Timestamp) appRow.get("shortfall_deadline");
            if (sfDeadline != null && Instant.now().isAfter(sfDeadline.toInstant())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Shortfall clarification window has expired");
            }
        }

        try {
            byte[] plainBytes = file.getBytes();
            String sha256 = crypto.sha256Hex(plainBytes);
            String safeName = sanitizeFilename(file.getOriginalFilename());
            String objectKey = String.format(
                    "citizens/%d/apps/%d/%s-%d-%s.enc",
                    actor.sub(),
                    applicationId,
                    normalizedType,
                    Instant.now().toEpochMilli(),
                    safeName);

            storage.putEncryptedObject(storage.getKycBucket(), objectKey, plainBytes, file.getContentType());

            Long docId = jdbc.queryForObject(
                    """
                    INSERT INTO ea_bidder_documents (application_id, citizen_id, doc_type, file_path, file_sha256)
                    VALUES (?, ?, ?, ?, ?)
                    RETURNING doc_id
                    """,
                    Long.class,
                    applicationId,
                    actor.sub(),
                    normalizedType,
                    objectKey,
                    sha256);

            if ("SHORTFALL_RAISED".equals(currentScrutiny)) {
                jdbc.update(
                        """
                        UPDATE ea_bidder_applications
                        SET scrutiny_status = 'PENDING',
                            updated_at = CURRENT_TIMESTAMP
                        WHERE application_id = ?
                        """,
                        applicationId);
            }

            audit.log(
                    "CITIZEN",
                    actor.sub(),
                    "KYC_DOCUMENT_UPLOADED",
                    "ea_bidder_documents",
                    docId,
                    null,
                    Map.of("applicationId", applicationId, "docType", normalizedType, "fileSha256", sha256),
                    ipAddress);

            return Map.of(
                    "docId", docId,
                    "docType", normalizedType,
                    "filePath", objectKey,
                    "fileSha256", sha256,
                    "verificationStatus", "PENDING");
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to encrypt and store document: " + ex.getMessage());
        }
    }

    public record DownloadedDocument(byte[] bytes, String fileName, String sha256) {}

    public DownloadedDocument downloadDocument(Long docId, AuthPrincipal actor) {
        List<Map<String, Object>> docs = jdbc.queryForList(
                "SELECT doc_id, citizen_id, doc_type, file_path, file_sha256 FROM ea_bidder_documents WHERE doc_id = ?",
                docId);
        if (docs.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        }
        Map<String, Object> doc = docs.get(0);
        Long ownerId = ((Number) doc.get("citizen_id")).longValue();

        if ("CITIZEN".equals(actor.actorType())) {
            if (!ownerId.equals(actor.sub())) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
            }
        } else if (!actor.hasPermission("documents", "read")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Missing permission: documents:read");
        }

        try {
            String objectKey = (String) doc.get("file_path");
            byte[] plain = storage.getDecryptedObject(storage.getKycBucket(), objectKey);
            String rawName = objectKey.substring(objectKey.lastIndexOf('/') + 1).replaceAll("\\.enc$", "");
            return new DownloadedDocument(plain, rawName, (String) doc.get("file_sha256"));
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to decrypt document from MinIO: " + ex.getMessage());
        }
    }

    @Transactional
    public Map<String, Object> verifyDocument(
            Long docId,
            VerifyDocumentRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> docs = jdbc.queryForList(
                "SELECT doc_id, application_id, doc_type, verification_status FROM ea_bidder_documents WHERE doc_id = ? FOR UPDATE",
                docId);
        if (docs.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        }
        String oldStatus = (String) docs.get(0).get("verification_status");

        jdbc.update(
                """
                UPDATE ea_bidder_documents
                SET verification_status = ?, verified_by = ?, verified_at = CURRENT_TIMESTAMP
                WHERE doc_id = ?
                """,
                dto.verificationStatus(),
                actor.sub(),
                docId);

        audit.log(
                "STAFF",
                actor.sub(),
                "KYC_DOCUMENT_" + dto.verificationStatus(),
                "ea_bidder_documents",
                docId,
                Map.of("verificationStatus", oldStatus),
                Map.of("verificationStatus", dto.verificationStatus()),
                ipAddress);

        return Map.of("docId", docId, "verificationStatus", dto.verificationStatus());
    }

    @Transactional
    public Map<String, Object> decideScrutiny(
            Long applicationId,
            ScrutinyDecisionRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> apps = jdbc.queryForList(
                """
                SELECT application_id, citizen_id, emd_paid, scrutiny_status, shortfall_count, is_eligible_to_bid
                FROM ea_bidder_applications
                WHERE application_id = ?
                FOR UPDATE
                """,
                applicationId);
        if (apps.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found");
        }

        Map<String, Object> app = apps.get(0);
        String oldStatus = (String) app.get("scrutiny_status");
        boolean emdPaid = Boolean.TRUE.equals(app.get("emd_paid"));
        int shortfallCount = ((Number) app.get("shortfall_count")).intValue();
        String remarks = dto.scrutinyRemarks() != null ? dto.scrutinyRemarks().trim() : null;

        if ("SHORTFALL_RAISED".equals(dto.scrutinyStatus())) {
            if (shortfallCount >= 1) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "One-time shortfall clarification query was already raised for this application");
            }
            if (remarks == null || remarks.isBlank()) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "Scrutiny remarks explaining the missing/unclear document are required");
            }
            int hours = dto.shortfallHours() != null ? dto.shortfallHours() : 48;
            Timestamp deadline = Timestamp.from(Instant.now().plusSeconds(hours * 3600L));

            jdbc.update(
                    """
                    UPDATE ea_bidder_applications
                    SET scrutiny_status = 'SHORTFALL_RAISED',
                        scrutiny_remarks = ?,
                        shortfall_deadline = ?,
                        shortfall_count = shortfall_count + 1,
                        scrutinized_by = ?,
                        scrutinized_at = CURRENT_TIMESTAMP,
                        is_eligible_to_bid = FALSE,
                        updated_at = CURRENT_TIMESTAMP
                    WHERE application_id = ?
                    """,
                    remarks,
                    deadline,
                    actor.sub(),
                    applicationId);

            audit.log(
                    "STAFF",
                    actor.sub(),
                    "APPLICATION_SCRUTINY_SHORTFALL_RAISED",
                    "ea_bidder_applications",
                    applicationId,
                    Map.of("scrutinyStatus", oldStatus),
                    Map.of("scrutinyStatus", "SHORTFALL_RAISED", "shortfallHours", hours),
                    ipAddress);

            return Map.of(
                    "applicationId", applicationId,
                    "scrutinyStatus", "SHORTFALL_RAISED",
                    "shortfallDeadline", deadline.toInstant().toString(),
                    "isEligibleToBid", false);
        }

        if ("APPROVED".equals(dto.scrutinyStatus())) {
            Integer docCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ea_bidder_documents WHERE application_id = ?",
                    Integer.class,
                    applicationId);
            if (docCount == null || docCount == 0) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "At least one KYC document must be uploaded before approval");
            }
            Integer unverified = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM ea_bidder_documents WHERE application_id = ? AND verification_status <> 'VERIFIED'",
                    Integer.class,
                    applicationId);
            if (unverified != null && unverified > 0) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "All uploaded KYC documents must be VERIFIED before approving scrutiny");
            }
        }

        boolean eligible = emdPaid && "APPROVED".equals(dto.scrutinyStatus());

        jdbc.update(
                """
                UPDATE ea_bidder_applications
                SET scrutiny_status = ?,
                    scrutiny_remarks = ?,
                    scrutinized_by = ?,
                    scrutinized_at = CURRENT_TIMESTAMP,
                    is_eligible_to_bid = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE application_id = ?
                """,
                dto.scrutinyStatus(),
                remarks,
                actor.sub(),
                eligible,
                applicationId);

        if ("APPROVED".equals(dto.scrutinyStatus())) {
            Long citizenId = ((Number) app.get("citizen_id")).longValue();
            jdbc.update(
                    "UPDATE ea_citizens SET kyc_status = 'VERIFIED', updated_at = CURRENT_TIMESTAMP WHERE citizen_id = ?",
                    citizenId);
        }

        audit.log(
                "STAFF",
                actor.sub(),
                "APPLICATION_SCRUTINY_" + dto.scrutinyStatus(),
                "ea_bidder_applications",
                applicationId,
                Map.of("scrutinyStatus", oldStatus),
                Map.of("scrutinyStatus", dto.scrutinyStatus(), "isEligibleToBid", eligible),
                ipAddress);

        return Map.of(
                "applicationId", applicationId,
                "scrutinyStatus", dto.scrutinyStatus(),
                "isEligibleToBid", eligible);
    }

    private String sanitizeFilename(String original) {
        if (original == null || original.isBlank()) return "document.bin";
        return original.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
