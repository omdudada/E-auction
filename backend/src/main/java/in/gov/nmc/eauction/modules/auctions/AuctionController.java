package in.gov.nmc.eauction.modules.auctions;

import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.common.security.RequirePermission;
import in.gov.nmc.eauction.modules.auctions.AuctionDtos.CancelAuctionRequest;
import in.gov.nmc.eauction.modules.auctions.AuctionDtos.CreateAuctionRequest;
import in.gov.nmc.eauction.modules.auctions.AuctionDtos.PublishAuctionDscRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auctions")
public class AuctionController {
    private final AuctionService auctionService;

    public AuctionController(AuctionService auctionService) {
        this.auctionService = auctionService;
    }

    @GetMapping
    public Map<String, Object> list(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) Long divisionId,
            @RequestParam(required = false) String status) {
        return Map.of("auctions", auctionService.listAuctions(principal, divisionId, status));
    }

    @PostMapping
    @RequirePermission(resource = "auctions", action = "create")
    public Map<String, Object> createDraft(
            @Valid @RequestBody CreateAuctionRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return auctionService.createDraftAuction(dto, actor, extractIp(req));
    }

    @PostMapping("/{auctionId}/approve-publish")
    @RequirePermission(resource = "auctions", action = "approve")
    public Map<String, Object> approvePublish(
            @PathVariable Long auctionId,
            @RequestBody(required = false) PublishAuctionDscRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return auctionService.approveAndPublishWithDsc(auctionId, dto, actor, extractIp(req));
    }

    @PostMapping("/{auctionId}/cancel")
    @RequirePermission(resource = "auctions", action = "cancel")
    public Map<String, Object> cancel(
            @PathVariable Long auctionId,
            @Valid @RequestBody CancelAuctionRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return auctionService.cancelAuction(auctionId, dto, actor, extractIp(req));
    }

    @PostMapping("/{auctionId}/start-live")
    @RequirePermission(resource = "auctions", action = "update")
    public Map<String, Object> startLive(
            @PathVariable Long auctionId,
            @RequestParam(required = false) Integer durationMinutes,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return auctionService.startLiveAuction(auctionId, durationMinutes, actor, extractIp(req));
    }

    @PostMapping("/{auctionId}/close")
    @RequirePermission(resource = "auctions", action = "update")
    public Map<String, Object> close(
            @PathVariable Long auctionId,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return auctionService.closeAuction(auctionId, actor, extractIp(req));
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }
}

