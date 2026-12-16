package com.caroclub.service;

import com.caroclub.model.Room;
import com.caroclub.model.User;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;

/** Common entry point for TCP and WebSocket after transport authentication. */
record CommandRouter(RoomService rooms, GameService game, MatchmakingService queue) {
    private static final Set<String> ACCOUNT_REQUIRED = Set.of(
            "rename", "invite", "inviteResponse", "cancelMatch", "match", "create", "join");

    void handle(User user, JsonNode data) {
        if (data == null || !data.isObject() || !data.path("type").isTextual()) {
            rooms.error(user, "Yêu cầu không hợp lệ.");
            return;
        }
        String type = data.get("type").textValue();
        if (user.accountUserId == null && (ACCOUNT_REQUIRED.contains(type)
                || rooms.inPvpRoom(user) && !"leave".equals(type))) {
            rooms.error(user, "Vui lòng đăng nhập để sử dụng các chức năng online.");
            return;
        }
        switch (type) {
            case "stats" -> rooms.stats(user);
            case "rename" -> rooms.rename(user, text(data, "name"));
            case "practice" -> rooms.practice(user);
            case "create" -> rooms.enter(user, null);
            case "join" -> rooms.enter(user, text(data, "roomId"));
            case "leave" -> rooms.leave(user);
            case "match" -> queue.find(user);
            case "cancelMatch" -> {
                queue.cancel(user);
                rooms.lobby();
            }
            case "invite" -> queue.invite(user, text(data, "targetUserId"));
            case "inviteResponse" -> queue.respond(user, text(data, "invitationId"), data.path("accept").asBoolean());
            default -> play(user, type, data);
        }
    }

    private void play(User user, String type, JsonNode data) {
        Room room = rooms.roomOf(user);
        if (room == null || !room.players.contains(user)) {
            rooms.error(user, "Bạn chưa ở trong phòng chơi.");
            return;
        }
        if (game.timeout(room)) return;
        switch (type) {
            case "move" -> game.move(user, room, data);
            case "undo" -> game.undo(user, room);
            case "chat" -> rooms.chat(user, room, text(data, "text"));
            case "drawOffer" -> game.drawOffer(user, room);
            case "drawResponse" -> game.drawResponse(user, room, data.path("accept").asBoolean());
            case "resign" -> game.resign(user, room);
            case "rematch" -> game.rematch(user, room);
            default -> rooms.error(user, "Lệnh không hợp lệ.");
        }
    }

    private static String text(JsonNode data, String field) {
        String value = data.path(field).textValue();
        return value == null ? "" : value.trim();
    }
}
