package in.gov.nmc.eauction.modules.applications;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class ApplicationDtos {
    private ApplicationDtos() {}

    public record CreateApplicationRequest(@NotNull Long auctionId) {}

    public record VerifyDocumentRequest(
            @NotBlank @Pattern(regexp = "^(VERIFIED|REJECTED)$") String verificationStatus
    ) {}

    public record ScrutinyDecisionRequest(
            @NotBlank @Pattern(regexp = "^(APPROVED|REJECTED|SHORTFALL_RAISED)$") String scrutinyStatus,
            @Size(max = 500) String scrutinyRemarks,
            @Min(24) @Max(48) Integer shortfallHours
    ) {}
}
