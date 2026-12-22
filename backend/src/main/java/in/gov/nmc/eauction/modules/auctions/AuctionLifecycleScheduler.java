package in.gov.nmc.eauction.modules.auctions;

import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.modules.allotments.AllotmentService;
import in.gov.nmc.eauction.modules.bidding.AuctionWebSocketHandler;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(name = "app.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class AuctionLifecycleScheduler {
    private static final Logger log = LoggerFactory.getLogger(AuctionLifecycleScheduler.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate txTemplate;
    private final AuditService audit;
    private final AuctionWebSocketHandler wsHandler;
    private final AllotmentService allotmentService;

    public AuctionLifecycleScheduler(
            JdbcTemplate jdbc,
            TransactionTemplate txTemplate,
            AuditService audit,
            AuctionWebSocketHandler wsHandler,
            AllotmentService allotmentService) {
        this.jdbc = jdbc;
        this.txTemplate = txTemplate;
        this.audit = audit;
        this.wsHandler = wsHandler;
        this.allotmentService = allotmentService;
    }

    /**
     * Periodically checks scheduled auction windows:
     * 1) PUBLISHED/SCRUTINY -> LIVE when auction_start_time is reached.
     * 2) LIVE -> CLOSED when COALESCE(extended_end_time, auction_end_time) is passed.
     * 3) Initiates automated T+2 EMD refunds for settled/closed auctions older than 48h.
     */
    @Scheduled(fixedDelayString = "${app.scheduler.fixed-delay-ms:2000}")
    public void processAuctionLifecycle() {
        List<Long> startedIds = txTemplate.execute(status -> autoStartDueAuctions());
        if (startedIds != null) {
            for (Long id : startedIds) {
                wsHandler.broadcastAuctionUpdate(id, Map.of(
                        "type", "AUCTION_STATUS_CHANGED",
                        "auctionId", id,
                        "auctionStatus", "LIVE"));
            }
        }

        List<Long> closedIds = txTemplate.execute(status -> autoCloseExpiredAuctions());
        if (closedIds != null) {
            for (Long id : closedIds) {
                try {
                    allotmentService.autoSettleClosedAuctionSystem(id);
                } catch (Exception ex) {
                    log.warn("Auto-settlement failed for closed auction {}: {}", id, ex.getMessage());
                }
                wsHandler.broadcastAuctionUpdate(id, Map.of(
                        "type", "AUCTION_STATUS_CHANGED",
                        "auctionId", id,
                        "auctionStatus", "CLOSED"));
            }
        }

        processDueT2Refunds();
    }

    public List<Long> autoStartDueAuctions() {
        List<Map<String, Object>> due = jdbc.queryForList(
                """
                SELECT auction_id, auction_status
                FROM ea_auctions
                WHERE auction_status IN ('PUBLISHED', 'SCRUTINY')
                  AND auction_start_time <= CURRENT_TIMESTAMP
                  AND COALESCE(extended_end_time, auction_end_time) > CURRENT_TIMESTAMP
                FOR UPDATE SKIP LOCKED
                """);

        for (Map<String, Object> row : due) {
            Long id = ((Number) row.get("auction_id")).longValue();
            String oldStatus = (String) row.get("auction_status");
            jdbc.update(
                    "UPDATE ea_auctions SET auction_status = 'LIVE', updated_at = CURRENT_TIMESTAMP WHERE auction_id = ?",
                    id);
            audit.log(
                    "SYSTEM",
                    null,
                    "AUCTION_AUTO_STARTED_LIVE",
                    "ea_auctions",
                    id,
                    Map.of("auctionStatus", oldStatus),
                    Map.of("auctionStatus", "LIVE"),
                    "127.0.0.1");
            log.info("Scheduler transitioned auction {} ({} -> LIVE)", id, oldStatus);
        }
        return due.stream().map(r -> ((Number) r.get("auction_id")).longValue()).toList();
    }

    public List<Long> autoCloseExpiredAuctions() {
        List<Map<String, Object>> expired = jdbc.queryForList(
                """
                SELECT auction_id, current_highest_bid, h1_citizen_id
                FROM ea_auctions
                WHERE auction_status = 'LIVE'
                  AND COALESCE(extended_end_time, auction_end_time) <= CURRENT_TIMESTAMP
                FOR UPDATE SKIP LOCKED
                """);

        for (Map<String, Object> row : expired) {
            Long id = ((Number) row.get("auction_id")).longValue();
            jdbc.update(
                    "UPDATE ea_auctions SET auction_status = 'CLOSED', updated_at = CURRENT_TIMESTAMP WHERE auction_id = ?",
                    id);

            Map<String, Object> newVals = new LinkedHashMap<>();
            newVals.put("auctionStatus", "CLOSED");
            BigDecimal h1Bid = (BigDecimal) row.get("current_highest_bid");
            if (h1Bid != null) newVals.put("winningBidAmount", h1Bid);
            if (row.get("h1_citizen_id") != null) {
                newVals.put("h1CitizenId", ((Number) row.get("h1_citizen_id")).longValue());
            }

            audit.log(
                    "SYSTEM",
                    null,
                    "AUCTION_AUTO_CLOSED",
                    "ea_auctions",
                    id,
                    Map.of("auctionStatus", "LIVE"),
                    newVals,
                    "127.0.0.1");
            log.info("Scheduler auto-closed expired live auction {}", id);
        }
        return expired.stream().map(r -> ((Number) r.get("auction_id")).longValue()).toList();
    }

    private void processDueT2Refunds() {
        List<Long> dueRefundAuctions = jdbc.queryForList(
                """
                SELECT DISTINCT a.auction_id
                FROM ea_auctions a
                JOIN ea_payments p ON p.auction_id = a.auction_id
                WHERE a.auction_status IN ('CLOSED', 'AWARDED', 'CANCELLED')
                  AND COALESCE(a.extended_end_time, a.auction_end_time) <= CURRENT_TIMESTAMP - INTERVAL '48 hours'
                  AND p.payment_purpose = 'EMD'
                  AND p.payment_status = 'SUCCESS'
                  AND p.citizen_id <> COALESCE(a.h1_citizen_id, -1)
                  AND NOT EXISTS (
                      SELECT 1 FROM ea_payments r
                      WHERE r.auction_id = p.auction_id
                        AND r.citizen_id = p.citizen_id
                        AND r.payment_purpose = 'EMD_REFUND'
                        AND r.payment_status = 'REFUNDED'
                  )
                """,
                Long.class);

        for (Long auctionId : dueRefundAuctions) {
            try {
                allotmentService.refundNonWinnerEmdsSystem(auctionId);
            } catch (Exception ex) {
                log.warn("Automated T+2 EMD refund skipped for auction {}: {}", auctionId, ex.getMessage());
            }
        }
    }
}
