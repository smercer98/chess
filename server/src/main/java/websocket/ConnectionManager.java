package websocket;

import io.javalin.websocket.WsContext;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ConnectionManager {
    private final Map<Integer, Set<WsContext>> connections = new ConcurrentHashMap<>();

    public void add(int gameID, WsContext ctx) {
        connections.computeIfAbsent(gameID, id -> ConcurrentHashMap.newKeySet());
        connections.get(gameID).add(ctx);
    }

    public void remove(int gameID, WsContext ctx) {
        Set<WsContext> gameConnections = connections.get(gameID);

        if (gameConnections != null) {
            gameConnections.remove(ctx);
        }
    }

    public void broadcast(int gameID, WsContext exclude, String message) {
        Set<WsContext> gameConnections = connections.get(gameID);

        if (gameConnections != null) {
            for (WsContext connection : gameConnections) {
                if (!connection.equals(exclude) && connection.session.isOpen()) {
                    connection.send(message);
                }
            }
        }
    }
}