package websocket;

import chess.ChessGame;
import chess.InvalidMoveException;
import com.google.gson.Gson;
import dataaccess.AuthDAO;
import dataaccess.GameDAO;
import dataaccess.DataAccessException;
import io.javalin.websocket.WsMessageContext;
import model.AuthData;
import model.GameData;
import websocket.commands.UserGameCommand;
import websocket.commands.MakeMoveCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;

public class GameHandler {
    private final Gson gson = new Gson();
    private final AuthDAO authDAO;
    private final GameDAO gameDAO;
    private final ConnectionManager connections = new ConnectionManager();

    public GameHandler(AuthDAO authDAO, GameDAO gameDAO) {
        this.authDAO = authDAO;
        this.gameDAO = gameDAO;
    }

    public void handleMessage(WsMessageContext ctx) {
        UserGameCommand command = gson.fromJson(ctx.message(), UserGameCommand.class);

        switch (command.getCommandType()) {
            case CONNECT -> connect(ctx, command);
            case MAKE_MOVE -> makeMove(ctx, gson.fromJson(ctx.message(), MakeMoveCommand.class));
            case LEAVE -> leave(ctx, command);
            case RESIGN -> resign(ctx, command);
            default -> {
            }
        }
    }

    private void connect(WsMessageContext ctx, UserGameCommand command) {
        try {
            AuthData auth = authDAO.getAuth(command.getAuthToken());

            if (auth == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: unauthorized")));
                return;
            }

            GameData game = gameDAO.getGame(command.getGameID());

            if (game == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: game not found")));
                return;
            }

            connections.add(command.getGameID(), ctx);

            ctx.send(gson.toJson(new LoadGameMessage(game.game())));

            String message;

            if (auth.username().equals(game.whiteUsername())) {
                message = auth.username() + " joined the game as white";
            } else if (auth.username().equals(game.blackUsername())) {
                message = auth.username() + " joined the game as black";
            } else {
                message = auth.username() + " joined as an observer";
            }

            NotificationMessage notification = new NotificationMessage(message);

            connections.broadcast(command.getGameID(), ctx, gson.toJson(notification));

        } catch (DataAccessException e) {
            ctx.send(gson.toJson(new ErrorMessage("Error: " + e.getMessage())));
        }
    }

    private void makeMove(WsMessageContext ctx, MakeMoveCommand command) {
        try {
            AuthData auth = authDAO.getAuth(command.getAuthToken());

            if (auth == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: unauthorized")));
                return;
            }

            GameData game = gameDAO.getGame(command.getGameID());

            if (game == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: game not found")));
                return;
            }

            ChessGame.TeamColor color;

            if (auth.username().equals(game.whiteUsername())) {
                color = ChessGame.TeamColor.WHITE;
            } else if (auth.username().equals(game.blackUsername())) {
                color = ChessGame.TeamColor.BLACK;
            } else {
                ctx.send(gson.toJson(new ErrorMessage("Error: observers cannot move")));
                return;
            }

            if (game.game().getTeamTurn() == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: game already over")));
                return;
            }

            if (game.game().getTeamTurn() != color) {
                ctx.send(gson.toJson(new ErrorMessage("Error: not your turn")));
                return;
            }

            try {
                game.game().makeMove(command.getMove());
            } catch (InvalidMoveException e) {
                ctx.send(gson.toJson(new ErrorMessage("Error: invalid move")));
                return;
            }

            gameDAO.updateGame(game);

            LoadGameMessage loadGame = new LoadGameMessage(game.game());

            connections.broadcast(command.getGameID(), null, gson.toJson(loadGame));

            String message = auth.username() + " moved from "
                    + command.getMove().getStartPosition() + " to "
                    + command.getMove().getEndPosition();

            NotificationMessage notification = new NotificationMessage(message);

            connections.broadcast(command.getGameID(), ctx, gson.toJson(notification));

            ChessGame.TeamColor nextColor = game.game().getTeamTurn();

            if (game.game().isInCheckmate(nextColor)) {
                NotificationMessage checkmate = new NotificationMessage(nextColor + " is in checkmate");
                connections.broadcast(command.getGameID(), null, gson.toJson(checkmate));
            } else if (game.game().isInStalemate(nextColor)) {
                NotificationMessage stalemate = new NotificationMessage(nextColor + " is in stalemate");
                connections.broadcast(command.getGameID(), null, gson.toJson(stalemate));
            } else if (game.game().isInCheck(nextColor)) {
                NotificationMessage check = new NotificationMessage(nextColor + " is in check");
                connections.broadcast(command.getGameID(), null, gson.toJson(check));
            }

        } catch (DataAccessException e) {
            ctx.send(gson.toJson(new ErrorMessage("Error: " + e.getMessage())));
        }
    }

    private void leave(WsMessageContext ctx, UserGameCommand command) {
        try {
            AuthData auth = authDAO.getAuth(command.getAuthToken());

            if (auth == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: unauthorized")));
                return;
            }

            GameData game = gameDAO.getGame(command.getGameID());

            if (game == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: game not found")));
                return;
            }

            if (auth.username().equals(game.whiteUsername())) {
                GameData updatedGame = new GameData(
                        game.gameID(),
                        null,
                        game.blackUsername(),
                        game.gameName(),
                        game.game()
                );

                gameDAO.updateGame(updatedGame);

            } else if (auth.username().equals(game.blackUsername())) {
                GameData updatedGame = new GameData(
                        game.gameID(),
                        game.whiteUsername(),
                        null,
                        game.gameName(),
                        game.game()
                );

                gameDAO.updateGame(updatedGame);
            }

            connections.remove(command.getGameID(), ctx);

            String message = auth.username() + " left the game";

            NotificationMessage notification = new NotificationMessage(message);

            connections.broadcast(command.getGameID(), ctx, gson.toJson(notification));

        } catch (DataAccessException e) {
            ctx.send(gson.toJson(new ErrorMessage("Error: " + e.getMessage())));
        }
    }

    private void resign(WsMessageContext ctx, UserGameCommand command) {
        try {
            AuthData auth = authDAO.getAuth(command.getAuthToken());

            if (auth == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: unauthorized")));
                return;
            }

            GameData game = gameDAO.getGame(command.getGameID());

            if (game == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: game not found")));
                return;
            }

            if (!auth.username().equals(game.whiteUsername())
                    && !auth.username().equals(game.blackUsername())) {
                ctx.send(gson.toJson(new ErrorMessage("Error: observers cannot resign")));
                return;
            }

            if (game.game().getTeamTurn() == null) {
                ctx.send(gson.toJson(new ErrorMessage("Error: game already over")));
                return;
            }

            game.game().setTeamTurn(null);

            gameDAO.updateGame(game);

            String message = auth.username() + " resigned";

            NotificationMessage notification = new NotificationMessage(message);

            connections.broadcast(command.getGameID(), null, gson.toJson(notification));

        } catch (DataAccessException e) {
            ctx.send(gson.toJson(new ErrorMessage("Error: " + e.getMessage())));
        }
    }
}