package in.gov.nmc.eauction.modules.health;

import in.gov.nmc.eauction.common.redis.RedisLockService;
import in.gov.nmc.eauction.common.storage.MinioStorageService;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/health")
public class HealthController {
    private static final DateTimeFormatter IST_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy, hh:mm:ss a").withZone(ZoneId.of("Asia/Kolkata"));

    private final JdbcTemplate jdbc;
    private final RedisLockService redis;
    private final MinioStorageService storage;

    public HealthController(
            JdbcTemplate jdbc,
            RedisLockService redis,
            MinioStorageService storage) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.storage = storage;
    }

    @GetMapping
    public Map<String, Object> check() {
        Map<String, Object> pgStatus = new LinkedHashMap<>();
        boolean pgOk;
        try {
            Timestamp ts = jdbc.queryForObject("SELECT CURRENT_TIMESTAMP", Timestamp.class);
            pgOk = true;
            pgStatus.put("ok", true);
            pgStatus.put("serverTime", ts != null ? ts.toInstant().toString() : Instant.now().toString());
        } catch (Exception ex) {
            pgOk = false;
            pgStatus.put("ok", false);
            pgStatus.put("error", ex.getMessage());
        }

        boolean redisOk = redis.ping();
        Map<String, Object> redisStatus = Map.of("ok", redisOk);

        Map<String, Object> minioStatus = new LinkedHashMap<>();
        boolean minioOk;
        try {
            List<String> buckets = storage.verifyBuckets();
            minioOk = true;
            minioStatus.put("ok", true);
            minioStatus.put("buckets", buckets);
        } catch (Exception ex) {
            minioOk = false;
            minioStatus.put("ok", false);
            minioStatus.put("buckets", List.of());
            minioStatus.put("error", ex.getMessage());
        }

        Instant now = Instant.now();
        Map<String, Object> deps = new LinkedHashMap<>();
        deps.put("postgres", pgStatus);
        deps.put("redis", redisStatus);
        deps.put("minio", minioStatus);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", (pgOk && redisOk && minioOk) ? "ok" : "degraded");
        out.put("service", "nmc-eauction-api-springboot");
        out.put("serverTimeUtc", now.toString());
        out.put("serverTimeIst", IST_FORMAT.format(now));
        out.put("dependencies", deps);
        return out;
    }
}

