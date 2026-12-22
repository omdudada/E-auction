package in.gov.nmc.eauction.modules.auctions;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public final class AuctionDtos {
    private AuctionDtos() {}

    public record CreateAuctionRequest(
            @NotBlank @Size(max = 60) String tenderNo,
            @NotNull Long shopId,
            @NotBlank @Size(max = 200) String auctionTitle,
            @NotNull @DecimalMin("0.00") BigDecimal tenderFee,
            @NotNull @DecimalMin("0.00") BigDecimal emdAmount,
            @NotNull @DecimalMin("1.00") BigDecimal minBidIncrement,
            @NotNull OffsetDateTime docSubmissionStart,
            @NotNull OffsetDateTime docSubmissionEnd,
            @NotNull OffsetDateTime auctionStartTime,
            @NotNull OffsetDateTime auctionEndTime,
            @Min(0) Integer antiSnipingWindowSec,
            @Min(0) Integer antiSnipingExtendSec,
            @Min(0) Integer maxExtensions
    ) {}

    public record PublishAuctionDscRequest(
            String pkcs7SignatureBase64,
            String signatureMode
    ) {}

    public record CancelAuctionRequest(
            @NotBlank @Size(max = 500) String reason
    ) {}
}

