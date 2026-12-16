package com.caroclub.service;

import static com.caroclub.service.RoomViewFactory.map;

import com.caroclub.model.Match;
import com.caroclub.model.Room;
import com.caroclub.model.User;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class RoomService {
    private static final Logger log = LoggerFactory.getLogger(RoomService.class);
    public static final long TURN_MS = 30_000, PLAYER_TOTAL_MS = 300_000, RECONNECT_MS = 30_000,
            DRAW_OFFER_COOLDOWN_MS = 10_000, BOT_MOVE_DELAY_MS = 350;
    private final GameService game = new GameService(this);
    private final MatchmakingService queue = new MatchmakingService(this);
    private final CommandRouter commands = new CommandRouter(this, game, queue);
    private final StatsService stats;
    private StatsService.Snapshot published;
    private final LongSupplier clock;
    private static final ObjectMapper WIRE_JSON = new ObjectMapper();
    private final Executor deliveryExecutor;
    private final Map<String, OutboundConnection> deliveries = new LinkedHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, User> sessions = new LinkedHashMap<>();
    private final Map<String, User> accountUsers = new LinkedHashMap<>();
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    private final Executor historyExecutor;

    // Written only while holding the state lock. Dispatch and MongoDB work happen after release.
    private Set<OutboundConnection> outbound;
    private List<Runnable> writes;

    @Autowired
    public RoomService(StatsService stats) {
        this(stats, System::currentTimeMillis, Executors.newVirtualThreadPerTaskExecutor(), newHistoryExecutor());
    }

    private RoomService(StatsService stats, LongSupplier clock, Executor deliveryExecutor,
            Executor historyExecutor) {
        this.stats = stats;
        this.published = stats.snapshot();
        this.clock = clock;
        this.deliveryExecutor = deliveryExecutor;
        this.historyExecutor = historyExecutor;
    }

    private static ExecutorService newHistoryExecutor() {
        return new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(128), task -> {
            Thread thread = new Thread(task, "caro-match-history");
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.CallerRunsPolicy());
    }

    private <T> T withStateLock(Supplier<T> operation) {
        Set<OutboundConnection> batch = new LinkedHashSet<>();
        List<Runnable> persistence = new ArrayList<>();
        try {
            synchronized (this) {
                outbound = batch;
                writes = persistence;
                try { return operation.get(); }
                finally { outbound = null; writes = null; }
            }
        } finally {
            for (OutboundConnection connection : batch) connection.dispatch(deliveryExecutor);
            for (Runnable task : persistence) historyExecutor.execute(task);
        }
    }

    @PreDestroy
    public void destroy() {
        if (historyExecutor instanceof ExecutorService writer) {
            writer.shutdown();
            try {
                if (!writer.awaitTermination(10, TimeUnit.SECONDS))
                    log.warn("Chưa hoàn tất lưu lịch sử khi dừng server.");
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        if (deliveryExecutor instanceof ExecutorService sender) sender.shutdownNow();
    }

    long now() {
        return clock.getAsLong();
    }

    public record Connected(User user, String connectionId) {}

    private String randomToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return java.util.HexFormat.of().formatHex(bytes);
    }

    public Connected connect(String token, Consumer<byte[]> send, Runnable close, AuthService.AccountView account) {
        return withStateLock(() -> connectLocked(token, send, close, account));
    }

    private Connected connectLocked(String token, Consumer<byte[]> send, Runnable close, AuthService.AccountView account) {
        String accountUserId = account == null ? null : account.id();
        // An authenticated identity is selected only by the verified account, never a guest token.
        User user = accountUserId == null ? sessions.get(token) : accountUsers.get(accountUserId);
        if (user == null || !Objects.equals(accountUserId, user.accountUserId)) {
            if (sessions.size() >= 1000) throw new IllegalStateException("Server đang đầy. Vui lòng thử lại sau.");
            user = new User();
            user.token = randomToken();
            sessions.put(user.token, user);
            if (accountUserId != null) {
                user.id = user.accountUserId = accountUserId;
                user.username = account.username();
                user.name = account.name() == null || account.name().isBlank() ? account.username() : account.name();
                accountUsers.put(accountUserId, user);
            }
        }
        // Expire the old seat before marking the user online, even before the next tick.
        if (!user.online() && user.roomId != null && now() - user.lastSeen >= RECONNECT_MS)
            leave(user);
        String connectionId = UUID.randomUUID().toString();
        user.connections.add(connectionId);
        OutboundConnection connection = new OutboundConnection(send, close);
        deliveries.put(connectionId, connection);
        user.lastSeen = now();
        var welcome = map("type", "welcome", "id", user.id, "name", user.name, "token", user.token, "serverTime", now(),
                "profileToken", null, "profileId", user.id, "boardSize", GameRules.SIZE);
        enqueue(connection, () -> encode(welcome));
        Room room = rooms.get(user.roomId);
        if (room != null) {
            if (!room.bot && "playing".equals(room.status)
                    && room.remaining != null && room.players.stream().allMatch(User::online)) {
                game.startTurnTimer(room, room.remaining);
            }
            broadcast(room);
        }
        lobby();
        stats(user);
        return new Connected(user, connectionId);
    }

    public synchronized int roomCount() {
        return rooms.size();
    }

    User account(String id) { return accountUsers.get(id); }
    Room roomOf(User user) { return rooms.get(user.roomId); }

    public void handle(User user, JsonNode data) {
        withStateLock(() -> {
            if (user.online()) commands.handle(user, data);
            return null;
        });
    }

    private static byte[] encode(Object payload) {
        try { return WIRE_JSON.writeValueAsBytes(payload); }
        catch (JsonProcessingException e) { throw new IllegalStateException("Invalid server message", e); }
    }

    private void enqueue(OutboundConnection connection, Supplier<byte[]> payload) {
        connection.enqueue(payload);
        outbound.add(connection);
    }

    private void enqueue(User user, Supplier<byte[]> payload) {
        for (String id : user.connections) enqueue(deliveries.get(id), payload);
    }

    void send(User user, Object payload) {
        // Notifications and cached stats are immutable, so encoding can wait until dispatch.
        enqueue(user, () -> encode(payload));
    }

    private void broadcast(List<User> recipients, Object payload) {
        // Freeze mutable state once before unlocking. TCP and WebSocket share these UTF-8 bytes.
        byte[] bytes = encode(payload);
        for (User recipient : recipients) enqueue(recipient, () -> bytes);
    }

    void error(User user, String message) {
        send(user, map("type", "error", "message", message));
    }

    void stats(User user) { send(user, published.message(user.accountUserId)); }

    void broadcast(Room room) {
        broadcast(room.players, map("type", "room", "room", RoomViewFactory.snapshot(room, now())));
    }

    void lobby() {
        List<User> online = sessions.values().stream().filter(User::online).toList();
        List<Map<String, Object>> onlineUsers = online.stream().map(u -> {
            Room r = roomOf(u);
            String status = queue.waiting(u) ? "matching" : "idle";
            if (r != null && !r.bot) status = "playing".equals(r.status) ? "playing" : "waiting";
            double score = u.accountUserId == null ? 0 : published.points().getOrDefault(u.id, 0.0);
            return map("id", u.id, "name", u.name, "status", status, "profileId", u.accountUserId, "score", score);
        }).toList();
        broadcast(online, map("type", "lobby", "online", online.size(),
                "matching", queue.size(), "users", onlineUsers));
    }

    private void publishStats() {
        var previous = published;
        published = stats.snapshot();
        boolean rankingChanged = !previous.leaderboard().equals(published.leaderboard());
        for (User user : sessions.values()) {
            if (!user.online()) continue;
            if (rankingChanged || previous.histories().get(user.id) != published.histories().get(user.id))
                stats(user);
        }
        if (!previous.points().equals(published.points())) lobby();
    }

    void record(Match match) {
        writes.add(() -> {
            try {
                stats.record(match);
                withStateLock(() -> { publishStats(); return null; });
            } catch (RuntimeException e) {
                log.error("Không thể lưu ván {}.", match.id, e);
            }
        });
    }

    void rename(User user, String value) {
        if (value.isBlank()) {
            error(user, "Tên không hợp lệ.");
            return;
        }
        String name = value.substring(0, Math.min(value.length(), 24));
        writes.add(() -> {
            try {
                stats.rename(user.id, name);
                withStateLock(() -> {
                    user.name = name;
                    send(user, map("type", "renamed", "name", name));
                    if (roomOf(user) != null) broadcast(roomOf(user));
                    lobby();
                    publishStats();
                    return null;
                });
            } catch (RuntimeException e) {
                log.warn("Không thể lưu tên người chơi.", e);
                withStateLock(() -> { error(user, "Không thể lưu tên mới."); return null; });
            }
        });
    }

    boolean inPvpRoom(User user) {
        Room room = rooms.get(user.roomId);
        return room != null && !room.bot;
    }

    void clearBotRoom(User user) {
        Room room = rooms.get(user.roomId);
        if (room != null && room.bot) {
            rooms.remove(room.id);
            user.roomId = null;
        }
    }

    Room createRoom(User user) {
        if (rooms.size() >= 100)
            return null;
        String id;
        do {
            byte[] bytes = new byte[3];
            random.nextBytes(bytes);
            id = java.util.HexFormat.of().withUpperCase().formatHex(bytes);
        } while (rooms.containsKey(id));
        Room room = new Room();
        room.id = id;
        room.players.add(user);
        rooms.put(id, room);
        user.roomId = id;
        return room;
    }

    void joinRoom(User user, Room room) {
        room.players.add(user);
        user.roomId = room.id;
        game.reset(room);
    }

    void leave(User user) {
        queue.cancel(user);
        Room room = roomOf(user);
        if (room != null && "playing".equals(room.status) && !room.bot && !game.expireTurn(room)) {
            User other = room.players.get(room.players.getFirst() == user ? 1 : 0);
            game.finish(room, other.id, "leave", List.of());
        }
        user.roomId = null;
        send(user, map("type", "left"));
        if (room == null) { lobby(); return; }
        room.players.remove(user);
        if (room.players.isEmpty()) {
            rooms.remove(room.id);
        } else {
            room.rematch.clear();
            broadcast(room);
            for (User remainingPlayer : room.players) {
                send(remainingPlayer, map("type", "notice", "message", user.name + " đã dừng chơi và rời khỏi phòng."));
            }
        }
        lobby();
    }

    void practice(User user) {
        if (inPvpRoom(user)) {
            error(user, "Hãy rời phòng hiện tại trước.");
            return;
        }
        queue.cancel(user);
        Room existing = rooms.get(user.roomId);
        if (existing != null && existing.bot) {
            game.reset(existing);
            broadcast(existing);
            lobby();
            return;
        }
        Room room = createRoom(user);
        if (room == null) {
            error(user, "Đã đạt giới hạn 100 phòng.");
            return;
        }
        room.bot = true;
        game.reset(room);
        broadcast(room);
        lobby();
    }

    void enter(User user, String code) {
        if (inPvpRoom(user) || queue.waiting(user)) {
            error(user, "Hãy rời phòng hoặc hủy tìm trận trước.");
            return;
        }
        Room room;
        if (code == null) {
            clearBotRoom(user);
            room = createRoom(user);
            if (room == null) {
                error(user, "Đã đạt giới hạn 100 phòng.");
                return;
            }
        } else {
            room = rooms.get(code.toUpperCase(java.util.Locale.ROOT));
            if (room == null || room.bot) {
                error(user, "Không tìm thấy phòng. Hãy kiểm tra lại mã.");
                return;
            }
            if (room.players.size() >= 2 || !room.status.equals("waiting")) {
                error(user, "Phòng đã đủ người hoặc đã bắt đầu.");
                return;
            }
            if (room.players.stream().anyMatch(p -> !p.online())) {
                error(user, "Chủ phòng đang mất kết nối. Vui lòng chọn phòng khác.");
                return;
            }
            if (room.players.getFirst().id.equals(user.id)) {
                error(user, "Không thể chơi với cùng một tài khoản.");
                return;
            }
            clearBotRoom(user);
            joinRoom(user, room);
        }
        broadcast(room);
        lobby();
    }

    void chat(User user, Room room, String content) {
        if (content.length() > 300)
            content = content.substring(0, 300);
        if (content.isEmpty())
            return;
        if (user.lastChat >= 0 && now() - user.lastChat < 500) {
            error(user, "Bạn đang gửi tin nhắn quá nhanh.");
            return;
        }
        user.lastChat = now();
        room.messages.add(map("id", UUID.randomUUID().toString(), "userId", user.id, "name", user.name,
                "text", content, "at", now()));
        if (room.messages.size() > 60)
            room.messages.removeFirst();
        broadcast(room);
    }

    public void disconnect(User user, String connectionId) {
        withStateLock(() -> { disconnectLocked(user, connectionId); return null; });
    }

    private void disconnectLocked(User user, String connectionId) {
        if (!user.connections.remove(connectionId)) return;
        OutboundConnection connection = deliveries.remove(connectionId);
        connection.discard();
        user.lastSeen = now();
        if (user.online())
            return;
        queue.disconnect(user);
        Room room = rooms.get(user.roomId);
        if (room != null) {
            if (!room.bot && "playing".equals(room.status)
                    && room.deadline != null && !game.expireTurn(room)) {
                long remainingTurn = Math.max(0, room.deadline - now());
                game.consumeTurnTime(room);
                room.remaining = remainingTurn;
                room.deadline = null;
            }
            broadcast(room);
        }
        lobby();
    }

    @Scheduled(fixedDelay = 250)
    public void tick() {
        withStateLock(() -> { tickLocked(); return null; });
    }

    private void tickLocked() {
        long time = now();
        queue.expire(time);
        var users = sessions.values().iterator();
        while (users.hasNext()) {
            User user = users.next();
            if (user.online()) continue;
            if (user.roomId != null && time - user.lastSeen >= RECONNECT_MS) leave(user);
            if (time - user.lastSeen > 600_000) {
                users.remove();
                if (user.accountUserId != null) accountUsers.remove(user.accountUserId, user);
            }
        }
        for (Room room : rooms.values()) game.tick(room);
    }
}
