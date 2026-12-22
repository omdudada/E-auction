package in.gov.nmc.eauction.modules.payments;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class PaymentDtos {
    private PaymentDtos() {}

    public record InitiatePaymentRequest(
            @NotNull Long applicationId,
            @NotBlank @Pattern(regexp = "^(TENDER_FEE|EMD|H1_BALANCE_PAYMENT)$") String paymentPurpose,
            @NotBlank @Pattern(regexp = "^(SBI_EPAY|RAZORPAY|PAYU|NEFT_CHALLAN)$") String gatewayName
    ) {}

    public record ConfirmPaymentRequest(
            @NotBlank @Pattern(regexp = "^(SUCCESS|FAILED)$") String paymentStatus,
            @Size(max = 100) String bankUtrNo,
            @Size(max = 100) String gatewayOrderId,
            @Size(max = 100) String gatewayPaymentId,
            @Size(max = 256) String gatewaySignature
    ) {}
}
