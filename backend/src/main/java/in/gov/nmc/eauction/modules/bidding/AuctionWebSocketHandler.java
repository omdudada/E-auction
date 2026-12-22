package in.gov.nmc.eauction.modules.bidding;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class AuctionWebSocketHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(AuctionWebSocketHandler.class);

    private final Map<Long, Set<WebSocketSession>> rooms = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    public AuctionWebSocketHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Long auctionId = extractAuctionId(session.getUri());
        if (auctionId == null) {
            try {
                session.close(CloseStatus.BAD_DATA);
            } catch (Exception ignored) {}
            return;
        }
        rooms.computeIfAbsent(auctionId, k -> ConcurrentHashMap.newKeySet()).add(session);
        log.debug("WebSocket joined auction room {} (session={})", auctionId, session.getId());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long auctionId = extractAuctionId(session.getUri());
        if (auctionId != null) {
            Set<WebSocketSession> set = rooms.get(auctionId);
            if (set != null) {
                set.remove(session);
            }
        }
    }

    public void broadcastAuctionUpdate(Long auctionId, Map<String, Object> payload) {
        Set<WebSocketSession> sessions = rooms.get(auctionId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(payload);
            TextMessage msg = new TextMessage(json);
            for (WebSocketSession session : sessions) {
                if (session.isOpen()) {
                    try {
                        synchronized (session) {
                            session.sendMessage(msg);
                        }
                    } catch (Exception ex) {
                        log.debug("Failed WS send to {}: {}", session.getId(), ex.getMessage());
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Failed to serialize WS auction broadcast: {}", ex.getMessage());
        }
    }

    private Long extractAuctionId(URI uri) {
        if (uri == null || uri.getPath() == null) return null;
        String[] parts = uri.getPath().split("/");
        if (parts.length == 0) return null;
        try {
            return Long.valueOf(parts[parts.length - 1]);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
