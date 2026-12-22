package in.gov.nmc.eauction.modules.shops;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public final class ShopDtos {
    private ShopDtos() {}

    public record CreateShopRequest(
            @NotBlank @Size(max = 50) String shopNo,
            @NotBlank @Size(max = 150) String complexName,
            @NotNull Long divisionId,
            @Size(max = 20) String floorNo,
            @NotNull @DecimalMin(value = "0.01") BigDecimal carpetAreaSqft,
            @Pattern(regexp = "^(OPEN|SC|ST|OBC|PWD|WOMEN)$") String reservedCategory,
            @NotNull @DecimalMin(value = "0.00") BigDecimal baseReservePrice,
            @DecimalMin(value = "0.00") BigDecimal monthlyRent,
            BigDecimal latitude,
            BigDecimal longitude
    ) {}

    public record UpdateShopRequest(
            @Size(max = 50) String shopNo,
            @Size(max = 150) String complexName,
            @Size(max = 20) String floorNo,
            @DecimalMin(value = "0.01") BigDecimal carpetAreaSqft,
            @Pattern(regexp = "^(OPEN|SC|ST|OBC|PWD|WOMEN)$") String reservedCategory,
            @DecimalMin(value = "0.00") BigDecimal baseReservePrice,
            @DecimalMin(value = "0.00") BigDecimal monthlyRent,
            BigDecimal latitude,
            BigDecimal longitude,
            @Pattern(regexp = "^(AVAILABLE|HOLD)$") String shopStatus
    ) {}
}

