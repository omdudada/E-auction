package in.gov.nmc.eauction.modules.bidding;

import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.crypto.CryptoService;
import in.gov.nmc.eauction.common.crypto.DscVerificationService;
import in.gov.nmc.eauction.common.redis.RedisLockService;
import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.modules.bidding.BidDtos.PlaceBidRequest;
import in.gov.nmc.eauction.modules.bidding.BidDtos.SetAutoBidRequest;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BiddingService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate txTemplate;
    private final RedisLockService redisLock;
    private final AuditService audit;
    private final CryptoService crypto;
    private final DscVerificationService dsc;
    private final AuctionWebSocketHandler wsHandler;

    public BiddingService(
            JdbcTemplate jdbc,
            TransactionTemplate txTemplate,
            RedisLockService redisLock,
            AuditService audit,
            CryptoService crypto,
            DscVerificationService dsc,
            AuctionWebSocketHandler wsHandler) {
        this.jdbc = jdbc;
        this.txTemplate = txTemplate;
        this.redisLock = redisLock;
        this.audit = audit;
        this.crypto = crypto;
        this.dsc = dsc;
        this.wsHandler = wsHandler;
    }

    public static String maskBidderCode(Long auctionId, Long citizenId) {
        if (citizenId == null) return null;
        long code = 1000L + Math.floorMod(citizenId * 7919L + auctionId * 104729L, 9000L);
        return "Bidder-" + code;
    }

    public Map<String, Object> getRoomState(Long auctionId, AuthPrincipal principal) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT a.auction_id, a.tender_no, a.auction_title, a.min_bid_increment,
                       a.auction_start_time, a.auction_end_time, a.extended_end_time,
                       a.anti_sniping_window_sec, a.anti_sniping_extend_sec, a.max_extensions,
                       a.current_highest_bid, a.h1_citizen_id, a.auction_status,
                       s.shop_no, s.complex_name, s.base_reserve_price, s.reserved_category,
                       d.division_name
                FROM ea_auctions a
                JOIN ea_shops s ON s.shop_id = a.shop_id
                JOIN ea_divisions d ON d.division_id = s.division_id
                WHERE a.auction_id = ?
                """,
                auctionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }

        Map<String, Object> a = rows.get(0);
        BigDecimal reservePrice = (BigDecimal) a.get("base_reserve_price");
        BigDecimal minInc = (BigDecimal) a.get("min_bid_increment");
        BigDecimal currentH1 = (BigDecimal) a.get("current_highest_bid");
        Long h1CitizenId = a.get("h1_citizen_id") != null
                ? ((Number) a.get("h1_citizen_id")).longValue()
                : null;

        BigDecimal minNextBid = (currentH1 == null) ? reservePrice : currentH1.add(minInc);

        Timestamp startTs = (Timestamp) a.get("auction_start_time");
        Timestamp endTs = (Timestamp) a.get("auction_end_time");
        Timestamp extTs = (Timestamp) a.get("extended_end_time");
        Instant effectiveEnd = (extTs != null ? extTs : endTs).toInstant();
        Instant now = Instant.now();
        long remainingMs = Math.max(0L, Duration.between(now, effectiveEnd).toMillis());

        Integer extCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ea_bids WHERE auction_id = ? AND triggered_extension = TRUE",
                Integer.class,
                auctionId);

        List<Map<String, Object>> recentBids = jdbc.query(
                """
                SELECT bid_id, citizen_id, bid_amount, bid_timestamp, triggered_extension, dsc_signature_hash
                FROM ea_bids
                WHERE auction_id = ? AND bid_status = 'VALID'
                ORDER BY bid_amount DESC, bid_timestamp ASC
                LIMIT 25
                """,
                (rs, rowNum) -> {
                    long cId = rs.getLong("citizen_id");
                    String sig = rs.getString("dsc_signature_hash");
                    Map<String, Object> b = new LinkedHashMap<>();
                    b.put("bidId", rs.getLong("bid_id"));
                    b.put("rank", rowNum + 1);
                    b.put("maskedBidderCode", maskBidderCode(auctionId, cId));
                    b.put("isSelf", principal != null && "CITIZEN".equals(principal.actorType())
                            && principal.sub().equals(cId));
                    b.put("bidAmount", rs.getBigDecimal("bid_amount"));
                    b.put("bidTimestamp", rs.getTimestamp("bid_timestamp").toInstant().toString());
                    b.put("triggeredExtension", rs.getBoolean("triggered_extension"));
                    b.put("isAutoBid", sig != null && sig.startsWith("AUTO_PROXY:"));
                    b.put("dscHashShort", sig != null && sig.length() >= 12 ? sig.substring(0, 12) : sig);
                    return b;
                },
                auctionId);

        // Compute caller's rank & eligibility if logged in as citizen
        boolean isEligible = false;
        String myMaskedCode = null;
        Integer myRank = null;
        BigDecimal myAutoBidCeiling = null;

        if (principal != null && "CITIZEN".equals(principal.actorType())) {
            myMaskedCode = maskBidderCode(auctionId, principal.sub());
            List<Boolean> eligList = jdbc.queryForList(
                    "SELECT is_eligible_to_bid FROM ea_bidder_applications WHERE auction_id = ? AND citizen_id = ?",
                    Boolean.class,
                    auctionId,
                    principal.sub());
            isEligible = !eligList.isEmpty() && Boolean.TRUE.equals(eligList.get(0));

            String ceilingStr = redisLock.getAutoBidCeiling(auctionId, principal.sub());
            if (ceilingStr != null) {
                myAutoBidCeiling = new BigDecimal(ceilingStr);
            }

            List<Long> rankedCitizens = jdbc.queryForList(
                    """
                    SELECT citizen_id
                    FROM (
                        SELECT citizen_id, MAX(bid_amount) AS top_bid
                        FROM ea_bids
                        WHERE auction_id = ? AND bid_status = 'VALID'
                        GROUP BY citizen_id
                    ) t
                    ORDER BY top_bid DESC
                    """,
                    Long.class,
                    auctionId);
            int idx = rankedCitizens.indexOf(principal.sub());
            if (idx >= 0) {
                myRank = idx + 1;
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("auctionId", auctionId);
        out.put("tenderNo", a.get("tender_no"));
        out.put("auctionTitle", a.get("auction_title"));
        out.put("divisionName", a.get("division_name"));
        out.put("complexName", a.get("complex_name"));
        out.put("shopNo", a.get("shop_no"));
        out.put("reservedCategory", a.get("reserved_category"));
        out.put("auctionStatus", a.get("auction_status"));
        out.put("baseReservePrice", reservePrice);
        out.put("minBidIncrement", minInc);
        out.put("currentHighestBid", currentH1);
        out.put("h1MaskedCode", maskBidderCode(auctionId, h1CitizenId));
        out.put("minNextBid", minNextBid);
        out.put("auctionStartTime", startTs.toInstant().toString());
        out.put("auctionEndTime", endTs.toInstant().toString());
        out.put("effectiveEndTime", effectiveEnd.toString());
        out.put("serverTimeUtc", now.toString());
        out.put("remainingMs", remainingMs);
        out.put("extensionCount", extCount != null ? extCount : 0);
        out.put("maxExtensions", a.get("max_extensions"));
        out.put("antiSnipingWindowSec", a.get("anti_sniping_window_sec"));
        out.put("antiSnipingExtendSec", a.get("anti_sniping_extend_sec"));
        out.put("recentBids", recentBids);
        out.put("myMaskedCode", myMaskedCode);
        out.put("isEligibleToBid", isEligible);
        out.put("myRank", myRank);
        out.put("myAutoBidCeiling", myAutoBidCeiling);
        return out;
    }

    public Map<String, Object> placeBid(
            Long auctionId,
            PlaceBidRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        if (!"CITIZEN".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only eligible citizens can place bids");
        }

        String lockKey = "lock:auction:" + auctionId;
        String lockToken = acquireWithRetry(lockKey, 4000, 2000);
        if (lockToken == null) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Auction bid lock busy — please retry in a moment");
        }

        Map<String, Object> result;
        try {
            result = txTemplate.execute(status -> executeBidTransaction(auctionId, dto, actor, ipAddress));
        } finally {
            redisLock.releaseLock(lockKey, lockToken);
        }

        // Broadcast fresh masked snapshot to all WebSocket room subscribers after commit
        wsHandler.broadcastAuctionUpdate(auctionId, buildBroadcastSnapshot(auctionId));
        return result;
    }

    public Map<String, Object> setAutoBidCeiling(
            Long auctionId,
            SetAutoBidRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        if (!"CITIZEN".equals(actor.actorType())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only eligible citizens can configure proxy bids");
        }

        String lockKey = "lock:auction:" + auctionId;
        String lockToken = acquireWithRetry(lockKey, 4000, 2000);
        if (lockToken == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Auction lock busy");
        }

        Map<String, Object> out;
        try {
            out = txTemplate.execute(status -> {
                Boolean eligible = isCitizenEligible(auctionId, actor.sub());
                if (!eligible) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "You are not eligible to bid (EMD and Scrutiny approval required)");
                }
                List<Map<String, Object>> rows = jdbc.queryForList(
                        """
                        SELECT a.auction_status, a.current_highest_bid, a.min_bid_increment,
                               a.h1_citizen_id, s.base_reserve_price
                        FROM ea_auctions a
                        JOIN ea_shops s ON s.shop_id = a.shop_id
                        WHERE a.auction_id = ?
                        FOR UPDATE OF a
                        """,
                        auctionId);
                if (rows.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
                }
                Map<String, Object> a = rows.get(0);
                if (!"LIVE".equals(a.get("auction_status"))) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Auction is not LIVE");
                }

                BigDecimal reserve = (BigDecimal) a.get("base_reserve_price");
                BigDecimal minInc = (BigDecimal) a.get("min_bid_increment");
                BigDecimal currentH1 = (BigDecimal) a.get("current_highest_bid");
                BigDecimal minNext = (currentH1 == null) ? reserve : currentH1.add(minInc);

                if (dto.maxCeilingAmount().compareTo(minNext) < 0) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Auto-bid ceiling must be at least " + minNext);
                }

                redisLock.setAutoBidCeiling(auctionId, actor.sub(), dto.maxCeilingAmount().toPlainString());
                audit.log(
                        "CITIZEN",
                        actor.sub(),
                        "AUTO_BID_CEILING_SET",
                        "ea_auctions",
                        auctionId,
                        null,
                        Map.of("maxCeilingSet", true),
                        ipAddress);

                Long h1Citizen = a.get("h1_citizen_id") != null
                        ? ((Number) a.get("h1_citizen_id")).longValue()
                        : null;
                if (!actor.sub().equals(h1Citizen)) {
                    // Trigger an immediate opening/outbid step using the proxy ceiling
                    PlaceBidRequest autoStep = new PlaceBidRequest(minNext, null, "DEV_SIMULATED");
                    executeBidTransaction(auctionId, autoStep, actor, ipAddress, true);
                }

                return Map.of(
                        "auctionId", auctionId,
                        "autoBidActive", true,
                        "maxCeilingAmount", dto.maxCeilingAmount());
            });
        } finally {
            redisLock.releaseLock(lockKey, lockToken);
        }

        wsHandler.broadcastAuctionUpdate(auctionId, buildBroadcastSnapshot(auctionId));
        return out;
    }

    private Map<String, Object> executeBidTransaction(
            Long auctionId,
            PlaceBidRequest dto,
            AuthPrincipal actor,
            String ipAddress) {
        return executeBidTransaction(auctionId, dto, actor, ipAddress, false);
    }

    private Map<String, Object> executeBidTransaction(
            Long auctionId,
            PlaceBidRequest dto,
            AuthPrincipal actor,
            String ipAddress,
            boolean isInitiatedByAutoProxy) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                """
                SELECT a.auction_id, a.tender_no, a.min_bid_increment,
                       a.auction_start_time, a.auction_end_time, a.extended_end_time,
                       a.anti_sniping_window_sec, a.anti_sniping_extend_sec, a.max_extensions,
                       a.current_highest_bid, a.h1_citizen_id, a.auction_status,
                       s.base_reserve_price
                FROM ea_auctions a
                JOIN ea_shops s ON s.shop_id = a.shop_id
                WHERE a.auction_id = ?
                FOR UPDATE OF a
                """,
                auctionId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Auction not found");
        }

        Map<String, Object> a = rows.get(0);
        if (!"LIVE".equals(a.get("auction_status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Auction is not currently LIVE");
        }

        if (!isCitizenEligible(auctionId, actor.sub())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Bidder is not eligible (EMD payment and Scrutiny approval required)");
        }

        Instant now = Instant.now();
        Instant start = ((Timestamp) a.get("auction_start_time")).toInstant();
        Timestamp endTs = (Timestamp) a.get("auction_end_time");
        Timestamp extTs = (Timestamp) a.get("extended_end_time");
        Instant effectiveEnd = (extTs != null ? extTs : endTs).toInstant();

        if (now.isBefore(start)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Live bidding has not started yet");
        }
        if (now.isAfter(effectiveEnd)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Auction bidding window has ended");
        }

        Long currentH1Citizen = a.get("h1_citizen_id") != null
                ? ((Number) a.get("h1_citizen_id")).longValue()
                : null;
        if (actor.sub().equals(currentH1Citizen)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "You are already the current H1 highest bidder");
        }

        BigDecimal reserve = (BigDecimal) a.get("base_reserve_price");
        BigDecimal minInc = (BigDecimal) a.get("min_bid_increment");
        BigDecimal currentH1Bid = (BigDecimal) a.get("current_highest_bid");
        BigDecimal minValidBid = (currentH1Bid == null) ? reserve : currentH1Bid.add(minInc);

        if (dto.bidAmount().compareTo(minValidBid) < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Bid amount must be at least " + minValidBid);
        }

        // Verify DSC signature (or auto-proxy / dev simulated digest)
        String dscHash;
        if (isInitiatedByAutoProxy) {
            dscHash = "AUTO_PROXY:" + crypto.sha256Hex(auctionId + "|" + actor.sub() + "|" + dto.bidAmount().toPlainString());
        } else {
            Map<String, Object> bidSignPayload = new LinkedHashMap<>();
            bidSignPayload.put("auctionId", auctionId);
            bidSignPayload.put("tenderNo", a.get("tender_no"));
            bidSignPayload.put("citizenId", actor.sub());
            bidSignPayload.put("bidAmount", dto.bidAmount().toPlainString());

            String expectedSerial = null;
            String expectedPan = null;
            if (!"DEV_SIMULATED".equalsIgnoreCase(dto.signatureMode())) {
                Map<String, Object> bidderIdentity = jdbc.queryForMap(
                        "SELECT pan_no, dsc_serial_no FROM ea_citizens WHERE citizen_id = ? AND deleted_at IS NULL",
                        actor.sub());
                expectedSerial = (String) bidderIdentity.get("dsc_serial_no");
                expectedPan = (String) bidderIdentity.get("pan_no");
                if (expectedSerial == null || expectedSerial.isBlank()) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "Bind your Class-3 DSC token before placing a signed bid");
                }
            }

            dscHash = dsc.verifyOrSimulate(
                    crypto.canonicalJson(bidSignPayload),
                    dto.pkcs7SignatureBase64(),
                    dto.signatureMode(),
                    expectedSerial,
                    expectedPan).signatureHash();
        }

        int windowSec = ((Number) a.get("anti_sniping_window_sec")).intValue();
        int extendSec = ((Number) a.get("anti_sniping_extend_sec")).intValue();
        int maxExt = ((Number) a.get("max_extensions")).intValue();
        Integer extCountObj = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ea_bids WHERE auction_id = ? AND triggered_extension = TRUE",
                Integer.class,
                auctionId);
        int extCount = extCountObj != null ? extCountObj : 0;

        long remainingSec = Duration.between(now, effectiveEnd).getSeconds();
        boolean canSetCountdown = extendSec > 0 && (extTs == null || extCount < maxExt);
        boolean triggeredExtension = extTs != null && extendSec > 0 && extCount < maxExt;
        Instant newEffectiveEnd = canSetCountdown
                ? now.plusSeconds(extendSec)
                : effectiveEnd;

        Long bidId = insertBidRow(
                auctionId,
                actor.sub(),
                dto.bidAmount(),
                triggeredExtension,
                ipAddress,
                dscHash);

        updateAuctionH1(
                auctionId,
                dto.bidAmount(),
                actor.sub(),
                canSetCountdown ? newEffectiveEnd : (extTs != null ? extTs.toInstant() : null));

        audit.log(
                "CITIZEN",
                actor.sub(),
                isInitiatedByAutoProxy ? "AUTO_BID_PLACED" : "BID_PLACED",
                "ea_bids",
                bidId,
                currentH1Bid != null ? Map.of("currentHighestBid", currentH1Bid) : null,
                Map.of(
                        "auctionId", auctionId,
                        "bidAmount", dto.bidAmount(),
                        "triggeredExtension", triggeredExtension,
                        "maskedBidderCode", maskBidderCode(auctionId, actor.sub())),
                ipAddress);

        // Evaluate competing proxy auto-bidders stored in Redis
        BigDecimal finalH1Bid = dto.bidAmount();
        Long finalH1Citizen = actor.sub();
        boolean finalTriggeredExt = triggeredExtension;

        AutoBidMatch match = findBestCompetingAutoBid(auctionId, actor.sub(), finalH1Bid.add(minInc));
        if (match != null) {
            BigDecimal counterAmount = match.ceiling.min(finalH1Bid.add(minInc));
            // Check if the incoming bidder ALSO has a higher proxy ceiling to resolve cleanly
            String actorCeilingStr = redisLock.getAutoBidCeiling(auctionId, actor.sub());
            BigDecimal actorCeiling = actorCeilingStr != null ? new BigDecimal(actorCeilingStr) : null;

            if (actorCeiling != null && actorCeiling.compareTo(match.ceiling) > 0) {
                // Incoming bidder's proxy beats the resting proxy: counter at match.ceiling + minInc (capped at actorCeiling)
                BigDecimal step1 = match.ceiling;
                Long b1 = insertBidRow(auctionId, match.citizenId, step1, false, ipAddress,
                        "AUTO_PROXY:" + crypto.sha256Hex(auctionId + "|" + match.citizenId + "|" + step1));
                BigDecimal step2 = actorCeiling.min(step1.add(minInc));
                Long b2 = insertBidRow(auctionId, actor.sub(), step2, false, ipAddress,
                        "AUTO_PROXY:" + crypto.sha256Hex(auctionId + "|" + actor.sub() + "|" + step2));
                updateAuctionH1(auctionId, step2, actor.sub(),
                        canSetCountdown ? newEffectiveEnd : (extTs != null ? extTs.toInstant() : null));
                audit.log("SYSTEM", null, "PROXY_BID_DUEL_RESOLVED", "ea_bids", b2,
                        Map.of("challengerBidId", b1), Map.of("winningProxyBid", step2), ipAddress);
                finalH1Bid = step2;
                finalH1Citizen = actor.sub();
            } else {
                // Resting proxy outbids incoming bidder at min(ceiling, finalH1Bid + minInc)
                boolean proxyExt = extendSec > 0
                        && (extCount + (triggeredExtension ? 1 : 0)) < maxExt;
                if (proxyExt) {
                    newEffectiveEnd = Instant.now().plusSeconds(extendSec);
                    finalTriggeredExt = true;
                }
                String proxyHash = "AUTO_PROXY:" + crypto.sha256Hex(
                        auctionId + "|" + match.citizenId + "|" + counterAmount.toPlainString());
                Long proxyBidId = insertBidRow(
                        auctionId,
                        match.citizenId,
                        counterAmount,
                        proxyExt,
                        ipAddress,
                        proxyHash);
                updateAuctionH1(
                        auctionId,
                        counterAmount,
                        match.citizenId,
                        (canSetCountdown || proxyExt) ? newEffectiveEnd : (extTs != null ? extTs.toInstant() : null));
                audit.log("SYSTEM", match.citizenId, "AUTO_BID_PLACED", "ea_bids", proxyBidId,
                        Map.of("previousBid", finalH1Bid),
                        Map.of("auctionId", auctionId, "bidAmount", counterAmount, "triggeredExtension", proxyExt),
                        ipAddress);
                finalH1Bid = counterAmount;
                finalH1Citizen = match.citizenId;
            }
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("bidId", bidId);
        resp.put("accepted", true);
        resp.put("yourBidAmount", dto.bidAmount());
        resp.put("currentHighestBid", finalH1Bid);
        resp.put("youAreH1", actor.sub().equals(finalH1Citizen));
        resp.put("h1MaskedCode", maskBidderCode(auctionId, finalH1Citizen));
        resp.put("triggeredExtension", finalTriggeredExt);
        resp.put("effectiveEndTime", newEffectiveEnd.toString());
        return resp;
    }

    private record AutoBidMatch(Long citizenId, BigDecimal ceiling) {}

    private AutoBidMatch findBestCompetingAutoBid(
            Long auctionId,
            Long excludeCitizenId,
            BigDecimal minimumNeeded) {
        Map<Object, Object> entries = redisLock.getAllAutoBidCeilings(auctionId);
        if (entries == null || entries.isEmpty()) return null;

        Long bestId = null;
        BigDecimal bestCeiling = null;
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            Long cid = Long.valueOf(String.valueOf(entry.getKey()));
            if (cid.equals(excludeCitizenId)) continue;
            BigDecimal ceiling = new BigDecimal(String.valueOf(entry.getValue()));
            if (ceiling.compareTo(minimumNeeded) < 0) continue;
            if (!isCitizenEligible(auctionId, cid)) continue;
            if (bestCeiling == null || ceiling.compareTo(bestCeiling) > 0) {
                bestCeiling = ceiling;
                bestId = cid;
            }
        }
        return bestId != null ? new AutoBidMatch(bestId, bestCeiling) : null;
    }

    private Boolean isCitizenEligible(Long auctionId, Long citizenId) {
        List<Boolean> list = jdbc.queryForList(
                "SELECT is_eligible_to_bid FROM ea_bidder_applications WHERE auction_id = ? AND citizen_id = ?",
                Boolean.class,
                auctionId,
                citizenId);
        return !list.isEmpty() && Boolean.TRUE.equals(list.get(0));
    }

    private Long insertBidRow(
            Long auctionId,
            Long citizenId,
            BigDecimal bidAmount,
            boolean triggeredExtension,
            String ipAddress,
            String dscHash) {
        String normalizedIp = jdbc.queryForObject(
                "SELECT host(?::inet)",
                String.class,
                (ipAddress != null && !ipAddress.isBlank()) ? ipAddress.trim() : "127.0.0.1");

        return jdbc.queryForObject(
                """
                INSERT INTO ea_bids (
                    auction_id, citizen_id, bid_amount, bid_timestamp,
                    triggered_extension, client_ip, dsc_signature_hash, bid_status
                ) VALUES (?, ?, ?, CURRENT_TIMESTAMP, ?, ?::inet, ?, 'VALID')
                RETURNING bid_id
                """,
                Long.class,
                auctionId,
                citizenId,
                bidAmount,
                triggeredExtension,
                normalizedIp,
                dscHash);
    }

    private void updateAuctionH1(
            Long auctionId,
            BigDecimal h1Bid,
            Long h1CitizenId,
            Instant extendedEndTime) {
        jdbc.update(
                """
                UPDATE ea_auctions
                SET current_highest_bid = ?,
                    h1_citizen_id = ?,
                    extended_end_time = COALESCE(?, extended_end_time),
                    updated_at = CURRENT_TIMESTAMP
                WHERE auction_id = ?
                """,
                h1Bid,
                h1CitizenId,
                extendedEndTime != null ? Timestamp.from(extendedEndTime) : null,
                auctionId);
    }

    private Map<String, Object> buildBroadcastSnapshot(Long auctionId) {
        Map<String, Object> state = getRoomState(auctionId, null);
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("type", "AUCTION_UPDATE");
        msg.put("auctionId", auctionId);
        msg.put("auctionStatus", state.get("auctionStatus"));
        msg.put("currentHighestBid", state.get("currentHighestBid"));
        msg.put("h1MaskedCode", state.get("h1MaskedCode"));
        msg.put("minNextBid", state.get("minNextBid"));
        msg.put("effectiveEndTime", state.get("effectiveEndTime"));
        msg.put("remainingMs", state.get("remainingMs"));
        msg.put("extensionCount", state.get("extensionCount"));
        msg.put("recentBids", state.get("recentBids"));
        return msg;
    }

    private String acquireWithRetry(String key, long ttlMs, long maxWaitMs) {
        long deadline = System.currentTimeMillis() + maxWaitMs;
        while (System.currentTimeMillis() < deadline) {
            String token = redisLock.acquireLock(key, ttlMs);
            if (token != null) return token;
            try {
                Thread.sleep(25);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }
}
