package in.gov.nmc.eauction.common.crypto;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class CryptoService {
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;

    private final Argon2PasswordEncoder passwordEncoder =
            Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final SecretKeySpec aesKey;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ObjectMapper objectMapper;

    public CryptoService(
            @Value("${app.crypto.kyc-key-hex:}") String hexKey,
            ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        byte[] keyBytes;
        if (hexKey != null && hexKey.matches("^[0-9a-fA-F]{64}$")) {
            keyBytes = HexFormat.of().parseHex(hexKey);
        } else {
            keyBytes = sha256Bytes("nmc-eauction-local-dev-kyc-key".getBytes(StandardCharsets.UTF_8));
        }
        this.aesKey = new SecretKeySpec(keyBytes, "AES");
    }

    public String hashPassword(String plainText) {
        return passwordEncoder.encode(plainText);
    }

    public boolean verifyPassword(String hash, String plainText) {
        return passwordEncoder.matches(plainText, hash);
    }

    /**
     * AES-256-GCM field encryption returning base64(iv + ciphertext_with_tag)
     * compatible with standard 12-byte IV + 16-byte GCM auth tag.
     */
    public String encryptField(String plainText) {
        return Base64.getEncoder().encodeToString(encryptBytes(plainText.getBytes(StandardCharsets.UTF_8)));
    }

    public String decryptField(String encoded) {
        byte[] plain = decryptBytes(Base64.getDecoder().decode(encoded));
        return new String(plain, StandardCharsets.UTF_8);
    }

    public byte[] encryptBytes(byte[] plainBytes) {
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] cipherPlusTag = cipher.doFinal(plainBytes);
            int cipherLen = cipherPlusTag.length - 16;
            ByteBuffer out = ByteBuffer.allocate(GCM_IV_LENGTH + cipherPlusTag.length);
            out.put(iv);
            out.put(cipherPlusTag, cipherLen, 16);
            out.put(cipherPlusTag, 0, cipherLen);
            return out.array();
        } catch (Exception ex) {
            throw new IllegalStateException("AES-256-GCM encryption failed", ex);
        }
    }

    public byte[] decryptBytes(byte[] raw) {
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            System.arraycopy(raw, 0, iv, 0, GCM_IV_LENGTH);
            byte[] tag = new byte[16];
            System.arraycopy(raw, GCM_IV_LENGTH, tag, 0, 16);
            int cipherLen = raw.length - GCM_IV_LENGTH - 16;
            byte[] cipherPlusTag = new byte[cipherLen + 16];
            System.arraycopy(raw, GCM_IV_LENGTH + 16, cipherPlusTag, 0, cipherLen);
            System.arraycopy(tag, 0, cipherPlusTag, cipherLen, 16);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, aesKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return cipher.doFinal(cipherPlusTag);
        } catch (Exception ex) {
            throw new IllegalStateException("AES-256-GCM decryption failed", ex);
        }
    }

    public String sha256Hex(String input) {
        return HexFormat.of().formatHex(sha256Bytes(input.getBytes(StandardCharsets.UTF_8)));
    }

    public String sha256Hex(byte[] input) {
        return HexFormat.of().formatHex(sha256Bytes(input));
    }

    public String canonicalJson(Object value) {
        try {
            Object normalized = normalizeForCanonical(value);
            return objectMapper.writeValueAsString(normalized);
        } catch (Exception ex) {
            throw new IllegalStateException("Canonical JSON serialization failed", ex);
        }
    }

    @SuppressWarnings("unchecked")
    private Object normalizeForCanonical(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            TreeMap<String, Object> sorted = new TreeMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                sorted.put(String.valueOf(entry.getKey()), normalizeForCanonical(entry.getValue()));
            }
            return sorted;
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(normalizeForCanonical(item));
            }
            return out;
        }
        if (value instanceof BigDecimal || value instanceof Double || value instanceof Float) {
            BigDecimal bd = new BigDecimal(value.toString()).stripTrailingZeros();
            return bd.scale() <= 0 ? bd.toBigInteger() : bd;
        }
        return value;
    }

    private byte[] sha256Bytes(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}

