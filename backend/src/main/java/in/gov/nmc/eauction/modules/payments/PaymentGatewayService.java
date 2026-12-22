package in.gov.nmc.eauction.modules.payments;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Pluggable Sandbox / Razorpay Test Mode gateway adapter.
 * Uses real Razorpay Test Orders API when RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET are provided;
 * otherwise runs in zero-config Local Sandbox mode with HMAC-SHA256 order & signature verification.
 */
@Service
public class PaymentGatewayService {
    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayService.class);
    private static final String LOCAL_SANDBOX_SECRET = "nmc_eauction_local_sandbox_hmac_key_2026";

    private final ObjectMapper objectMapper;
    private final String razorpayKeyId;
    private final String razorpayKeySecret;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public PaymentGatewayService(
            ObjectMapper objectMapper,
            @Value("${app.payment.razorpay-key-id:}") String razorpayKeyId,
            @Value("${app.payment.razorpay-key-secret:}") String razorpayKeySecret) {
        this.objectMapper = objectMapper;
        this.razorpayKeyId = razorpayKeyId != null ? razorpayKeyId.trim() : "";
        this.razorpayKeySecret = razorpayKeySecret != null ? razorpayKeySecret.trim() : "";
    }

    public boolean isRazorpayConfigured() {
        return !razorpayKeyId.isBlank() && !razorpayKeySecret.isBlank();
    }

    public Map<String, Object> createSandboxOrder(
            Long paymentId,
            String gatewayTxnId,
            String gatewayName,
            BigDecimal amount,
            String purpose) {
        long amountPaise = amount.multiply(BigDecimal.valueOf(100)).longValue();

        if ("RAZORPAY".equalsIgnoreCase(gatewayName) && isRazorpayConfigured()) {
            try {
                Map<String, Object> payload = Map.of(
                        "amount", amountPaise,
                        "currency", "INR",
                        "receipt", gatewayTxnId,
                        "notes", Map.of("paymentId", String.valueOf(paymentId), "purpose", purpose));
                String auth = Base64.getEncoder().encodeToString(
                        (razorpayKeyId + ":" + razorpayKeySecret).getBytes(StandardCharsets.UTF_8));
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create("https://api.razorpay.com/v1/orders"))
                        .timeout(Duration.ofSeconds(12))
                        .header("Authorization", "Basic " + auth)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                        .build();
                HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                    JsonNode json = objectMapper.readTree(resp.body());
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("checkoutMode", "RAZORPAY_TEST");
                    out.put("orderId", json.path("id").asText());
                    out.put("keyId", razorpayKeyId);
                    out.put("amountPaise", amountPaise);
                    out.put("currency", "INR");
                    return out;
                }
                log.warn("Razorpay test order API returned HTTP {}: {}", resp.statusCode(), resp.body());
            } catch (Exception ex) {
                log.warn("Razorpay test order API call failed, falling back to local sandbox: {}", ex.getMessage());
            }
        }

        String sandboxOrderId = "order_sbx_" + paymentId + "_" + gatewayTxnId.substring(Math.max(0, gatewayTxnId.length() - 6));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("checkoutMode", "LOCAL_SANDBOX");
        out.put("orderId", sandboxOrderId);
        out.put("amountPaise", amountPaise);
        out.put("currency", "INR");
        out.put("sandboxVerifyToken", signHmac(sandboxOrderId + "|" + gatewayTxnId, LOCAL_SANDBOX_SECRET));
        return out;
    }

    public void verifyCallbackSignatureIfPresent(
            String gatewayName,
            String orderId,
            String gatewayPaymentId,
            String signature) {
        if (signature == null || signature.isBlank()) {
            return;
        }
        if (orderId == null || orderId.isBlank() || gatewayPaymentId == null || gatewayPaymentId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gateway orderId and paymentId are required with signature");
        }
        String secret = ("RAZORPAY".equalsIgnoreCase(gatewayName) && isRazorpayConfigured())
                ? razorpayKeySecret
                : LOCAL_SANDBOX_SECRET;
        String expected = signHmac(orderId + "|" + gatewayPaymentId, secret);
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                signature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment gateway signature");
        }
    }

    private String signHmac(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC calculation failed", ex);
        }
    }
}
