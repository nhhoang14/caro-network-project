package com.caroclub.service;

import com.caroclub.model.Room;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Maps in-memory room state to the stable WebSocket and TCP response shape. */
final class RoomViewFactory {
    private RoomViewFactory() {}

    static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            result.put((String) pairs[index], pairs[index + 1]);
        }
        return result;
    }

    static List<Map<String, Object>> players(Room room) {
        List<Map<String, Object>> players = new ArrayList<>(2);
        room.players.forEach(player -> players.add(map(
                "id", player.id, "name", player.name, "online", player.online())));
        if (room.bot) players.add(map("id", "bot", "name", "Caro Bot", "online", true));
        return players;
    }

    static Map<String, Object> snapshot(Room room, long serverTime) {
        var players = room.finalPlayers == null ? players(room) : room.finalPlayers;
        return map("id", room.id, "round", room.round, "size", GameRules.SIZE, "bot", room.bot,
                "board", room.board, "status", room.status, "turn", room.turn,
                "players", players, "moves", room.moves, "winner", room.winner, "line", room.line,
                "reason", room.reason, "deadline", room.remaining != null ? null : room.deadline,
                "remaining", room.remaining, "turnStartedAt", room.turnStartedAt,
                "totalRemainingX", room.totalRemainingX, "totalRemainingO", room.totalRemainingO,
                "messages", room.messages, "rematch", new ArrayList<>(room.rematch),
                "drawOfferedBy", room.drawOfferedBy, "serverTime", serverTime);
    }

}
