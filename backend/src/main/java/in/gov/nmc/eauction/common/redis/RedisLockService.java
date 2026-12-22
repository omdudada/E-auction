package in.gov.nmc.eauction.common.redis;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

@Service
public class RedisLockService {
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final StringRedisTemplate redis;

    public RedisLockService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public String acquireLock(String key, long ttlMs) {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redis.opsForValue().setIfAbsent(key, token, Duration.ofMillis(ttlMs));
        return Boolean.TRUE.equals(acquired) ? token : null;
    }

    public boolean releaseLock(String key, String token) {
        Long result = redis.execute(RELEASE_SCRIPT, List.of(key), token);
        return result != null && result == 1L;
    }

    public boolean ping() {
        try {
            String pong = redis.getConnectionFactory().getConnection().ping();
            return "PONG".equalsIgnoreCase(pong);
        } catch (Exception ex) {
            return false;
        }
    }

    public void setAutoBidCeiling(Long auctionId, Long citizenId, String maxAmount) {
        redis.opsForHash().put("eauction:autobid:" + auctionId, String.valueOf(citizenId), maxAmount);
    }

    public String getAutoBidCeiling(Long auctionId, Long citizenId) {
        Object val = redis.opsForHash().get("eauction:autobid:" + auctionId, String.valueOf(citizenId));
        return val != null ? String.valueOf(val) : null;
    }

    public Map<Object, Object> getAllAutoBidCeilings(Long auctionId) {
        return redis.opsForHash().entries("eauction:autobid:" + auctionId);
    }

    public void clearAutoBidCeiling(Long auctionId, Long citizenId) {
        redis.opsForHash().delete("eauction:autobid:" + auctionId, String.valueOf(citizenId));
    }
}

