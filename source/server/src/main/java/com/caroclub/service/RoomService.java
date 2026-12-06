package com.caroclub.service;

import static com.caroclub.service.RoomViewFactory.map;

import com.caroclub.model.Match;
import com.caroclub.model.MatchMove;
import com.caroclub.model.MatchPlayer;
import com.caroclub.model.Invitation;
import com.caroclub.model.Room;
import com.caroclub.model.User;
import com.caroclub.repository.HistoryStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final Set<String> ACCOUNT_REQUIRED_COMMANDS = Set.of(
            "rename", "invite", "inviteResponse", "cancelMatch", "match", "create", "join",
            "roomVisibility");
    private final HistoryStore history;
    private final LongSupplier clock;
    private static final ObjectMapper WIRE_JSON = new ObjectMapper();
    private final Executor deliveryExecutor;
    private final ExecutorService ownedDeliveryExecutor;
    private final Map<String, OutboundConnection> deliveries = new LinkedHashMap<>();
    private final ThreadLocal<Set<OutboundConnection>> outbound = new ThreadLocal<>();
    private final ThreadLocal<List<Runnable>> completedMatches = new ThreadLocal<>();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, User> sessions = new LinkedHashMap<>();
    private final Map<String, User> accountUsers = new LinkedHashMap<>();
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    private final MatchmakingQueue queue = new MatchmakingQueue();
    private final Map<String, Invitation> invitations = new ConcurrentHashMap<>();
    private final Executor historyExecutor;
    private final ExecutorService managedHistoryExecutor;

    private record StatsRecipient(String userId, List<OutboundConnection> connections) {}

    @Autowired
    public RoomService(HistoryStore history) {
        this(history, System::currentTimeMillis, Executors.newVirtualThreadPerTaskExecutor(), newHistoryExecutor(), true);
    }

    public RoomService(HistoryStore history, LongSupplier clock) {
        this(history, clock, Executors.newVirtualThreadPerTaskExecutor(), Runnable::run, true);
    }

    public RoomService(HistoryStore history, LongSupplier clock, Executor deliveryExecutor) {
        this(history, clock, deliveryExecutor, Runnable::run, false);
    }

    private RoomService(HistoryStore history, LongSupplier clock, Executor deliveryExecutor,
            Executor historyExecutor, boolean ownsDelivery) {
        this.history = history;
        this.clock = clock;
        this.deliveryExecutor = deliveryExecutor;
        this.ownedDeliveryExecutor = ownsDelivery ? (ExecutorService) deliveryExecutor : null;
        this.historyExecutor = historyExecutor;
        this.managedHistoryExecutor = historyExecutor instanceof ExecutorService executor ? executor : null;
    }

    private static ExecutorService newHistoryExecutor() {
        return new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(128), task -> {
            Thread thread = new Thread(task, "caro-match-history");
            thread.setDaemon(true);
            return thread;
        }, new ThreadPoolExecutor.CallerRunsPolicy());
    }

    private <T> T withStateLock(Supplier<T> operation) {
        if (Thread.holdsLock(this)) return operation.get();
        Set<OutboundConnection> batch = new LinkedHashSet<>();
        List<Runnable> persistence = new ArrayList<>();
        try {
            synchronized (this) {
                outbound.set(batch);
                completedMatches.set(persistence);
                try { return operation.get(); }
                finally { outbound.remove(); completedMatches.remove(); }
            }
        } finally {
            for (OutboundConnection connection : batch) connection.dispatch(deliveryExecutor);
            for (Runnable task : persistence) historyExecutor.execute(task);
        }
    }

    @PreDestroy
    public void destroy() {
        if (managedHistoryExecutor != null) managedHistoryExecutor.shutdown();
        if (ownedDeliveryExecutor != null) ownedDeliveryExecutor.shutdownNow();
    }

    private long now() {
        return clock.getAsLong();
    }

    private static String nonBlank(String value, String fallback) {
        if (value != null && !value.isBlank()) return value;
        return fallback == null || fallback.isBlank() ? "Người chơi" : fallback;
    }

    public record Connected(User user, String connectionId) {
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return java.util.HexFormat.of().formatHex(bytes);
    }

    public Connected connect(String token, Consumer<Object> send, Runnable close, String profileToken) {
        return connect(token, send, close, profileToken, null, null, null);
    }

    public Connected connect(String token, Consumer<Object> send, Runnable close, String profileToken,
            String accountUserId) {
        return connect(token, send, close, profileToken, accountUserId, null, null);
    }

    public Connected connect(String token, Consumer<Object> send, Runnable close, String profileToken,
            String accountUserId, String username, String accountName) {
        return withStateLock(() -> connectLocked(token, send, close, profileToken, accountUserId, username, accountName));
    }

    private Connected connectLocked(String token, Consumer<Object> send, Runnable close, String profileToken,
            String accountUserId, String username, String accountName) {
        User user = token == null ? null : sessions.get(token);
        if (accountUserId != null && accountUsers.containsKey(accountUserId))
            user = accountUsers.get(accountUserId);
        if (user == null) {
            if (users().size() >= 1000)
                throw new IllegalStateException("Server đang đầy. Vui lòng thử lại sau.");
            user = new User();
            user.token = randomToken();
        }
        // Expire the old seat before marking the user online, even before the next tick.
        if (!user.online() && user.roomId != null && now() - user.lastSeen >= RECONNECT_MS)
            leave(user);
        boolean switchingIdentity = !Objects.equals(user.accountUserId, accountUserId);
        if (switchingIdentity && user.roomId != null)
            leave(user);
        if (switchingIdentity && user.accountUserId != null)
            accountUsers.remove(user.accountUserId, user);
        if (accountUserId != null)
            accountUsers.put(accountUserId, user);
        if (token != null)
            sessions.put(token, user);
        sessions.putIfAbsent(user.token, user);
        String connectionId = UUID.randomUUID().toString();
        user.connections.put(connectionId, new User.Connection(send, close));
        OutboundConnection connection = new OutboundConnection(send, close);
        deliveries.put(connectionId, connection);
        user.lastSeen = now();
        if (switchingIdentity) {
            user.id = accountUserId == null ? user.guestId : accountUserId;
            user.accountUserId = accountUserId;
            user.username = accountUserId == null ? null : username;
            user.passwordHash = null;
            user.name = accountUserId == null ? "Người chơi" : nonBlank(accountName, username);
        } else if (accountUserId != null) {
            user.username = username;
            user.name = nonBlank(accountName, username);
        }
        history.rememberUser(user);
        enqueue(connection, map("type", "welcome", "id", user.id, "name", user.name, "token", user.token, "serverTime", now(),
                "profileToken", null, "profileId", user.id,
                "boardSize", GameRules.SIZE));
        Room room = rooms.get(user.roomId);
        if (room != null) {
            if (!room.bot && "player".equals(user.role) && "playing".equals(room.status)
                    && room.remaining != null && room.players.stream().allMatch(User::online)) {
                startTurnTimer(room, room.remaining);
            }
            if (!room.bot && !room.isPrivate && "waiting".equals(room.status)
                    && room.players.size() == 1 && room.players.getFirst().id.equals(user.id)) {
                pairPublicRoomOrEnqueue(room, user);
                stats(user);
                return new Connected(user, connectionId);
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

    private void send(User user, Object payload) {
        JsonNode snapshot = WIRE_JSON.valueToTree(payload);
        for (String connectionId : user.connections.keySet()) {
            OutboundConnection connection = deliveries.get(connectionId);
            connection.enqueue(snapshot);
            outbound.get().add(connection);
        }
    }

    private void enqueue(OutboundConnection connection, Object payload) {
        connection.enqueue(WIRE_JSON.valueToTree(payload));
        outbound.get().add(connection);
    }

    private void error(User user, String message) {
        send(user, map("type", "error", "message", message));
    }

    private void stats(User user) {
        send(user, map("type", "stats", "history", personalHistory(user), "leaderboard", history.leaderboard()));
    }

    private List<Map<String, Object>> personalHistory(User user) {
        return user.accountUserId == null ? List.of() : history.personal(user.accountUserId);
    }

    private void allStats() {
        List<Map<String, Object>> leaderboard = history.leaderboard();
        for (User user : users())
            if (user.online())
                send(user, map("type", "stats", "history", personalHistory(user), "leaderboard", leaderboard));
    }

    private void broadcast(Room room) {
        Map<String, Object> payload = map("type", "room", "room", RoomViewFactory.snapshot(room, now()));
        for (User player : room.players)
            send(player, payload);
        for (User spectator : room.spectators)
            send(spectator, payload);
    }

    private void lobby() {
        List<Map<String, Object>> list = rooms.values().stream()
                .filter(r -> !r.bot)
                .filter(r -> !r.players.isEmpty())
                .filter(r -> !"finished".equals(r.status))
                .filter(r -> !"waiting".equals(r.status) || r.players.stream().allMatch(User::online))
                .map(RoomViewFactory::lobbyRoom).toList();
        long online = users().stream().filter(User::online).count();
        Map<String, Double> allScores = history.allScores();
        List<Map<String, Object>> onlineUsers = users().stream()
                .filter(User::online)
                .map(u -> {
                    String status = "idle";
                    if (u.roomId != null) {
                        Room r = rooms.get(u.roomId);
                        if (r != null && !r.bot) {
                            status = "playing".equals(r.status) ? "playing" : "waiting";
                        }
                    } else if (queue.contains(u)) {
                        status = "matching";
                    }
                    String pid = u.accountUserId;
                    double score = (pid != null && allScores.containsKey(pid)) ? allScores.get(pid) : 0.0;
                    return map("id", u.id, "name", u.name, "status", status,
                            "profileId", pid, "score", score);
                }).toList();
        Map<String, Object> payload = map("type", "lobby", "rooms", list, "online", online,
                "matching", queue.size(), "users", onlineUsers);
        for (User user : users())
            send(user, payload);
    }

    private List<User> users() {
        return new ArrayList<>(new LinkedHashSet<>(sessions.values()));
    }

    private void consumeTurnTime(Room room) {
        if (room.bot || room.turnStartedAt == null) return;
        long elapsed = Math.max(0, now() - room.turnStartedAt);
        if ("X".equals(room.turn)) {
            room.totalRemainingX = Math.max(0, room.totalRemainingX - elapsed);
        } else {
            room.totalRemainingO = Math.max(0, room.totalRemainingO - elapsed);
        }
        room.turnStartedAt = null;
    }

    private void startTurnTimer(Room room, long turnLimitMs) {
        if (room.bot) {
            room.deadline = null;
            room.turnStartedAt = null;
            room.remaining = null;
            return;
        }
        long totalLeft = "X".equals(room.turn) ? room.totalRemainingX : room.totalRemainingO;
        long startedAt = now();
        room.turnStartedAt = startedAt;
        room.deadline = startedAt + Math.min(turnLimitMs, totalLeft);
        room.remaining = null;
    }

    private void reset(Room room) {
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

    private Match finish(Room room, String winner, String reason, List<Integer> line) {
        consumeTurnTime(room);
        List<Map<String, Object>> players = new ArrayList<>(room.players.stream()
                .map(p -> map("id", p.id, "name", p.name, "online", p.online())).toList());
        if (room.bot) {
            players.add(map("id", "bot", "name", "Caro Bot", "online", true));
        }
        room.finalPlayers = players;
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
            String winnerUserId = winner == null ? null : "bot".equals(winner) ? "bot"
                    : room.players.stream().filter(player -> player.id.equals(winner))
                            .map(player -> player.accountUserId).findFirst().orElse(null);
            return new Match(room.round, room.id, matchPlayers, winnerUserId, reason,
                    List.copyOf(room.moves), now());
        }
        return null;
    }

    private void persistFinishedMatch(Match match) {
        if (match == null) return;
        Runnable task = () -> {
            try {
                history.record(match);
                broadcastUpdatedStats();
            } catch (RuntimeException e) {
                log.error("Không thể lưu trận hoặc cập nhật thống kê cho ván {}.", match.id, e);
            }
        };
        completedMatches.get().add(task);
    }

    private void broadcastUpdatedStats() {
        List<StatsRecipient> recipients;
        synchronized (this) {
            recipients = users().stream().filter(User::online)
                    .map(user -> new StatsRecipient(user.accountUserId,
                            user.connections.keySet().stream().map(deliveries::get).toList()))
                    .toList();
        }
        List<Map<String, Object>> leaderboard = history.leaderboard();
        for (StatsRecipient recipient : recipients) {
            List<Map<String, Object>> userHistory = recipient.userId() == null
                    ? List.of()
                    : history.personal(recipient.userId());
            Object payload = map("type", "stats", "history", userHistory, "leaderboard", leaderboard);
            withStateLock(() -> {
                for (OutboundConnection connection : recipient.connections()) enqueue(connection, payload);
                return null;
            });
        }
    }

    private boolean inPvpRoom(User user) {
        Room room = rooms.get(user.roomId);
        return room != null && !room.bot;
    }

    private void clearBotRoom(User user) {
        Room room = rooms.get(user.roomId);
        if (room != null && room.bot) {
            rooms.remove(room.id);
            user.roomId = null;
            user.role = null;
        }
    }

    private Room createRoom(User user) {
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
        user.role = "player";
        return room;
    }

    private boolean isPublicWaitingHost(User candidate) {
        if (candidate.roomId == null)
            return true;
        Room room = rooms.get(candidate.roomId);
        return room != null && !room.bot && !room.isPrivate && "waiting".equals(room.status)
                && room.players.size() == 1 && room.players.getFirst().id.equals(candidate.id);
    }

    private User findQueueOpponent(User user) {
        User standalone = queue.findOpponent(user, candidate -> candidate.roomId == null);
        if (standalone != null)
            return standalone;
        return queue.findOpponent(user, this::isPublicWaitingHost);
    }

    private void pairPublicRoomOrEnqueue(Room room, User host) {
        User opponent = findQueueOpponent(host);
        if (opponent != null) {
            queue.remove(opponent);
            queue.remove(host);
            send(opponent, map("type", "matchmaking", "waiting", false));
            send(host, map("type", "matchmaking", "waiting", false));
            if (opponent.roomId != null) {
                Room opponentRoom = rooms.remove(opponent.roomId);
                if (opponentRoom != null) {
                    for (User spectator : opponentRoom.spectators) {
                        spectator.roomId = room.id;
                        room.spectators.add(spectator);
                    }
                    opponentRoom.spectators.clear();
                }
            }
            joinRoom(opponent, room);
            broadcast(room);
            lobby();
            return;
        }
        queue.add(host);
        send(host, map("type", "matchmaking", "waiting", true));
        broadcast(room);
        lobby();
    }

    private void joinRoom(User user, Room room) {
        room.players.add(user);
        user.roomId = room.id;
        user.role = "player";
        reset(room);
        if (room.players.stream().anyMatch(p -> !p.online())) {
            room.remaining = TURN_MS;
            room.deadline = null;
            room.turnStartedAt = null;
        }
    }

    private void leave(User user) {
        if (queue.remove(user))
            send(user, map("type", "matchmaking", "waiting", false));
        Room room = rooms.get(user.roomId);
        user.roomId = null;
        String role = user.role;
        user.role = null;
        send(user, map("type", "left"));
        if (room == null) {
            lobby();
            return;
        }
        if ("spectator".equals(role)) {
            room.spectators.remove(user);
            if (room.players.isEmpty() && room.spectators.isEmpty())
                rooms.remove(room.id);
            else
                broadcast(room);
            lobby();
            return;
        }
        if ("playing".equals(room.status) && !room.bot) {
            String other = room.players.stream().filter(p -> !p.id.equals(user.id)).findFirst().map(p -> p.id)
                    .orElse(null);
            Match completedMatch = finish(room, other, "leave", List.of());
            broadcast(room);
            persistFinishedMatch(completedMatch);
        }
        room.players.remove(user);
        if (room.players.isEmpty()) {
            for (User spectator : room.spectators) {
                spectator.roomId = null;
                spectator.role = null;
                send(spectator, map("type", "left"));
            }
            room.spectators.clear();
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

    private static String string(JsonNode data, String field) {
        JsonNode node = data.path(field);
        return node.isTextual() ? node.asText() : "";
    }

    private static String name(JsonNode data) {
        String value = string(data, "name").trim();
        return value.length() > 24 ? value.substring(0, 24) : value;
    }

    public void handle(User user, JsonNode data) {
        withStateLock(() -> { handleLocked(user, data); return null; });
    }

    private void handleLocked(User user, JsonNode data) {
        if (data == null || !data.isObject() || !data.path("type").isTextual()) {
            error(user, "Yêu cầu không hợp lệ.");
            return;
        }
        user.lastSeen = now();
        String type = string(data, "type");
        if (user.accountUserId == null
                && (ACCOUNT_REQUIRED_COMMANDS.contains(type) || inPvpRoom(user) && !"leave".equals(type))) {
            error(user, "Vui lòng đăng nhập để sử dụng các chức năng online.");
            return;
        }
        if (type.equals("stats")) {
            stats(user);
            return;
        }
        if (type.equals("rename")) {
            String newName = name(data);
            if (newName.isEmpty()) {
                error(user, "Tên không hợp lệ.");
                return;
            }
            user.name = newName;
            history.renameUser(user.accountUserId, newName);
            if (user.roomId != null) {
                Room r = rooms.get(user.roomId);
                if (r != null)
                    broadcast(r);
            }
            send(user, map("type", "renamed", "name", newName));
            lobby();
            allStats();
            return;
        }
        if (type.equals("practice")) {
            if (inPvpRoom(user)) {
                error(user, "Hãy rời phòng hiện tại trước.");
                return;
            }
            if (queue.remove(user)) {
                send(user, map("type", "matchmaking", "waiting", false));
            }
            String newName = name(data);
            if (!newName.isEmpty()) {
                user.name = newName;
                if (user.accountUserId != null) history.renameUser(user.accountUserId, newName);
            }
            Room existing = rooms.get(user.roomId);
            if (existing != null && existing.bot) {
                reset(existing);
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
            reset(room);
            broadcast(room);
            lobby();
            return;
        }
        if (type.equals("invite")) {
            String targetId = string(data, "targetUserId");
            User target = users().stream().filter(u -> u.online() && u.id.equals(targetId)).findFirst()
                    .orElse(null);
            if (target == null) {
                error(user, "Không tìm thấy người chơi này.");
                return;
            }
            if (target.id.equals(user.id)) {
                error(user, "Không thể tự mời bản thân.");
                return;
            }
            if (inPvpRoom(target) || queue.contains(target)) {
                error(user, "Người chơi này đang bận.");
                return;
            }
            if (inPvpRoom(user) || queue.contains(user)) {
                error(user, "Bạn đang trong phòng hoặc đang tìm trận.");
                return;
            }
            String invName = name(data);
            if (!invName.isEmpty()) {
                user.name = invName;
                history.renameUser(user.accountUserId, invName);
            }

            Invitation inv = new Invitation();
            inv.from = user;
            inv.to = target;
            inv.expiresAt = now() + 60_000;
            invitations.put(inv.id, inv);

            send(target, map("type", "invitation", "id", inv.id, "fromId", user.id, "fromName", user.name, "name",
                    user.name, "expiresAt", inv.expiresAt));
            send(user, map("type", "notice", "message", "Đã gửi lời mời đến " + target.name + "."));
            return;
        }
        if (type.equals("inviteResponse")) {
            String invId = string(data, "invitationId");
            boolean accept = data.path("accept").asBoolean(false);
            Invitation inv = invitations.remove(invId);
            if (inv == null || now() > inv.expiresAt) {
                error(user, "Lời mời đã hết hạn hoặc không tồn tại.");
                return;
            }
            if (!inv.to.id.equals(user.id)) {
                error(user, "Bạn không phải là người nhận lời mời này.");
                return;
            }
            if (!accept) {
                send(inv.from, map("type", "notice", "message", user.name + " đã từ chối lời mời thách đấu."));
                return;
            }
            if (!inv.from.online()) {
                error(user, "Người mời đã ngoại tuyến.");
                return;
            }
            if (inPvpRoom(inv.from) || inPvpRoom(user)) {
                error(user, "Một trong hai người đang bận.");
                return;
            }
            clearBotRoom(inv.from);
            clearBotRoom(user);

            // Người thách đấu nhận O (đi sau), người bị thách đấu nhận X (đi trước)
            Room room = createRoom(user);
            if (room == null) {
                error(user, "Đã đạt giới hạn 100 phòng.");
                return;
            }
            joinRoom(inv.from, room);
            broadcast(room);
            lobby();
            return;
        }
        if (type.equals("cancelMatch")) {
            queue.remove(user);
            send(user, map("type", "matchmaking", "waiting", false));
            Room room = rooms.get(user.roomId);
            if (room != null && !room.bot && !room.isPrivate && "waiting".equals(room.status)) {
                room.isPrivate = true;
                broadcast(room);
            }
            lobby();
            return;
        }
        if (type.equals("match")) {
            if (inPvpRoom(user)) {
                error(user, "Hãy rời phòng hiện tại trước.");
                return;
            }
            clearBotRoom(user);
            String name = name(data);
            if (name.isEmpty())
                name = user.name;
            if (name.isEmpty()) {
                error(user, "Bạn hãy nhập tên trước khi tìm trận.");
                return;
            }
            user.name = name;
            history.renameUser(user.accountUserId, name);
            if (queue.contains(user))
                return;
            User opponent = findQueueOpponent(user);
            if (opponent != null) {
                Room room;
                if (opponent.roomId != null) {
                    room = rooms.get(opponent.roomId);
                    if (room == null) {
                        queue.remove(opponent);
                        send(opponent, map("type", "matchmaking", "waiting", false));
                        room = createRoom(opponent);
                    }
                } else {
                    room = createRoom(opponent);
                }
                if (room == null) {
                    error(user, "Đã đạt giới hạn 100 phòng.");
                    return;
                }
                room.isPrivate = false;
                queue.remove(opponent);
                send(opponent, map("type", "matchmaking", "waiting", false));
                send(user, map("type", "matchmaking", "waiting", false));
                joinRoom(user, room);
                broadcast(room);
                lobby();
            } else {
                queue.add(user);
                send(user, map("type", "matchmaking", "waiting", true));
                lobby();
            }
            return;
        }
        if (type.equals("spectate")) {
            if (inPvpRoom(user) || queue.contains(user)) {
                error(user, "Hãy rời phòng hoặc hủy tìm trận trước.");
                return;
            }
            Room room = rooms.get(string(data, "roomId").trim().toUpperCase());
            if (room == null || room.bot || room.players.isEmpty()) {
                error(user, "Không tìm thấy phòng để xem.");
                return;
            }
            if ("finished".equals(room.status)) {
                error(user, "Ván đấu đã kết thúc và không còn phát trực tiếp.");
                return;
            }
            clearBotRoom(user);
            user.roomId = room.id;
            user.role = "spectator";
            room.spectators.add(user);
            broadcast(room);
            lobby();
            return;
        }
        if (type.equals("create") || type.equals("join")) {
            if (inPvpRoom(user) || queue.contains(user)) {
                error(user, "Hãy rời phòng hoặc hủy tìm trận trước.");
                return;
            }
            String name = name(data);
            if (name.isEmpty())
                name = user.name;
            if (name.isEmpty()) {
                error(user, "Bạn hãy nhập tên trước khi vào phòng.");
                return;
            }
            user.name = name;
            history.renameUser(user.accountUserId, name);
            Room room;
            if (type.equals("create")) {
                clearBotRoom(user);
                room = createRoom(user);
                if (room == null) {
                    error(user, "Đã đạt giới hạn 100 phòng.");
                    return;
                }
                room.isPrivate = !data.has("isPrivate") || data.path("isPrivate").asBoolean(true);
                if (!room.isPrivate) {
                    pairPublicRoomOrEnqueue(room, user);
                    return;
                }
            } else {
                room = rooms.get(string(data, "roomId").trim().toUpperCase());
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
                User host = room.players.getFirst();
                if (queue.remove(host)) {
                    send(host, map("type", "matchmaking", "waiting", false));
                }
                clearBotRoom(user);
                joinRoom(user, room);
            }
            broadcast(room);
            lobby();
            return;
        }
        if (type.equals("leave")) {
            leave(user);
            return;
        }
        Room room = rooms.get(user.roomId);
        if (room == null) {
            error(user, "Bạn chưa ở trong phòng chơi.");
            return;
        }
        if (!"player".equals(user.role)) {
            error(user, "Khán giả chỉ có thể theo dõi ván đấu.");
            return;
        }
        if (type.equals("roomVisibility")) {
            if (room.bot || !"waiting".equals(room.status) || room.players.size() != 1
                    || !room.players.getFirst().id.equals(user.id)) {
                error(user, "Chỉ chủ phòng đang chờ mới có thể đổi chế độ phòng.");
                return;
            }
            boolean nextPrivate = data.path("isPrivate").asBoolean(true);
            if (room.isPrivate == nextPrivate) {
                broadcast(room);
                return;
            }
            room.isPrivate = nextPrivate;
            if (nextPrivate) {
                if (queue.remove(user)) {
                    send(user, map("type", "matchmaking", "waiting", false));
                }
                broadcast(room);
                lobby();
            } else {
                pairPublicRoomOrEnqueue(room, user);
            }
            return;
        }
        if (type.equals("move")) {
            if (!"playing".equals(room.status)) {
                error(user, "Ván đấu chưa bắt đầu hoặc đã kết thúc.");
                return;
            }
            if (room.players.stream().anyMatch(p -> !p.online())) {
                error(user, "Đang đợi đối thủ kết nối lại.");
                return;
            }
            if (room.deadline != null && now() >= room.deadline) {
                tick();
                return;
            }
            String symbol = room.players.getFirst().id.equals(user.id) ? "X" : "O";
            if (!room.turn.equals(symbol)) {
                error(user, "Chưa đến lượt của bạn.");
                return;
            }
            JsonNode indexNode = data.path("index");
            int index = indexNode.isIntegralNumber() ? indexNode.asInt(-1) : -1;
            if (index < 0 || index >= GameRules.CELL_COUNT || room.board.get(index) != null) {
                error(user, "Ô cờ không hợp lệ.");
                return;
            }
            String cancelledDrawRequester = room.drawOfferedBy;
            room.drawOfferedBy = null;
            room.board.set(index, symbol);
            room.moves.add(new MatchMove(room.moves.size() + 1, index));
            Match completedMatch = null;
            List<Integer> line = GameRules.winningLine(room.board, index, symbol);
            if (!line.isEmpty())
                completedMatch = finish(room, user.id, "five", line);
            else if (room.moves.size() == GameRules.CELL_COUNT)
                completedMatch = finish(room, null, "draw", List.of());
            else if (room.bot) {
                room.turn = "O";
                room.botMoveAt = now() + BOT_MOVE_DELAY_MS;
            } else {
                consumeTurnTime(room);
                room.turn = symbol.equals("X") ? "O" : "X";
                startTurnTimer(room, TURN_MS);
            }
            broadcast(room);
            persistFinishedMatch(completedMatch);
            if ("finished".equals(room.status) && !room.bot)
                lobby();
            if (cancelledDrawRequester != null) {
                room.players.stream().filter(p -> p.id.equals(cancelledDrawRequester)).findFirst()
                        .ifPresent(p -> send(p, map("type", "notice", "message",
                                cancelledDrawRequester.equals(user.id)
                                        ? "Đề nghị hòa đã được hủy vì bạn tiếp tục đi cờ."
                                        : user.name + " đã từ chối đề nghị hòa bằng cách tiếp tục đi cờ.")));
            }
        } else if (type.equals("undo")) {
            if (!room.bot) {
                error(user, "Chỉ hỗ trợ đi lại khi đấu với máy.");
                return;
            }
            if (!"playing".equals(room.status) || room.moves.isEmpty())
                return;
            int removeCount = room.moves.getLast().step() % 2 == 0 && room.moves.size() >= 2 ? 2 : 1;
            for (int i = 0; i < removeCount; i++) {
                room.moves.removeLast();
            }
            room.board = GameRules.emptyBoard();
            for (MatchMove move : room.moves) {
                room.board.set(move.index(), move.step() % 2 == 1 ? "X" : "O");
            }
            room.turn = "X";
            room.botMoveAt = null;
            broadcast(room);
        } else if (type.equals("chat")) {
            String content = string(data, "text").trim();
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
        } else if (type.equals("drawOffer")) {
            if (room.bot) {
                error(user, "Không thể xin hòa khi đấu với máy.");
                return;
            }
            if (!"playing".equals(room.status)) {
                error(user, "Ván đấu chưa bắt đầu hoặc đã kết thúc.");
                return;
            }
            if (room.players.size() < 2) {
                error(user, "Chưa có đối thủ để gửi đề nghị hòa.");
                return;
            }
            if (room.players.stream().anyMatch(p -> !p.online())) {
                error(user, "Không thể xin hòa khi đối thủ đang mất kết nối.");
                return;
            }
            if (room.drawOfferedBy != null) {
                error(user, room.drawOfferedBy.equals(user.id)
                        ? "Bạn đã gửi đề nghị hòa rồi."
                        : "Đối thủ đang đề nghị hòa. Hãy đồng ý hoặc từ chối đề nghị đó.");
                return;
            }
            if (user.lastDrawOffer >= 0 && now() - user.lastDrawOffer < DRAW_OFFER_COOLDOWN_MS) {
                error(user, "Bạn vừa gửi đề nghị hòa. Vui lòng chờ một lúc trước khi gửi lại.");
                return;
            }
            user.lastDrawOffer = now();
            room.drawOfferedBy = user.id;
            broadcast(room);
            room.players.stream().filter(p -> !p.id.equals(user.id)).findFirst()
                    .ifPresent(p -> send(p, map("type", "drawOfferReceived", "fromName", user.name)));
            send(user, map("type", "notice", "message", "Đã gửi đề nghị hòa đến đối thủ."));
        } else if (type.equals("drawResponse")) {
            if (!"playing".equals(room.status))
                return;
            boolean accept = data.path("accept").asBoolean(false);
            if (room.drawOfferedBy == null || room.drawOfferedBy.equals(user.id))
                return;
            if (accept) {
                room.drawOfferedBy = null;
                Match completedMatch = finish(room, null, "agreement", List.of());
                broadcast(room);
                persistFinishedMatch(completedMatch);
                lobby();
            } else {
                String requester = room.drawOfferedBy;
                room.drawOfferedBy = null;
                broadcast(room);
                room.players.stream().filter(p -> p.id.equals(requester)).findFirst()
                        .ifPresent(
                                p -> send(p, map("type", "notice", "message", user.name + " đã từ chối đề nghị hòa.")));
                return;
            }
        } else if (type.equals("resign")) {
            if (!"playing".equals(room.status))
                return;
            String other = room.bot ? "bot"
                    : room.players.stream().filter(p -> !p.id.equals(user.id)).findFirst().map(p -> p.id)
                            .orElse(null);
            Match completedMatch = finish(room, other, "resign", List.of());
            broadcast(room);
            persistFinishedMatch(completedMatch);
            if (!room.bot)
                lobby();
        } else if (type.equals("rematchDecline")) {
            if (!"finished".equals(room.status))
                return;
            if (room.rematch.size() != 1 || room.rematch.contains(user.id)) {
                error(user, "Không có lời mời chơi lại nào cần phản hồi.");
                return;
            }
            String requesterId = room.rematch.iterator().next();
            room.rematch.clear();
            broadcast(room);
            room.players.stream().filter(player -> player.id.equals(requesterId)).findFirst()
                    .ifPresent(player -> send(player,
                            map("type", "notice", "message", user.name + " đã từ chối lời mời chơi lại.")));
        } else if (type.equals("rematch")) {
            if (!"finished".equals(room.status))
                return;
            if (room.bot) {
                reset(room);
                broadcast(room);
                return;
            }
            if (room.players.size() < 2) {
                error(user, "Đối thủ đã rời phòng. Hãy tạo phòng mới.");
                return;
            }
            room.rematch.add(user.id);
            if (room.rematch.size() == 2 && room.players.stream().allMatch(User::online)) {
                Collections.reverse(room.players);
                reset(room);
            }
            broadcast(room);
            if ("playing".equals(room.status))
                lobby();
        }
    }

    public void disconnect(User user, String connectionId) {
        withStateLock(() -> { disconnectLocked(user, connectionId); return null; });
    }

    private void disconnectLocked(User user, String connectionId) {
        if (user.connections.remove(connectionId) == null) return;
        OutboundConnection connection = deliveries.remove(connectionId);
        if (connection != null) connection.discard();
        user.lastSeen = now();
        if (user.online())
            return;
        queue.remove(user);
        invitations.values().removeIf(inv -> inv.from.id.equals(user.id) || inv.to.id.equals(user.id));
        Room room = rooms.get(user.roomId);
        if (room != null) {
            if (!room.bot && "player".equals(user.role) && "playing".equals(room.status)
                    && room.remaining == null && room.deadline != null) {
                long remainingTurn = Math.max(0, room.deadline - now());
                consumeTurnTime(room);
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
        invitations.values().removeIf(inv -> now() > inv.expiresAt);
        for (User user : users()) {
            if (!user.online() && now() - user.lastSeen >= RECONNECT_MS && user.roomId != null)
                leave(user);
            if (!user.online() && user.roomId == null && now() - user.lastSeen > 600_000) {
                sessions.values().removeIf(value -> value == user);
                if (user.accountUserId != null)
                    accountUsers.remove(user.accountUserId, user);
            }
        }
        for (Room room : new ArrayList<>(rooms.values())) {
            if (room.bot && "playing".equals(room.status) && "O".equals(room.turn)
                    && room.botMoveAt != null && now() >= room.botMoveAt) {
                room.botMoveAt = null;
                Match completedMatch = null;
                int botIndex = GameRules.chooseBotMove(room.board, "O");
                if (botIndex >= 0 && botIndex < GameRules.CELL_COUNT && room.board.get(botIndex) == null) {
                    room.board.set(botIndex, "O");
                    room.moves.add(new MatchMove(room.moves.size() + 1, botIndex));
                    List<Integer> line = GameRules.winningLine(room.board, botIndex, "O");
                    if (!line.isEmpty())
                        completedMatch = finish(room, "bot", "five", line);
                    else if (room.moves.size() == GameRules.CELL_COUNT)
                        completedMatch = finish(room, null, "draw", List.of());
                    else
                        room.turn = "X";
                }
                broadcast(room);
                persistFinishedMatch(completedMatch);
                continue;
            }
            if (!room.bot && "playing".equals(room.status) && room.remaining == null && room.deadline != null
                    && now() >= room.deadline) {
                Match completedMatch;
                if (room.moves.isEmpty()) {
                    completedMatch = finish(room, null, "timeout", List.of());
                } else {
                    int loser = room.turn.equals("X") ? 0 : 1;
                    completedMatch = finish(room, room.players.get(1 - loser).id, "timeout", List.of());
                }
                broadcast(room);
                persistFinishedMatch(completedMatch);
                lobby();
            }
        }
    }
}
