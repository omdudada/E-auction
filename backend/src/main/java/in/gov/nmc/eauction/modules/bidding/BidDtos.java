package in.gov.nmc.eauction.modules.bidding;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public final class BidDtos {
    private BidDtos() {}

    public record PlaceBidRequest(
            @NotNull @DecimalMin("1.00") BigDecimal bidAmount,
            String pkcs7SignatureBase64,
            String signatureMode
    ) {}

    public record SetAutoBidRequest(
            @NotNull @DecimalMin("1.00") BigDecimal maxCeilingAmount
    ) {}
}
