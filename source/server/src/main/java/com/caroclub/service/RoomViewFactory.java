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

    static Map<String, Object> snapshot(Room room, long serverTime) {
        List<Map<String, Object>> players;
        if (room.finalPlayers != null) {
            players = room.finalPlayers;
        } else {
            players = new ArrayList<>(room.players.stream()
                    .map(player -> map("id", player.id, "name", player.name, "online", player.online()))
                    .toList());
            if (room.bot) {
                players.add(map("id", "bot", "name", "Caro Bot", "online", true));
            }
        }
        return map("id", room.id, "round", room.round, "size", GameRules.SIZE, "bot", room.bot,
                "isPrivate", room.isPrivate, "board", room.board, "status", room.status, "turn", room.turn,
                "players", players, "moves", room.moves, "winner", room.winner, "line", room.line,
                "reason", room.reason, "deadline", room.remaining != null ? null : room.deadline,
                "remaining", room.remaining, "turnStartedAt", room.turnStartedAt,
                "totalRemainingX", room.totalRemainingX, "totalRemainingO", room.totalRemainingO,
                "messages", room.messages, "rematch", new ArrayList<>(room.rematch),
                "drawOfferedBy", room.drawOfferedBy, "spectators", room.spectators.size(),
                "serverTime", serverTime);
    }

    static Map<String, Object> lobbyRoom(Room room) {
        return map("id", room.id, "host", room.players.getFirst().name, "count", room.players.size(),
                "status", room.status, "isPrivate", room.isPrivate, "spectators", room.spectators.size());
    }
}
