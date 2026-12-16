package com.caroclub.service;

import static com.caroclub.service.RoomViewFactory.map;

import com.caroclub.model.Invitation;
import com.caroclub.model.Room;
import com.caroclub.model.User;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** The insertion order of the queue is the order in which players joined. */
final class MatchmakingService {
    private final RoomService rooms;
    private final Set<User> queue = new LinkedHashSet<>();
    private final Map<String, Invitation> invitations = new HashMap<>();

    MatchmakingService(RoomService rooms) { this.rooms = rooms; }

    boolean waiting(User user) { return queue.contains(user); }
    int size() { return queue.size(); }
    void expire(long now) { invitations.values().removeIf(inv -> now >= inv.expiresAt); }

    void disconnect(User user) {
        queue.remove(user);
        invitations.values().removeIf(inv -> inv.from == user || inv.to == user);
    }

    void cancel(User user) {
        if (queue.remove(user)) rooms.send(user, map("type", "matchmaking", "waiting", false));
    }

    private boolean busy(User user) { return rooms.inPvpRoom(user) || waiting(user); }

    void invite(User user, String targetId) {
        User target = rooms.account(targetId);
        if (target == null || !target.online()) {
            rooms.error(user, "Không tìm thấy người chơi này.");
            return;
        }
        if (target.id.equals(user.id)) {
            rooms.error(user, "Không thể tự mời bản thân.");
            return;
        }
        if (busy(target)) {
            rooms.error(user, "Người chơi này đang bận.");
            return;
        }
        if (busy(user)) {
            rooms.error(user, "Bạn đang trong phòng hoặc đang tìm trận.");
            return;
        }
        Invitation inv = new Invitation();
        inv.from = user;
        inv.to = target;
        inv.expiresAt = rooms.now() + 60_000;
        invitations.put(inv.id, inv);

        rooms.send(target, map("type", "invitation", "id", inv.id, "fromId", user.id, "fromName", user.name, "name",
                user.name, "expiresAt", inv.expiresAt));
        rooms.send(user, map("type", "notice", "message", "Đã gửi lời mời đến " + target.name + "."));
    }

    void respond(User user, String invId, boolean accept) {
        Invitation inv = invitations.get(invId);
        if (inv == null || rooms.now() >= inv.expiresAt || inv.to != user) {
            rooms.error(user, "Lời mời không hợp lệ hoặc đã hết hạn.");
            return;
        }
        invitations.remove(invId);
        if (!accept) {
            rooms.send(inv.from, map("type", "notice", "message", user.name + " đã từ chối lời mời thách đấu."));
            return;
        }
        if (!inv.from.online()) {
            rooms.error(user, "Người mời đã ngoại tuyến.");
            return;
        }
        if (busy(inv.from) || busy(user)) {
            rooms.error(user, "Một trong hai người đang bận.");
            return;
        }
        rooms.clearBotRoom(inv.from);
        rooms.clearBotRoom(user);

        // Người thách đấu nhận O (đi sau), người bị thách đấu nhận X (đi trước)
        Room room = rooms.createRoom(user);
        if (room == null) {
            rooms.error(user, "Đã đạt giới hạn 100 phòng.");
            return;
        }
        rooms.joinRoom(inv.from, room);
        rooms.broadcast(room);
        rooms.lobby();
    }

    void find(User user) {
        if (rooms.inPvpRoom(user)) {
            rooms.error(user, "Hãy rời phòng hiện tại trước.");
            return;
        }
        rooms.clearBotRoom(user);
        if (waiting(user)) return;
        User opponent = queue.stream().filter(candidate -> candidate.online() && candidate.roomId == null)
                .findFirst().orElse(null);
        if (opponent != null) {
            Room room = rooms.createRoom(opponent);
            if (room == null) {
                rooms.error(user, "Đã đạt giới hạn 100 phòng.");
                return;
            }
            queue.remove(opponent);
            rooms.send(opponent, map("type", "matchmaking", "waiting", false));
            rooms.send(user, map("type", "matchmaking", "waiting", false));
            rooms.joinRoom(user, room);
            rooms.broadcast(room);
            rooms.lobby();
        } else {
            queue.add(user);
            rooms.send(user, map("type", "matchmaking", "waiting", true));
            rooms.lobby();
        }
    }
}
