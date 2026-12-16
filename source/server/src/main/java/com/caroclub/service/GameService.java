package com.caroclub.service;

import static com.caroclub.service.RoomService.*;
import static com.caroclub.service.RoomViewFactory.map;

import com.caroclub.model.Match;
import com.caroclub.model.MatchMove;
import com.caroclub.model.MatchPlayer;
import com.caroclub.model.Room;
import com.caroclub.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Turn and round transitions, called only while RoomService holds the state lock. */
final class GameService {
    private final RoomService rooms;

    GameService(RoomService rooms) { this.rooms = rooms; }

    void consumeTurnTime(Room room) {
        if (room.bot || room.turnStartedAt == null) return;
        long elapsed = Math.max(0, rooms.now() - room.turnStartedAt);
        if ("X".equals(room.turn)) {
            room.totalRemainingX = Math.max(0, room.totalRemainingX - elapsed);
        } else {
            room.totalRemainingO = Math.max(0, room.totalRemainingO - elapsed);
        }
        room.turnStartedAt = null;
    }

    void startTurnTimer(Room room, long turnLimitMs) {
        if (room.bot) {
            room.deadline = null;
            room.turnStartedAt = null;
            room.remaining = null;
            return;
        }
        long totalLeft = "X".equals(room.turn) ? room.totalRemainingX : room.totalRemainingO;
        long startedAt = rooms.now();
        room.turnStartedAt = startedAt;
        room.deadline = startedAt + Math.min(turnLimitMs, totalLeft);
        room.remaining = null;
    }

    void reset(Room room) {
        room.round = UUID.randomUUID().toString();
        room.finalPlayers = null;
        room.board = GameRules.emptyBoard();
        room.moves = new ArrayList<>();
        room.winner = null;
        room.line = List.of();
        room.reason = null;
        room.turn = "X";
        room.status = "playing";
        room.totalRemainingX = PLAYER_TOTAL_MS;
        room.totalRemainingO = PLAYER_TOTAL_MS;
        room.botMoveAt = null;
        room.rematch.clear();
        room.drawOfferedBy = null;
        room.players.forEach(player -> player.lastDrawOffer = -1);
        startTurnTimer(room, TURN_MS);
    }

    void finish(Room room, String winner, String reason, List<Integer> line) {
        consumeTurnTime(room);
        room.finalPlayers = RoomViewFactory.players(room);
        room.status = "finished";
        room.winner = winner;
        room.reason = reason;
        room.line = line;
        room.deadline = null;
        room.remaining = null;
        room.turnStartedAt = null;
        room.botMoveAt = null;
        room.drawOfferedBy = null;
        List<MatchPlayer> matchPlayers = new ArrayList<>(room.players.stream()
                .map(player -> new MatchPlayer(player.accountUserId, player.name, false)).toList());
        if (room.bot) matchPlayers.add(new MatchPlayer("bot", "Caro Bot", true));
        if (matchPlayers.size() == 2 && matchPlayers.getFirst().id != null) {
            rooms.record(new Match(room.round, room.id, matchPlayers, winner, reason,
                    List.copyOf(room.moves), rooms.now()));
        }
    }

    void move(User user, Room room, JsonNode data) {
        if (!"playing".equals(room.status)) {
            rooms.error(user, "Ván đấu chưa bắt đầu hoặc đã kết thúc.");
            return;
        }
        if (room.players.stream().anyMatch(p -> !p.online())) {
            rooms.error(user, "Đang đợi đối thủ kết nối lại.");
            return;
        }
        String symbol = room.players.getFirst().id.equals(user.id) ? "X" : "O";
        if (!room.turn.equals(symbol)) {
            rooms.error(user, "Chưa đến lượt của bạn.");
            return;
        }
        JsonNode indexNode = data.path("index");
        int index = indexNode.isIntegralNumber() && indexNode.canConvertToInt() ? indexNode.asInt(-1) : -1;
        if (index < 0 || index >= GameRules.CELL_COUNT || room.board.get(index) != null) {
            rooms.error(user, "Ô cờ không hợp lệ.");
            return;
        }
        String cancelledDrawRequester = room.drawOfferedBy;
        room.drawOfferedBy = null;
        play(room, index, symbol, user.id);
        if (cancelledDrawRequester != null) {
            room.players.stream().filter(p -> p.id.equals(cancelledDrawRequester)).findFirst()
                    .ifPresent(p -> rooms.send(p, map("type", "notice", "message",
                            cancelledDrawRequester.equals(user.id)
                                    ? "Đề nghị hòa đã được hủy vì bạn tiếp tục đi cờ."
                                    : user.name + " đã từ chối đề nghị hòa bằng cách tiếp tục đi cờ.")));
        }
    }

    private void play(Room room, int index, String symbol, String playerId) {
        room.board.set(index, symbol);
        room.moves.add(new MatchMove(room.moves.size() + 1, index));
        List<Integer> line = GameRules.winningLine(room.board, index, symbol);
        if (!line.isEmpty()) finish(room, playerId, "five", line);
        else if (room.moves.size() == GameRules.CELL_COUNT) finish(room, null, "draw", List.of());
        else {
            consumeTurnTime(room);
            room.turn = "X".equals(symbol) ? "O" : "X";
            if (room.bot) room.botMoveAt = "O".equals(room.turn) ? rooms.now() + BOT_MOVE_DELAY_MS : null;
            else startTurnTimer(room, TURN_MS);
        }
        rooms.broadcast(room);
        if (!room.bot && "finished".equals(room.status)) rooms.lobby();
    }

    void undo(User user, Room room) {
        if (!room.bot) {
            rooms.error(user, "Chỉ hỗ trợ đi lại khi đấu với máy.");
            return;
        }
        if (!"playing".equals(room.status) || room.moves.isEmpty())
            return;
        int removeCount = room.moves.getLast().step() % 2 == 0 && room.moves.size() >= 2 ? 2 : 1;
        for (int i = 0; i < removeCount; i++) room.board.set(room.moves.removeLast().index(), null);
        room.turn = "X";
        room.botMoveAt = null;
        rooms.broadcast(room);
    }

    void drawOffer(User user, Room room) {
        if (room.bot) {
            rooms.error(user, "Không thể xin hòa khi đấu với máy.");
            return;
        }
        if (!"playing".equals(room.status)) {
            rooms.error(user, "Ván đấu chưa bắt đầu hoặc đã kết thúc.");
            return;
        }
        if (room.players.size() < 2) {
            rooms.error(user, "Chưa có đối thủ để gửi đề nghị hòa.");
            return;
        }
        if (room.players.stream().anyMatch(p -> !p.online())) {
            rooms.error(user, "Không thể xin hòa khi đối thủ đang mất kết nối.");
            return;
        }
        if (room.drawOfferedBy != null) {
            rooms.error(user, room.drawOfferedBy.equals(user.id)
                    ? "Bạn đã gửi đề nghị hòa rồi."
                    : "Đối thủ đang đề nghị hòa. Hãy đồng ý hoặc từ chối đề nghị đó.");
            return;
        }
        if (user.lastDrawOffer >= 0 && rooms.now() - user.lastDrawOffer < DRAW_OFFER_COOLDOWN_MS) {
            rooms.error(user, "Bạn vừa gửi đề nghị hòa. Vui lòng chờ một lúc trước khi gửi lại.");
            return;
        }
        user.lastDrawOffer = rooms.now();
        room.drawOfferedBy = user.id;
        rooms.broadcast(room);
        room.players.stream().filter(p -> !p.id.equals(user.id)).findFirst()
                .ifPresent(p -> rooms.send(p, map("type", "drawOfferReceived", "fromName", user.name)));
        rooms.send(user, map("type", "notice", "message", "Đã gửi đề nghị hòa đến đối thủ."));
    }

    void drawResponse(User user, Room room, boolean accept) {
        if (!"playing".equals(room.status))
            return;
        if (room.drawOfferedBy == null || room.drawOfferedBy.equals(user.id))
            return;
        if (accept) {
            room.drawOfferedBy = null;
            finish(room, null, "agreement", List.of());
            rooms.broadcast(room);
            rooms.lobby();
        } else {
            String requester = room.drawOfferedBy;
            room.drawOfferedBy = null;
            rooms.broadcast(room);
            room.players.stream().filter(p -> p.id.equals(requester)).findFirst()
                    .ifPresent(
                            p -> rooms.send(p, map("type", "notice", "message", user.name + " đã từ chối đề nghị hòa.")));
        }
    }

    void resign(User user, Room room) {
        if (!"playing".equals(room.status))
            return;
        String other = room.bot ? "bot"
                : room.players.stream().filter(p -> !p.id.equals(user.id)).findFirst().map(p -> p.id)
                        .orElse(null);
        finish(room, other, "resign", List.of());
        rooms.broadcast(room);
        if (!room.bot)
            rooms.lobby();
    }

    void rematch(User user, Room room) {
        if (!"finished".equals(room.status))
            return;
        if (room.bot) {
            reset(room);
            rooms.broadcast(room);
            return;
        }
        if (room.players.size() < 2) {
            rooms.error(user, "Đối thủ đã rời phòng. Hãy tạo phòng mới.");
            return;
        }
        room.rematch.add(user.id);
        if (room.rematch.size() == 2 && room.players.stream().allMatch(User::online)) {
            Collections.reverse(room.players);
            reset(room);
        }
        rooms.broadcast(room);
        if ("playing".equals(room.status))
            rooms.lobby();
    }

    boolean expireTurn(Room room) {
        if (room.deadline == null || rooms.now() < room.deadline || !"playing".equals(room.status)) return false;
        int winner = "X".equals(room.turn) ? 1 : 0;
        finish(room, room.moves.isEmpty() ? null : room.players.get(winner).id, "timeout", List.of());
        return true;
    }

    boolean timeout(Room room) {
        if (!expireTurn(room)) return false;
        rooms.broadcast(room);
        rooms.lobby();
        return true;
    }

    void tick(Room room) {
        if (!room.bot) {
            timeout(room);
        } else if (room.botMoveAt != null && rooms.now() >= room.botMoveAt && "playing".equals(room.status)) {
            room.botMoveAt = null;
            int index = GameRules.chooseBotMove(room.board, "O");
            if (index >= 0 && index < GameRules.CELL_COUNT && room.board.get(index) == null)
                play(room, index, "O", "bot");
        }
    }
}
