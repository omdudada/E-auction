package in.gov.nmc.eauction.modules.audit;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import in.gov.nmc.eauction.common.audit.AuditService;
import in.gov.nmc.eauction.common.crypto.CryptoService;
import in.gov.nmc.eauction.common.security.RequirePermission;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/audit")
public class AuditController {
    private final JdbcTemplate jdbc;
    private final CryptoService crypto;
    private final ObjectMapper objectMapper;

    public AuditController(JdbcTemplate jdbc, CryptoService crypto, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.crypto = crypto;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/logs")
    @RequirePermission(resource = "audit_logs", action = "read")
    public Map<String, Object> listLogs(@RequestParam(defaultValue = "25") int limit) {
        int clamped = Math.min(Math.max(limit, 1), 100);
        List<Map<String, Object>> logs = jdbc.query(
                """
                SELECT log_id, actor_type, actor_id, action_name, entity_name, entity_id,
                       host(ip_address) AS ip_address, prev_row_hash, curr_row_hash, created_at
                FROM ea_audit_logs
                ORDER BY log_id DESC
                LIMIT ?
                """,
                (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("log_id", String.valueOf(rs.getLong("log_id")));
                    row.put("actor_type", rs.getString("actor_type"));
                    Object actorId = rs.getObject("actor_id");
                    row.put("actor_id", actorId != null ? String.valueOf(actorId) : null);
                    row.put("action_name", rs.getString("action_name"));
                    row.put("entity_name", rs.getString("entity_name"));
                    Object entityId = rs.getObject("entity_id");
                    row.put("entity_id", entityId != null ? String.valueOf(entityId) : null);
                    row.put("ip_address", rs.getString("ip_address"));
                    row.put("prev_row_hash", rs.getString("prev_row_hash"));
                    row.put("curr_row_hash", rs.getString("curr_row_hash"));
                    Timestamp ts = rs.getTimestamp("created_at");
                    row.put("created_at", ts != null ? AuditService.formatTimestampUtc(ts.toInstant()) : null);
                    return row;
                },
                clamped);
        return Map.of("logs", logs);
    }

    @GetMapping("/verify")
    @RequirePermission(resource = "audit_logs", action = "read")
    public Map<String, Object> verifyChain() {
        List<Map<String, Object>> rows = jdbc.query(
                """
                SELECT log_id, actor_type, actor_id, action_name, entity_name, entity_id,
                       old_values::text AS old_text, new_values::text AS new_text,
                       host(ip_address) AS ip_address, prev_row_hash, curr_row_hash, created_at
                FROM ea_audit_logs
                ORDER BY log_id ASC
                """,
                (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("log_id", rs.getLong("log_id"));
                    row.put("actor_type", rs.getString("actor_type"));
                    row.put("actor_id", rs.getObject("actor_id"));
                    row.put("action_name", rs.getString("action_name"));
                    row.put("entity_name", rs.getString("entity_name"));
                    row.put("entity_id", rs.getObject("entity_id"));
                    row.put("old_text", rs.getString("old_text"));
                    row.put("new_text", rs.getString("new_text"));
                    row.put("ip_address", rs.getString("ip_address"));
                    row.put("prev_row_hash", rs.getString("prev_row_hash"));
                    row.put("curr_row_hash", rs.getString("curr_row_hash"));
                    row.put("created_at", rs.getTimestamp("created_at"));
                    return row;
                });

        String expectedPrev = AuditService.GENESIS_HASH;
        for (Map<String, Object> row : rows) {
            Long logId = (Long) row.get("log_id");
            String prevRowHash = (String) row.get("prev_row_hash");
            String currRowHash = (String) row.get("curr_row_hash");

            if (!expectedPrev.equals(prevRowHash)) {
                return Map.of(
                        "valid", false,
                        "brokenAtLogId", logId,
                        "reason", "prev_row_hash mismatch",
                        "totalLogs", rows.size());
            }

            Object oldObj = parseJson((String) row.get("old_text"));
            Object newObj = parseJson((String) row.get("new_text"));
            Object actorId = row.get("actor_id");
            Object entityId = row.get("entity_id");
            String ip = (String) row.get("ip_address");
            Timestamp ts = (Timestamp) row.get("created_at");

            String payload = String.join("|",
                    prevRowHash,
                    (String) row.get("actor_type"),
                    actorId != null ? String.valueOf(actorId) : "",
                    (String) row.get("action_name"),
                    (String) row.get("entity_name"),
                    entityId != null ? String.valueOf(entityId) : "",
                    crypto.canonicalJson(oldObj),
                    crypto.canonicalJson(newObj),
                    ip != null ? ip : "",
                    AuditService.formatTimestampUtc(ts.toInstant()));

            String recomputed = crypto.sha256Hex(payload);
            if (!recomputed.equals(currRowHash)) {
                return Map.of(
                        "valid", false,
                        "brokenAtLogId", logId,
                        "reason", "curr_row_hash mismatch",
                        "totalLogs", rows.size());
            }
            expectedPrev = currRowHash;
        }

        return Map.of(
                "valid", true,
                "totalLogs", rows.size(),
                "latestHash", expectedPrev);
    }

    private Object parseJson(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return objectMapper.readValue(text, new TypeReference<Map<String, Object>>() {});
        } catch (Exception ex) {
            return null;
        }
    }
}

