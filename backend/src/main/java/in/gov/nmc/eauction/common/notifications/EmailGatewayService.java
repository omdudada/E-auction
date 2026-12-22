package in.gov.nmc.eauction.common.notifications;

import jakarta.mail.internet.MimeMessage;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Email dispatch service for Payment Receipts, EMD Refund Receipts, and Winner Allotment PDFs.
 * Logs emails with attachment metadata in dev mode and sends real SMTP MIME messages when configured.
 */
@Service
public class EmailGatewayService {
    private static final Logger log = LoggerFactory.getLogger(EmailGatewayService.class);

    private final Optional<JavaMailSender> mailSender;
    private final String provider;
    private final String fromAddress;
    private final String smtpHost;

    public EmailGatewayService(
            Optional<JavaMailSender> mailSender,
            @Value("${app.email.provider:dev}") String provider,
            @Value("${app.email.from:eauction-noreply@nmc.gov.in}") String fromAddress,
            @Value("${app.email.smtp-host:}") String smtpHost) {
        this.mailSender = mailSender;
        this.provider = provider;
        this.fromAddress = fromAddress;
        this.smtpHost = smtpHost != null ? smtpHost.trim() : "";
    }

    public void sendWithPdfAttachment(
            String toEmail,
            String subject,
            String bodyText,
            String attachmentFilename,
            byte[] pdfBytes) {
        if (toEmail == null || toEmail.isBlank()) {
            return;
        }
        if ("dev".equalsIgnoreCase(provider) || smtpHost.isBlank() || mailSender.isEmpty()) {
            log.info(
                    "[EMAIL-DEV] To={} | Subject=\"{}\" | Attachment={} ({} bytes) | Body={}",
                    toEmail,
                    subject,
                    attachmentFilename,
                    pdfBytes != null ? pdfBytes.length : 0,
                    bodyText.replace('\n', ' '));
            return;
        }

        try {
            MimeMessage message = mailSender.get().createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(bodyText, false);
            if (pdfBytes != null && attachmentFilename != null) {
                helper.addAttachment(attachmentFilename, new ByteArrayResource(pdfBytes), "application/pdf");
            }
            mailSender.get().send(message);
            log.info("[EMAIL-SMTP] Sent \"{}\" to {} with attachment {}", subject, toEmail, attachmentFilename);
        } catch (Exception ex) {
            log.warn("Failed to send email \"{}\" to {}: {}", subject, toEmail, ex.getMessage());
        }
    }
}
