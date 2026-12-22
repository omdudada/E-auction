package in.gov.nmc.eauction.modules.bidding;

import in.gov.nmc.eauction.common.security.AuthPrincipal;
import in.gov.nmc.eauction.modules.bidding.BidDtos.PlaceBidRequest;
import in.gov.nmc.eauction.modules.bidding.BidDtos.SetAutoBidRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auctions/{auctionId}")
public class BiddingController {
    private final BiddingService biddingService;

    public BiddingController(BiddingService biddingService) {
        this.biddingService = biddingService;
    }

    @GetMapping("/room")
    public Map<String, Object> getRoom(
            @PathVariable Long auctionId,
            @AuthenticationPrincipal AuthPrincipal principal) {
        return biddingService.getRoomState(auctionId, principal);
    }

    @PostMapping("/bids")
    public Map<String, Object> placeBid(
            @PathVariable Long auctionId,
            @Valid @RequestBody PlaceBidRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return biddingService.placeBid(auctionId, dto, actor, extractIp(req));
    }

    @PostMapping("/auto-bid")
    public Map<String, Object> setAutoBid(
            @PathVariable Long auctionId,
            @Valid @RequestBody SetAutoBidRequest dto,
            @AuthenticationPrincipal AuthPrincipal actor,
            HttpServletRequest req) {
        return biddingService.setAutoBidCeiling(auctionId, dto, actor, extractIp(req));
    }

    private String extractIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) return fwd.split(",")[0].trim();
        return req.getRemoteAddr() != null ? req.getRemoteAddr() : "127.0.0.1";
    }
}
