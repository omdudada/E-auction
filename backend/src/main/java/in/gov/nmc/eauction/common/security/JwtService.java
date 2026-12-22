package in.gov.nmc.eauction.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {
    private final SecretKey signingKey;
    private final long expirationMs;

    public JwtService(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms:28800000}") long expirationMs) {
        this.expirationMs = expirationMs;
        byte[] raw = secret.getBytes(StandardCharsets.UTF_8);
        if (raw.length < 32) {
            try {
                raw = MessageDigest.getInstance("SHA-256").digest(raw);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }
        this.signingKey = Keys.hmacShaKeyFor(raw);
    }

    public String generateToken(AuthPrincipal principal) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("actorType", principal.actorType());
        claims.put("name", principal.name());
        if (principal.roleId() != null) claims.put("roleId", principal.roleId());
        if (principal.roleName() != null) claims.put("roleName", principal.roleName());
        if (principal.divisionId() != null) claims.put("divisionId", principal.divisionId());
        if (principal.permissions() != null) claims.put("permissions", principal.permissions());

        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(principal.sub()))
                .claims(claims)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expirationMs))
                .signWith(signingKey)
                .compact();
    }

    @SuppressWarnings("unchecked")
    public AuthPrincipal parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        Long sub = Long.valueOf(claims.getSubject());
        String actorType = claims.get("actorType", String.class);
        String name = claims.get("name", String.class);
        Number roleIdNum = claims.get("roleId", Number.class);
        Long roleId = roleIdNum != null ? roleIdNum.longValue() : null;
        String roleName = claims.get("roleName", String.class);
        Number divIdNum = claims.get("divisionId", Number.class);
        Long divisionId = divIdNum != null ? divIdNum.longValue() : null;
        Map<String, List<String>> permissions = claims.get("permissions", Map.class);

        return new AuthPrincipal(sub, actorType, name, roleId, roleName, divisionId, permissions);
    }
}

