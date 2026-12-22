package in.gov.nmc.eauction.common.audit;

import in.gov.nmc.eauction.common.crypto.CryptoService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {
    public static final String GENESIS_HASH = "0".repeat(64);
    private static final long AUDIT_CHAIN_LOCK_ID = 9042026L;
    private static final DateTimeFormatter ISO_MILLIS_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSX").withZone(ZoneOffset.UTC);

    private final JdbcTemplate jdbc;
    private final CryptoService crypto;

    public AuditService(JdbcTemplate jdbc, CryptoService crypto) {
        this.jdbc = jdbc;
        this.crypto = crypto;
    }

    public static String formatTimestampUtc(Instant instant) {
        return ISO_MILLIS_UTC.format(instant.truncatedTo(ChronoUnit.MILLIS));
    }

    @Transactional
    public void log(
            String actorType,
            Long actorId,
            String actionName,
            String entityName,
            Long entityId,
            Map<String, Object> oldValues,
            Map<String, Object> newValues,
            String ipAddress) {
        // Serialize hash-chain appends so concurrent transactions never fork prev_row_hash
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(?)", Object.class, AUDIT_CHAIN_LOCK_ID);

        List<String> prevList = jdbc.query(
                "SELECT curr_row_hash FROM ea_audit_logs ORDER BY log_id DESC LIMIT 1",
                (rs, rowNum) -> rs.getString("curr_row_hash"));
        String prevRowHash = prevList.isEmpty() ? GENESIS_HASH : prevList.get(0);

        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        String nowIso = formatTimestampUtc(now);
        String oldJson = crypto.canonicalJson(oldValues);
        String newJson = crypto.canonicalJson(newValues);
        String normalizedIp = (ipAddress != null && !ipAddress.isBlank())
                ? jdbc.queryForObject("SELECT host(?::inet)", String.class, ipAddress.trim())
                : null;

        String payload = String.join("|",
                prevRowHash,
                actorType,
                actorId != null ? String.valueOf(actorId) : "",
                actionName,
                entityName,
                entityId != null ? String.valueOf(entityId) : "",
                oldJson,
                newJson,
                normalizedIp != null ? normalizedIp : "",
                nowIso);

        String currRowHash = crypto.sha256Hex(payload);

        jdbc.update(
                """
                INSERT INTO ea_audit_logs (
                    actor_type, actor_id, action_name, entity_name, entity_id,
                    old_values, new_values, ip_address, prev_row_hash, curr_row_hash, created_at
                ) VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?::inet, ?, ?, ?)
                """,
                actorType,
                actorId,
                actionName,
                entityName,
                entityId,
                oldValues != null ? oldJson : null,
                newValues != null ? newJson : null,
                normalizedIp,
                prevRowHash,
                currRowHash,
                Timestamp.from(now));
    }
}

