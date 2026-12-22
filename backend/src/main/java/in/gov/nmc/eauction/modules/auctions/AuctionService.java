package in.gov.nmc.eauction.modules.auctions;

import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.crypto.CryptoService;
import in.gov.nmc.eauction.common.crypto.DscVerificationService;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.modules.allotments.AllotmentService;
import in.gov.nmc.eauction.modules.auctions.AuctionDtos.CancelAuctionRequest;
import in.gov.nmc.eauction.modules.auctions.AuctionDtos.CreateAuctionRequest;
import in.gov.nmc.eauction.modules.auctions.AuctionDtos.PublishAuctionDscRequest;
import in.gov.nmc.eauction.modules.bidding.AuctionWebSocketHandler;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuctionService {
    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final CryptoService crypto;
    private final DscVerificationService dsc;
    private final AuctionWebSocketHandler wsHandler;
    private final AllotmentService allotmentService;

    public AuctionService(
            JdbcTemplate jdbc,
            AuditService audit,
            CryptoService crypto,
            DscVerificationService dsc,
            AuctionWebSocketHandler wsHandler,
            AllotmentService allotmentService) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.crypto = crypto;
        this.dsc = dsc;
        this.wsHandler = wsHandler;
        this.allotmentService = allotmentService;
    }

    public List<Map<String, Object>> listAuctions(
            AuthPrincipal principal,
            Long divisionId,
            String status) {
        boolean isStaff = principal != null && "STAFF".equals(principal.actorType());

        StringBuilder sql = new StringBuilder(
                """
                SELECT a.auction_id, a.tender_no, a.shop_id, a.auction_title,
                       a.tender_fee, a.emd_amount, a.min_bid_increment,
                       a.doc_submission_start, a.doc_submission_end,
                       a.auction_start_time, a.auction_end_time, a.extended_end_time,
                       a.anti_sniping_window_sec, a.anti_sniping_extend_sec, a.max_extensions,
                       a.current_highest_bid, a.auction_status, a.published_dsc_hash, a.created_at,
                       s.shop_no, s.complex_name, s.floor_no, s.carpet_area_sqft,
                       s.reserved_category, s.base_reserve_price, s.monthly_rent,
                       s.latitude, s.longitude,
                       d.division_id, d.division_name, d.division_code
                FROM ea_auctions a
                JOIN ea_shops s ON s.shop_id = a.shop_id
                JOIN ea_divisions d ON d.division_id = s.division_id
                WHERE s.deleted_at IS NULL
                """);

        List<Object> params = new ArrayList<>();
        if (!isStaff) {
            sql.append(" AND a.auction_status IN ('PUBLISHED', 'SCRUTINY', 'LIVE', 'CLOSED', 'AWARDED')");
        }
        if (divisionId != null) {
            sql.append(" AND d.division_id = ?");
            params.add(divisionId);
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND a.auction_status = ?");
            params.add(status.trim().toUpperCase());
        }
        sql.append(" ORDER BY a.auction_id DESC");

        return jdbc.query(sql.toString(), (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("auctionId", rs.getLong("auction_id"));
            row.put("tenderNo", rs.getString("tender_no"));
            row.put("shopId", rs.getLong("shop_id"));
            row.put("auctionTitle", rs.getString("auction_title"));
            row.put("tenderFee", rs.getBigDecimal("tender_fee"));
            row.put("emdAmount", rs.getBigDecimal("emd_amount"));
            row.put("minBidIncrement", rs.getBigDecimal("min_bid_increment"));
            row.put("docSubmissionStart", rs.getTimestamp("doc_submission_start").toInstant().toString());
            row.put("docSubmissionEnd", rs.getTimestamp("doc_submission_end").toInstant().toString());
            row.put("auctionStartTime", rs.getTimestamp("auction_start_time").toInstant().toString());
            row.put("auctionEndTime", rs.getTimestamp("auction_end_time").toInstant().toString());
            Timestamp extTs = rs.getTimestamp("extended_end_time");
            row.put("extendedEndTime", extTs != null ? extTs.toInstant().toString() : null);
            row.put("antiSnipingWindowSec", rs.getInt("anti_sniping_window_sec"));
            row.put("antiSnipingExtendSec", rs.getInt("anti_sniping_extend_sec"));
            row.put("maxExtensions", rs.getInt("max_extensions"));
            row.put("currentHighestBid", rs.getBigDecimal("current_highest_bid"));
            row.put("auctionStatus", rs.getString("auction_status"));
            row.put("publishedDscHash", rs.getString("published_dsc_hash"));
            row.put("shopNo", rs.getString("shop_no"));
            row.put("complexName", rs.getString("complex_name"));
            row.put("floorNo", rs.getString("floor_no"));
            row.put("carpetAreaSqft", rs.getBigDecimal("carpet_area_sqft"));
            row.put("reservedCategory", rs.getString("reserved_category"));
            row.put("baseReservePrice", rs.getBigDecimal("base_reserve_price"));
            row.put("monthlyRent", rs.getBigDecimal("monthly_rent"));
            row.put("latitude", rs.getBigDecimal("latitude"));
            row.put("longitude", rs.getBigDecimal("longitude"));
            row.put("divisionId", rs.getLong("division_id"));
            row.put("divisionName", rs.getString("division_name"));
            row.put("divisionCode", rs.getString("division_code"));
            return row;
        }, params.toArray());
    }

    @Transactional
    public Map<String, Object> createDraftAuction(
            CreateAuctionRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        if (dto.docSubmissionEnd().isBefore(dto.docSubmissionStart())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "docSubmissionEnd must be on or after docSubmissionStart");
        }
        if (!dto.auctionEndTime().isAfter(dto.auctionStartTime())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "auctionEndTime must be after auctionStartTime");
        }

        List<Map<String, Object>> shops = jdbc.queryForList(
                "SELECT shop_id, shop_status FROM ea_shops WHERE shop_id = ? AND deleted_at IS NULL FOR UPDATE",
                dto.shopId());
        if (shops.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        if (!"AVAILABLE".equals(shops.get(0).get("shop_status"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Shop must be in AVAILABLE status to create an auction");
        }

        int windowSec = dto.antiSnipingWindowSec() != null ? dto.antiSnipingWindowSec() : 300;
        int extendSec = dto.antiSnipingExtendSec() != null ? dto.antiSnipingExtendSec() : 300;
        int maxExt = dto.maxExtensions() != null ? dto.maxExtensions() : 10;

        Long auctionId;
        try {
            auctionId = jdbc.queryForObject(
                    """
                    INSERT INTO ea_auctions (
                        tender_no, shop_id, auction_title, tender_fee, emd_amount, min_bid_increment,
                        doc_submission_start, doc_submission_end, auction_start_time, auction_end_time,
                        anti_sniping_window_sec, anti_sniping_extend_sec, max_extensions,
                        auction_status, created_by
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?)
                    RETURNING auction_id
                    """,
                    Long.class,
                    dto.tenderNo().trim(),
                    dto.shopId(),
                    dto.auctionTitle().trim(),
                    dto.tenderFee(),
                    dto.emdAmount(),
                    dto.minBidIncrement(),
                    Timestamp.from(dto.docSubmissionStart().toInstant()),
                    Timestamp.from(dto.docSubmissionEnd().toInstant()),
                    Timestamp.from(dto.auctionStartTime().toInstant()),
                    Timestamp.from(dto.auctionEndTime().toInstant()),
                    windowSec,
                    extendSec,
                    maxExt,
                    actor.sub());
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tender number already exists");
        }

        Map<String, Object> auditVals = new LinkedHashMap<>();
        auditVals.put("tenderNo", dto.tenderNo().trim());
        auditVals.put("shopId", dto.shopId());
        auditVals.put("emdAmount", dto.emdAmount());
        auditVals.put("status", "DRAFT");
        audit.log("STAFF", actor.sub(), "AUCTION_DRAFT_CREATED", "ea_auctions", auctionId, null, auditVals, ipAddress);

        return Map.of("auctionId", auctionId, "auctionStatus", "DRAFT");
    }

    @Transactional
    public Map<String, Object> approveAndPublishWithDsc(
            Long auctionId,
            PublishAuctionDscRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT a.auction_id, a.tender_no, a.shop_id, a.auction_title,
                       a.tender_fee, a.emd_amount, a.min_bid_increment,
                       a.auction_start_time, a.auction_end_time, a.auction_status,
                       s.base_reserve_price, s.shop_status
                FROM ea_auctions a
                JOIN ea_shops s ON s.shop_id = a.shop_id
                WHERE a.auction_id = ?
                FOR UPDATE OF a, s
                """,
                auctionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }

        Map<String, Object> auction = rows.get(0);
        if (!"DRAFT".equals(auction.get("auction_status"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only DRAFT auctions can be approved and published");
        }
        if (!"AVAILABLE".equals(auction.get("shop_status"))) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Shop is no longer AVAILABLE for auction");
        }

        Map<String, Object> canonicalTender = new LinkedHashMap<>();
        canonicalTender.put("auctionId", auctionId);
        canonicalTender.put("tenderNo", auction.get("tender_no"));
        canonicalTender.put("shopId", auction.get("shop_id"));
        canonicalTender.put("baseReservePrice", String.valueOf(auction.get("base_reserve_price")));
        canonicalTender.put("emdAmount", String.valueOf(auction.get("emd_amount")));
        canonicalTender.put("minBidIncrement", String.valueOf(auction.get("min_bid_increment")));
        canonicalTender.put("auctionStartTime", ((Timestamp) auction.get("auction_start_time")).toInstant().toString());
        canonicalTender.put("auctionEndTime", ((Timestamp) auction.get("auction_end_time")).toInstant().toString());

        String canonicalPayload = crypto.canonicalJson(canonicalTender);
        String expectedSerial = jdbc.queryForObject(
                "SELECT dsc_serial_no FROM ea_users WHERE user_id = ?",
                String.class,
                actor.sub());
        String signatureMode = dto != null ? dto.signatureMode() : null;
        if (!"DEV_SIMULATED".equalsIgnoreCase(signatureMode)
                && (expectedSerial == null || expectedSerial.isBlank())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bind your Class-3 DSC token before signing auction notices");
        }
        var dscResult = dsc.verifyOrSimulate(
                canonicalPayload,
                dto != null ? dto.pkcs7SignatureBase64() : null,
                signatureMode,
                expectedSerial);

        Long shopId = ((Number) auction.get("shop_id")).longValue();
        jdbc.update(
                """
                UPDATE ea_auctions
                SET auction_status = 'PUBLISHED',
                    published_dsc_hash = ?,
                    updated_by = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE auction_id = ?
                """,
                dscResult.signatureHash(),
                actor.sub(),
                auctionId);

        jdbc.update(
                "UPDATE ea_shops SET shop_status = 'IN_AUCTION', updated_by = ?, updated_at = CURRENT_TIMESTAMP WHERE shop_id = ?",
                actor.sub(),
                shopId);

        audit.log(
                "STAFF",
                actor.sub(),
                "AUCTION_PUBLISHED_DSC",
                "ea_auctions",
                auctionId,
                Map.of("auctionStatus", "DRAFT"),
                Map.of(
                        "auctionStatus", "PUBLISHED",
                        "publishedDscHash", dscResult.signatureHash(),
                        "dscMode", dscResult.mode(),
                        "signerSubject", dscResult.signerSubject()),
                ipAddress);

        return Map.of(
                "auctionId", auctionId,
                "auctionStatus", "PUBLISHED",
                "publishedDscHash", dscResult.signatureHash(),
                "dscMode", dscResult.mode(),
                "signerSubject", dscResult.signerSubject());
    }

    @Transactional
    public Map<String, Object> cancelAuction(
            Long auctionId,
            CancelAuctionRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT auction_id, shop_id, auction_status FROM ea_auctions WHERE auction_id = ? FOR UPDATE",
                auctionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }

        Map<String, Object> auction = rows.get(0);
        String oldStatus = (String) auction.get("auction_status");
        if ("CLOSED".equals(oldStatus) || "AWARDED".equals(oldStatus) || "CANCELLED".equals(oldStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Auction cannot be cancelled in status " + oldStatus);
        }

        Long shopId = ((Number) auction.get("shop_id")).longValue();
        jdbc.update(
                "UPDATE ea_auctions SET auction_status = 'CANCELLED', updated_by = ?, updated_at = CURRENT_TIMESTAMP WHERE auction_id = ?",
                actor.sub(),
                auctionId);

        if ("PUBLISHED".equals(oldStatus) || "SCRUTINY".equals(oldStatus) || "LIVE".equals(oldStatus)) {
            jdbc.update(
                    "UPDATE ea_shops SET shop_status = 'AVAILABLE', updated_by = ?, updated_at = CURRENT_TIMESTAMP WHERE shop_id = ? AND shop_status = 'IN_AUCTION'",
                    actor.sub(),
                    shopId);
        }

        audit.log(
                "STAFF",
                actor.sub(),
                "AUCTION_CANCELLED",
                "ea_auctions",
                auctionId,
                Map.of("auctionStatus", oldStatus),
                Map.of("auctionStatus", "CANCELLED", "reason", dto.reason().trim()),
                ipAddress);

        return Map.of("auctionId", auctionId, "auctionStatus", "CANCELLED");
    }

    @Transactional
    public Map<String, Object> startLiveAuction(
            Long auctionId,
            Integer durationMinutes,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT auction_id, auction_status, auction_start_time, auction_end_time FROM ea_auctions WHERE auction_id = ? FOR UPDATE",
                auctionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }
        Map<String, Object> a = rows.get(0);
        String oldStatus = (String) a.get("auction_status");
        if (!"PUBLISHED".equals(oldStatus) && !"SCRUTINY".equals(oldStatus)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only PUBLISHED or SCRUTINY auctions can go LIVE (current: " + oldStatus + ")");
        }

        Instant now = Instant.now();
        Instant start = ((Timestamp) a.get("auction_start_time")).toInstant();
        Instant end = ((Timestamp) a.get("auction_end_time")).toInstant();
        Instant newStart = start.isAfter(now) ? now : start;
        Instant newEnd = end;
        if (durationMinutes != null && durationMinutes > 0) {
            newEnd = now.plus(durationMinutes, ChronoUnit.MINUTES);
        } else if (!end.isAfter(now)) {
            newEnd = now.plus(60, ChronoUnit.MINUTES);
        }

        jdbc.update(
                """
                UPDATE ea_auctions
                SET auction_status = 'LIVE',
                    auction_start_time = ?,
                    auction_end_time = ?,
                    updated_by = ?,
                    updated_at = CURRENT_TIMESTAMP
                WHERE auction_id = ?
                """,
                Timestamp.from(newStart),
                Timestamp.from(newEnd),
                actor.sub(),
                auctionId);

        audit.log(
                "STAFF",
                actor.sub(),
                "AUCTION_STARTED_LIVE",
                "ea_auctions",
                auctionId,
                Map.of("auctionStatus", oldStatus),
                Map.of("auctionStatus", "LIVE", "auctionEndTime", newEnd.toString()),
                ipAddress);

        wsHandler.broadcastAuctionUpdate(auctionId, Map.of(
                "type", "AUCTION_STATUS_CHANGED",
                "auctionId", auctionId,
                "auctionStatus", "LIVE"));

        return Map.of(
                "auctionId", auctionId,
                "auctionStatus", "LIVE",
                "auctionStartTime", newStart.toString(),
                "auctionEndTime", newEnd.toString());
    }

    @Transactional
    public Map<String, Object> closeAuction(
            Long auctionId,
            AuthPrincipal actor,
            String ipAddress) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT auction_id, auction_status, current_highest_bid, h1_citizen_id FROM ea_auctions WHERE auction_id = ? FOR UPDATE",
                auctionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }
        Map<String, Object> a = rows.get(0);
        String oldStatus = (String) a.get("auction_status");
        if (!"LIVE".equals(oldStatus)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only LIVE auctions can be closed");
        }

        jdbc.update(
                "UPDATE ea_auctions SET auction_status = 'CLOSED', updated_by = ?, updated_at = CURRENT_TIMESTAMP WHERE auction_id = ?",
                actor.sub(),
                auctionId);

        Map<String, Object> newVals = new LinkedHashMap<>();
        newVals.put("auctionStatus", "CLOSED");
        if (a.get("current_highest_bid") != null) {
            newVals.put("winningBidAmount", a.get("current_highest_bid"));
        }
        if (a.get("h1_citizen_id") != null) {
            newVals.put("h1CitizenId", ((Number) a.get("h1_citizen_id")).longValue());
        }

        audit.log(
                "STAFF",
                actor.sub(),
                "AUCTION_CLOSED",
                "ea_auctions",
                auctionId,
                Map.of("auctionStatus", oldStatus),
                newVals,
                ipAddress);

        wsHandler.broadcastAuctionUpdate(auctionId, Map.of(
                "type", "AUCTION_STATUS_CHANGED",
                "auctionId", auctionId,
                "auctionStatus", "CLOSED"));

        allotmentService.autoSettleClosedAuctionSystem(auctionId);

        return newVals;
    }
}

