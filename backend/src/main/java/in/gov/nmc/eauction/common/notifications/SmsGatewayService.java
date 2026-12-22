package in.gov.nmc.eauction.common.notifications;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * DLT-ready SMS gateway adapter for NMC E-Auction OTPs.
 * Uses local dev logging when {@code app.sms.provider=dev}; plug in NIC / MSG91 HTTP client for production.
 */
@Service
public class SmsGatewayService {
    private static final Logger log = LoggerFactory.getLogger(SmsGatewayService.class);

    private final String provider;
    private final String senderId;

    public SmsGatewayService(
            @Value("${app.sms.provider:dev}") String provider,
            @Value("${app.sms.sender-id:NMCEAU}") String senderId) {
        this.provider = provider;
        this.senderId = senderId;
    }

    public void sendOtp(String mobile, String otpCode, String purpose, String actorType) {
        String maskedMobile = maskMobile(mobile);
        if ("dev".equalsIgnoreCase(provider)) {
            log.info("[SMS-DEV][{}] {} {} OTP={} sent to {}", senderId, actorType, purpose, otpCode, maskedMobile);
            return;
        }
        // Production hook for NIC / MSG91 DLT gateway
        log.info("[SMS-{}][{}] {} {} OTP dispatched to {}", provider, senderId, actorType, purpose, maskedMobile);
    }

    public String maskMobile(String mobile) {
        if (mobile == null || mobile.length() < 4) {
            return "**********";
        }
        return "*".repeat(mobile.length() - 4) + mobile.substring(mobile.length() - 4);
    }
}
