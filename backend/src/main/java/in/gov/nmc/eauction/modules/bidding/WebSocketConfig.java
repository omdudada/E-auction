package in.gov.nmc.eauction.modules.bidding;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {
    private final AuctionWebSocketHandler auctionHandler;
    private final String corsOrigin;

    public WebSocketConfig(
            AuctionWebSocketHandler auctionHandler,
            @Value("${app.cors-origin:http://localhost:5173}") String corsOrigin) {
        this.auctionHandler = auctionHandler;
        this.corsOrigin = corsOrigin;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(auctionHandler, "/ws/auctions/{auctionId}")
                .setAllowedOrigins(corsOrigin);
    }
}
