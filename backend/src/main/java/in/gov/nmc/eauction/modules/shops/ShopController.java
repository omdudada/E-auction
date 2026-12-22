package in.gov.nmc.eauction.modules.shops;

import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.common.security.RequirePermission;
import in.gov.nmc.eauction.modules.shops.ShopDtos.CreateShopRequest;
import in.gov.nmc.eauction.modules.shops.ShopDtos.UpdateShopRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/shops")
public class ShopController {
    private final ShopService shopService;

    public ShopController(ShopService shopService) {
        this.shopService = shopService;
    }

    @GetMapping
    public Map<String, Object> list(
            @RequestParam(required = false) Long divisionId,
            @RequestParam(required = false) String status) {
        return Map.of("shops", shopService.listShops(divisionId, status));
    }

    @PostMapping
    @RequirePermission(resource = "shops", action = "create")
    public Map<String, Object> create(
            @Valid @RequestBody CreateShopRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return shopService.createShop(dto, actor, extractIp(req));
    }

    @PutMapping("/{shopId}")
    @RequirePermission(resource = "shops", action = "update")
    public Map<String, Object> update(
            @PathVariable Long shopId,
            @Valid @RequestBody UpdateShopRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return shopService.updateShop(shopId, dto, actor, extractIp(req));
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }
}

