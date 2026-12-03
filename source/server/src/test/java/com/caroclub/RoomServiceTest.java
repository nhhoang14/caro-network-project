package com.caroclub;

import static org.junit.jupiter.api.Assertions.*;

import com.caroclub.model.Match;
import com.caroclub.model.User;
import com.caroclub.repository.HistoryStore;
import com.caroclub.service.RoomService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class RoomServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private final FakeHistory history = new FakeHistory();
    private final AtomicLong clock = new AtomicLong(1_000);
    // Direct delivery keeps ordinary state tests deterministic; production uses asynchronous delivery.
    private final RoomService service = new RoomService(history, clock::get, Runnable::run);
    private final Map<String, String> accountIds = new HashMap<>();

    private Client connect(String token) {
        String accountId = token == null ? null : accountIds.get(token);
        if (accountId == null) accountId = UUID.randomUUID().toString();
        return connectAccount(token, accountId);
    }
    private Client connectGuest(String token) {
        Client client = new Client();
        RoomService.Connected connection = service.connect(token, client.events::add, () -> {}, null);
        client.user = connection.user(); client.connectionId = connection.connectionId();
        return client;
    }
    private Client connectAccount(String token, String accountId) {
        Client client = new Client();
        RoomService.Connected connection = service.connect(token, client.events::add, () -> {}, null,
                accountId, "test_user", "Người chơi");
        client.user = connection.user(); client.connectionId = connection.connectionId();
        accountIds.put(connection.user().token, accountId);
        return client;
    }
    private void send(Client client, String payload) throws Exception {
        service.handle(client.user, json.readTree(payload));
    }
    private JsonNode latest(Client client, String type) {
        for (int i = client.events.size() - 1; i >= 0; i--) {
            JsonNode node = json.valueToTree(client.events.get(i));
            if (type.equals(node.path("type").asText())) return node;
        }
        fail("No event: " + type);
        return null;
    }
    private int eventIndex(Client client, String type, String roomStatus) {
        for (int i = 0; i < client.events.size(); i++) {
            JsonNode node = json.valueToTree(client.events.get(i));
            if (type.equals(node.path("type").asText())
                    && (roomStatus == null || roomStatus.equals(node.path("room").path("status").asText())))
                return i;
        }
        return -1;
    }
    private static class Client {
        User user; String connectionId;
        List<Object> events = new ArrayList<>();
    }
    private static class FakeHistory implements HistoryStore {
        Map<String, User> users = new HashMap<>();
        List<Match> matches = new ArrayList<>();
        @Override public void rememberUser(User user) { users.put(user.id, user); }
        @Override public void renameUser(String userId, String name) {
            User user = users.get(userId);
            if (user != null) user.name = name;
        }
        @Override public void record(Match match) { matches.add(match); }
        @Override public List<Map<String, Object>> personal(String id) {
            return matches.stream().filter(m -> m.players.stream()
                    .anyMatch(player -> !player.bot && id.equals(player.id)))
                    .map(m -> Map.<String, Object>of("id", m.id)).toList();
        }
        @Override public List<Map<String, Object>> leaderboard() { return List.of(); }
    }

    @Test void extraConnectionDoesNotExtendAnActiveTurn() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"roomId\":\"" + room + "\"}");
        long deadline = latest(o, "room").path("room").path("deadline").asLong();
        clock.addAndGet(14_000);
        Client extra = connect(x.user.token);
        assertEquals(deadline, latest(extra, "room").path("room").path("deadline").asLong());
        service.disconnect(x.user, x.connectionId);
        assertEquals(deadline, latest(o, "room").path("room").path("deadline").asLong());
    }

    @Test void reconnectResumesOnlyTheRemainingTime() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"roomId\":\"" + room + "\"}");
        clock.addAndGet(4_000);
        service.disconnect(x.user, x.connectionId);
        clock.addAndGet(20_000);
        Client resumed = connect(x.user.token);
        assertEquals(clock.get() + RoomService.TURN_MS - 4_000, latest(resumed, "room").path("room").path("deadline").asLong());
        assertEquals(RoomService.PLAYER_TOTAL_MS - 4_000,
                latest(resumed, "room").path("room").path("totalRemainingX").asLong());
        assertEquals(RoomService.PLAYER_TOTAL_MS,
                latest(resumed, "room").path("room").path("totalRemainingO").asLong());
    }

    @Test void reconnectAtExpiryLosesTheSeatEvenBeforeTick() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"roomId\":\"" + room + "\"}");
        service.disconnect(x.user, x.connectionId);
        clock.addAndGet(RoomService.RECONNECT_MS);
        Client resumed = connect(x.user.token);
        assertNull(resumed.user.roomId);
        assertEquals("finished", latest(o, "room").path("room").path("status").asText());
        assertEquals(o.user.id, latest(o, "room").path("room").path("winner").asText());
        service.tick();
        assertEquals(1, history.matches.size());
    }

    @Test void slowTransportDoesNotBlockOtherClientsOrTimerAndSnapshotsStayStable() throws Exception {
        RoomService async = new RoomService(history, clock::get);
        CountDownLatch blocked = new CountDownLatch(1), release = new CountDownLatch(1);
        BlockingQueue<JsonNode> slowRooms = new LinkedBlockingQueue<>(), fastEvents = new LinkedBlockingQueue<>();
        try {
            var slow = async.connect(null, payload -> {
                JsonNode event = json.valueToTree(payload);
                if ("room".equals(event.path("type").asText())) {
                    blocked.countDown();
                    try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    slowRooms.add(event);
                }
            }, () -> {}, null, "slow-account", "slow_user", "Slow");
            async.handle(slow.user(), json.readTree("{\"type\":\"create\"}"));
            assertTrue(blocked.await(3, TimeUnit.SECONDS));
            var fast = async.connect(null, payload -> fastEvents.add(json.valueToTree(payload)), () -> {}, null,
                    "fast-account", "fast_user", "Fast");
            String roomId = slow.user().roomId;
            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
                async.handle(fast.user(), json.readTree("{\"type\":\"join\",\"roomId\":\"" + roomId + "\"}"));
                clock.addAndGet(RoomService.TURN_MS + 1);
                async.tick();
            });
            JsonNode finished = null;
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (System.nanoTime() < until) {
                JsonNode event = fastEvents.poll(100, TimeUnit.MILLISECONDS);
                if (event != null && "finished".equals(event.path("room").path("status").asText())) {
                    finished = event; break;
                }
            }
            assertNotNull(finished, "Fast client must receive timeout while the other sender is blocked");
            release.countDown();
            JsonNode original = slowRooms.poll(3, TimeUnit.SECONDS);
            assertNotNull(original);
            assertEquals("waiting", original.path("room").path("status").asText());
            assertEquals(1, original.path("room").path("players").size());
        } finally {
            release.countDown();
            async.destroy();
        }
    }

    @Test void finishedGamePersistsMovesAndSendsReplayHistory() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");
        for (int i = 0; i < 4; i++) {
            send(x, "{\"type\":\"move\",\"index\":" + (100 + i) + "}");
            send(o, "{\"type\":\"move\",\"index\":" + (130 + i) + "}");
        }
        send(x, "{\"type\":\"move\",\"index\":104}");
        JsonNode finished = latest(x, "room").path("room");
        assertEquals("finished", finished.path("status").asText());
        assertEquals("five", finished.path("reason").asText());
        assertEquals(5, finished.path("line").size());
        assertEquals(1, finished.path("moves").get(0).path("step").asInt());
        assertEquals(100, finished.path("moves").get(0).path("index").asInt());
        assertTrue(finished.path("moves").get(0).path("symbol").isMissingNode());
        assertEquals(1, history.matches.size());
        assertEquals(9, history.matches.getFirst().moves.size());
        assertEquals(1, history.matches.getFirst().moves.getFirst().step());
        assertEquals(100, history.matches.getFirst().moves.getFirst().index());
        assertEquals(9, history.matches.getFirst().moves.getLast().step());
        assertEquals(1, latest(x, "stats").path("history").size());
    }

    @Test void spectatorCannotPlayAndMatchmakingPairsPlayers() throws Exception {
        Client x = connect(null), o = connect(null), spectator = connect(null);
        send(x, "{\"type\":\"match\",\"name\":\"An\"}");
        assertTrue(latest(x, "matchmaking").path("waiting").asBoolean());
        send(o, "{\"type\":\"match\",\"name\":\"Binh\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        assertEquals("playing", latest(o, "room").path("room").path("status").asText());
        send(spectator, "{\"type\":\"spectate\",\"roomId\":\"" + room + "\"}");
        assertEquals(1, latest(spectator, "room").path("room").path("spectators").asInt());
        send(spectator, "{\"type\":\"move\",\"index\":0}");
        assertEquals("error", latest(spectator, "error").path("type").asText());
        assertEquals(0, latest(x, "room").path("room").path("moves").size());
    }

    @Test void reconnectPreservesSessionAndRoom() throws Exception {
        Client x = connect(null), o = connect(null);
        String token = latest(x, "welcome").path("token").asText();
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");
        service.disconnect(x.user, x.connectionId);
        assertTrue(latest(o, "room").path("room").path("deadline").isNull());
        Client rejoined = connect(token);
        assertEquals(latest(x, "welcome").path("id").asText(), latest(rejoined, "welcome").path("id").asText());
        assertEquals(room, latest(rejoined, "room").path("room").path("id").asText());
        assertTrue(latest(o, "room").path("room").path("remaining").isNull());
    }

    @Test void authenticatedSocketUsesAccountProfileAndLogoutRestoresGuestProfile() {
        Client guest = connectGuest(null);
        String sessionToken = latest(guest, "welcome").path("token").asText();
        String guestToken = latest(guest, "welcome").path("profileToken").asText(null);
        String guestId = latest(guest, "welcome").path("profileId").asText();
        String accountId = UUID.randomUUID().toString();
        Client authenticated = new Client();
        service.connect(sessionToken, authenticated.events::add, () -> {}, guestToken, accountId, "test_user", "Test");
        assertEquals(accountId, latest(authenticated, "welcome").path("profileId").asText());
        Client afterLogout = new Client();
        service.connect(sessionToken, afterLogout.events::add, () -> {}, guestToken, null);
        assertEquals(guestId, latest(afterLogout, "welcome").path("profileId").asText());
    }

    @Test void authenticatedConnectionsShareOnePlayerAndReceiveRoomState() throws Exception {
        String accountId = UUID.randomUUID().toString();
        Client laptop = new Client();
        Client phone = new Client();
        RoomService.Connected laptopConnection = service.connect("laptop-token", laptop.events::add, () -> {}, null,
                accountId, "test_user", "Test");
        RoomService.Connected phoneConnection = service.connect("phone-token", phone.events::add, () -> {}, null,
                accountId, "test_user", "Test");
        laptop.user = laptopConnection.user();
        laptop.connectionId = laptopConnection.connectionId();
        phone.user = phoneConnection.user();
        phone.connectionId = phoneConnection.connectionId();

        assertSame(laptop.user, phone.user);
        send(laptop, "{\"type\":\"create\",\"name\":\"An\"}");
        assertEquals(1, latest(phone, "room").path("room").path("players").size());

        service.disconnect(laptop.user, laptop.connectionId);
        assertEquals(1, latest(phone, "room").path("room").path("players").size());
        assertTrue(latest(phone, "room").path("room").path("players").get(0).path("online").asBoolean());
    }

    @Test void chatIsScopedTruncatedAndRateLimited() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");
        send(x, "{\"type\":\"chat\",\"text\":\"Xin chao\"}");
        assertEquals("Xin chao", latest(o, "room").path("room").path("messages").get(0).path("text").asText());
        send(x, "{\"type\":\"chat\",\"text\":\"Qua nhanh\"}");
        assertEquals("Bạn đang gửi tin nhắn quá nhanh.", latest(x, "error").path("message").asText());
        clock.addAndGet(501);
        String longText = "a".repeat(301);
        send(x, "{\"type\":\"chat\",\"text\":\"" + longText + "\"}");
        assertEquals(300, latest(o, "room").path("room").path("messages").get(1).path("text").asText().length());
    }

    @Test void timeoutWithNoMovesRulesAsDraw() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");
        clock.addAndGet(RoomService.TURN_MS + 1);
        service.tick();
        JsonNode finished = latest(o, "room").path("room");
        assertEquals("finished", finished.path("status").asText());
        assertEquals("timeout", finished.path("reason").asText());
        assertTrue(finished.path("winner").isNull() || finished.path("winner").asText().isEmpty());
    }

    @Test void timeoutFinishesTheGameForTheOtherPlayerWhenMovesExist() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");
        send(x, "{\"type\":\"move\",\"index\":112}");
        clock.addAndGet(RoomService.TURN_MS + 1);
        service.tick();
        JsonNode finished = latest(o, "room").path("room");
        assertEquals("finished", finished.path("status").asText());
        assertEquals("timeout", finished.path("reason").asText());
        assertEquals(x.user.id, finished.path("winner").asText());
    }

    @Test void drawOfferCanBeAcceptedAndRecordedAsDraw() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");

        send(x, "{\"type\":\"drawOffer\"}");

        assertEquals("An", latest(o, "drawOfferReceived").path("fromName").asText());
        assertEquals(x.user.id, latest(o, "room").path("room").path("drawOfferedBy").asText());
        assertTrue(latest(x, "notice").path("message").asText().contains("Đã gửi"));

        send(o, "{\"type\":\"drawResponse\",\"accept\":true}");

        JsonNode finished = latest(x, "room").path("room");
        assertEquals("finished", finished.path("status").asText());
        assertEquals("agreement", finished.path("reason").asText());
        assertTrue(finished.path("winner").isNull());
        assertEquals(1, history.matches.size());
        assertNull(history.matches.getFirst().winner);
    }

    @Test void pendingDrawOfferCannotBeOverwrittenAndRepeatedOffersAreRateLimited() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");

        send(x, "{\"type\":\"drawOffer\"}");
        send(o, "{\"type\":\"drawOffer\"}");

        assertTrue(latest(o, "error").path("message").asText().contains("Đối thủ đang đề nghị hòa"));
        assertEquals(x.user.id, latest(o, "room").path("room").path("drawOfferedBy").asText());

        send(o, "{\"type\":\"drawResponse\",\"accept\":false}");
        assertTrue(latest(x, "room").path("room").path("drawOfferedBy").isNull());
        assertTrue(latest(x, "notice").path("message").asText().contains("từ chối"));

        send(x, "{\"type\":\"drawOffer\"}");
        assertTrue(latest(x, "error").path("message").asText().contains("Vui lòng chờ"));

        clock.addAndGet(RoomService.DRAW_OFFER_COOLDOWN_MS);
        send(x, "{\"type\":\"drawOffer\"}");
        assertEquals(x.user.id, latest(o, "room").path("room").path("drawOfferedBy").asText());
    }

    @Test void drawOfferRequiresOnlineOpponentAndIsCancelledByContinuingPlay() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");

        service.disconnect(o.user, o.connectionId);
        send(x, "{\"type\":\"drawOffer\"}");
        assertTrue(latest(x, "error").path("message").asText().contains("mất kết nối"));
        assertTrue(latest(x, "room").path("room").path("drawOfferedBy").isNull());

        Client rejoined = connect(latest(o, "welcome").path("token").asText());
        send(x, "{\"type\":\"drawOffer\"}");
        assertEquals("An", latest(rejoined, "drawOfferReceived").path("fromName").asText());

        send(x, "{\"type\":\"move\",\"index\":112}");
        assertTrue(latest(rejoined, "room").path("room").path("drawOfferedBy").isNull());
        assertTrue(latest(x, "notice").path("message").asText().contains("đã được hủy"));
    }

    @Test void rematchInvitationRequiresOpponentAcceptanceAndSwapsSides() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");
        send(x, "{\"type\":\"resign\"}");
        assertEquals("resign", latest(o, "room").path("room").path("reason").asText());
        send(x, "{\"type\":\"rematch\"}");
        JsonNode invitation = latest(x, "room").path("room");
        assertEquals("finished", invitation.path("status").asText());
        assertEquals(x.user.id, invitation.path("rematch").get(0).asText());
        send(o, "{\"type\":\"rematch\"}");
        JsonNode rematch = latest(x, "room").path("room");
        assertEquals("playing", rematch.path("status").asText());
        assertEquals("Binh", rematch.path("players").get(0).path("name").asText());
        assertEquals(0, rematch.path("moves").size());
    }

    @Test void opponentCanDeclineRematchInvitation() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String room = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + room + "\"}");
        send(x, "{\"type\":\"resign\"}");
        send(x, "{\"type\":\"rematch\"}");
        send(o, "{\"type\":\"rematchDecline\"}");

        JsonNode declined = latest(x, "room").path("room");
        assertEquals("finished", declined.path("status").asText());
        assertEquals(0, declined.path("rematch").size());
        assertTrue(latest(x, "notice").path("message").asText().contains("từ chối"));
    }

    @Test void matchmakingCanBeCancelled() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"match\",\"name\":\"An\"}");
        send(x, "{\"type\":\"cancelMatch\"}");
        assertFalse(latest(x, "matchmaking").path("waiting").asBoolean());
        send(o, "{\"type\":\"match\",\"name\":\"Binh\"}");
        assertTrue(latest(o, "matchmaking").path("waiting").asBoolean());
    }

    @Test void directInviteAssignsChallengedPlayerAsXAndChallengerAsO() throws Exception {
        Client challenger = connect(null), challenged = connect(null);
        send(challenger, "{\"type\":\"rename\",\"name\":\"Challenger\"}");
        send(challenged, "{\"type\":\"rename\",\"name\":\"Challenged\"}");

        send(challenger, "{\"type\":\"invite\",\"targetUserId\":\"" + challenged.user.id + "\"}");
        JsonNode inv = latest(challenged, "invitation");
        String invId = inv.path("id").asText();
        assertEquals("Challenger", inv.path("name").asText());

        send(challenged, "{\"type\":\"inviteResponse\",\"invitationId\":\"" + invId + "\",\"accept\":true}");

        JsonNode room = latest(challenged, "room").path("room");
        assertEquals("playing", room.path("status").asText());
        assertEquals("Challenged", room.path("players").get(0).path("name").asText());
        assertEquals("Challenger", room.path("players").get(1).path("name").asText());
    }

    @Test void lobbyHidesFinishedRoomsAndRejectsSpectatingThem() throws Exception {
        Client x = connect(null), o = connect(null), viewer = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String roomId = latest(x, "room").path("room").path("id").asText();
        assertEquals("waiting", latest(viewer, "lobby").path("rooms").get(0).path("status").asText());
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + roomId + "\"}");
        assertEquals("playing", latest(viewer, "lobby").path("rooms").get(0).path("status").asText());

        send(x, "{\"type\":\"resign\"}");

        assertEquals(0, latest(viewer, "lobby").path("rooms").size());
        send(viewer, "{\"type\":\"spectate\",\"roomId\":\"" + roomId + "\"}");
        assertTrue(latest(viewer, "error").path("message").asText().contains("đã kết thúc"));
    }

    @Test void disconnectedWaitingHostIsHiddenAndCannotBeJoined() throws Exception {
        Client host = connect(null), challenger = connect(null), viewer = connect(null);
        send(host, "{\"type\":\"create\",\"name\":\"Host\"}");
        String roomId = latest(host, "room").path("room").path("id").asText();

        service.disconnect(host.user, host.connectionId);

        assertEquals(0, latest(viewer, "lobby").path("rooms").size());
        send(challenger, "{\"type\":\"join\",\"name\":\"Challenger\",\"roomId\":\"" + roomId + "\"}");
        assertTrue(latest(challenger, "error").path("message").asText().contains("mất kết nối"));
    }

    @Test void guestCanOnlyPlayBotAndCannotPersistMatchHistory() throws Exception {
        Client player = connectGuest(null);
        Client viewer = connectGuest(null);
        assertEquals(15, latest(player, "welcome").path("boardSize").asInt());

        send(player, "{\"type\":\"create\",\"name\":\"An\"}");
        assertTrue(latest(player, "error").path("message").asText().contains("đăng nhập"));
        send(player, "{\"type\":\"match\",\"name\":\"An\"}");
        assertTrue(latest(player, "error").path("message").asText().contains("đăng nhập"));
        assertEquals(0, service.roomCount());

        send(player, "{\"type\":\"practice\",\"name\":\"An\"}");
        JsonNode room = latest(player, "room").path("room");
        assertTrue(room.path("bot").asBoolean());
        assertEquals(15, room.path("size").asInt());
        assertEquals("playing", room.path("status").asText());
        assertEquals(0, latest(viewer, "lobby").path("rooms").size());

        send(player, "{\"type\":\"move\",\"index\":112}");
        assertEquals("O", latest(player, "room").path("room").path("turn").asText());

        clock.addAndGet(RoomService.BOT_MOVE_DELAY_MS + 1);
        service.tick();
        JsonNode afterBot = latest(player, "room").path("room");
        assertEquals("X", afterBot.path("turn").asText());
        assertEquals(2, afterBot.path("moves").size());

        send(player, "{\"type\":\"undo\"}");
        JsonNode afterUndo = latest(player, "room").path("room");
        assertEquals(0, afterUndo.path("moves").size());
        assertEquals("X", afterUndo.path("turn").asText());

        send(player, "{\"type\":\"resign\"}");
        JsonNode resigned = latest(player, "room").path("room");
        assertEquals("finished", resigned.path("status").asText());
        assertEquals("bot", resigned.path("winner").asText());
        assertEquals(0, history.matches.size());
        send(player, "{\"type\":\"stats\"}");
        assertEquals(0, latest(player, "stats").path("history").size());

        send(player, "{\"type\":\"rematch\"}");
        JsonNode restarted = latest(player, "room").path("room");
        assertEquals("playing", restarted.path("status").asText());
        assertEquals(0, restarted.path("moves").size());

        send(player, "{\"type\":\"create\",\"name\":\"An\"}");
        assertTrue(latest(player, "error").path("message").asText().contains("đăng nhập"));
        assertTrue(latest(player, "room").path("room").path("bot").asBoolean());
    }

    @Test void guestCanSpectatePublicRoomButCannotJoinIt() throws Exception {
        Client host = connect(null);
        Client guest = connectGuest(null);
        send(host, "{\"type\":\"create\",\"name\":\"An\",\"isPrivate\":false}");
        String roomId = latest(host, "room").path("room").path("id").asText();

        send(guest, "{\"type\":\"spectate\",\"roomId\":\"" + roomId + "\"}");
        assertEquals(1, latest(guest, "room").path("room").path("spectators").asInt());

        send(guest, "{\"type\":\"join\",\"roomId\":\"" + roomId + "\",\"name\":\"Guest\"}");
        assertTrue(latest(guest, "error").path("message").asText().contains("đăng nhập"));
    }

    @Test void signedInBotGamePersistsBotInTheOSeat() throws Exception {
        Client player = connect(null);
        send(player, "{\"type\":\"practice\",\"name\":\"An\"}");
        send(player, "{\"type\":\"resign\"}");

        assertEquals(1, history.matches.size());
        Match match = history.matches.getFirst();
        assertEquals(player.user.accountUserId, match.players.getFirst().id);
        assertEquals("bot", match.players.getLast().id);
        assertTrue(match.players.getLast().bot);
        assertEquals("bot", match.winner);
    }

    @Test void createdRoomsDefaultToPrivateAndDoNotMatchmakeUntilPublic() throws Exception {
        Client host = connect(null), seeker = connect(null), viewer = connect(null);
        send(host, "{\"type\":\"create\",\"name\":\"An\"}");
        JsonNode created = latest(host, "room").path("room");
        String roomId = created.path("id").asText();
        assertTrue(created.path("isPrivate").asBoolean());
        assertTrue(latest(viewer, "lobby").path("rooms").get(0).path("isPrivate").asBoolean());
        assertEquals(0, latest(viewer, "lobby").path("matching").asInt());

        // Matchmaking does not pair with a private waiting room.
        send(seeker, "{\"type\":\"match\",\"name\":\"Binh\"}");
        assertTrue(latest(seeker, "matchmaking").path("waiting").asBoolean());
        assertEquals("waiting", latest(host, "room").path("room").path("status").asText());

        // Switching to public immediately pairs with the waiting seeker in the same room.
        send(host, "{\"type\":\"roomVisibility\",\"isPrivate\":false}");
        JsonNode playing = latest(host, "room").path("room");
        assertEquals(roomId, playing.path("id").asText());
        assertFalse(playing.path("isPrivate").asBoolean());
        assertEquals("playing", playing.path("status").asText());
        assertFalse(latest(seeker, "matchmaking").path("waiting").asBoolean());
        assertEquals(roomId, latest(seeker, "room").path("room").path("id").asText());
    }

    @Test void publicRoomEnqueuesHostForMatchmakingAndDequeuesOnJoinOrPrivateToggle() throws Exception {
        Client host = connect(null), matchPlayer = connect(null), directJoiner = connect(null);
        send(host, "{\"type\":\"create\",\"name\":\"An\"}");
        String roomId = latest(host, "room").path("room").path("id").asText();

        // Making the room public pushes host into matchmaking queue.
        send(host, "{\"type\":\"roomVisibility\",\"isPrivate\":false}");
        assertTrue(latest(host, "matchmaking").path("waiting").asBoolean());
        assertEquals(1, latest(matchPlayer, "lobby").path("matching").asInt());

        // Toggling back to private removes host from queue.
        send(host, "{\"type\":\"roomVisibility\",\"isPrivate\":true}");
        assertFalse(latest(host, "matchmaking").path("waiting").asBoolean());
        assertEquals(0, latest(matchPlayer, "lobby").path("matching").asInt());

        // Making it public again allows either matchmaker or direct joiner to enter and clears queue.
        send(host, "{\"type\":\"roomVisibility\",\"isPrivate\":false}");
        assertTrue(latest(host, "matchmaking").path("waiting").asBoolean());
        send(directJoiner, "{\"type\":\"join\",\"name\":\"Chi\",\"roomId\":\"" + roomId + "\"}");
        assertFalse(latest(host, "matchmaking").path("waiting").asBoolean());
        assertEquals("playing", latest(host, "room").path("room").path("status").asText());
        assertEquals(0, latest(matchPlayer, "lobby").path("matching").asInt());
    }

    @Test void matchmakerJoinsExistingPublicWaitingRoomDirectly() throws Exception {
        Client host = connect(null), matchPlayer = connect(null);
        send(host, "{\"type\":\"create\",\"name\":\"An\"}");
        String roomId = latest(host, "room").path("room").path("id").asText();
        send(host, "{\"type\":\"roomVisibility\",\"isPrivate\":false}");
        assertTrue(latest(host, "matchmaking").path("waiting").asBoolean());

        send(matchPlayer, "{\"type\":\"match\",\"name\":\"Binh\"}");
        assertFalse(latest(host, "matchmaking").path("waiting").asBoolean());
        assertFalse(latest(matchPlayer, "matchmaking").path("waiting").asBoolean());
        assertEquals(roomId, latest(matchPlayer, "room").path("room").path("id").asText());
        assertEquals("playing", latest(host, "room").path("room").path("status").asText());
    }

    @Test void playerTotalFiveMinuteClocksDeductOnlyForActivePlayer() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String roomId = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + roomId + "\"}");

        JsonNode start = latest(x, "room").path("room");
        assertEquals(RoomService.PLAYER_TOTAL_MS, start.path("totalRemainingX").asLong());
        assertEquals(RoomService.PLAYER_TOTAL_MS, start.path("totalRemainingO").asLong());
        assertEquals(clock.get() + RoomService.TURN_MS, start.path("deadline").asLong());
        assertEquals(start.path("turnStartedAt").asLong() + RoomService.TURN_MS,
                start.path("deadline").asLong());

        clock.addAndGet(5_000);
        send(x, "{\"type\":\"move\",\"index\":112}");
        JsonNode afterX = latest(x, "room").path("room");
        assertEquals(RoomService.PLAYER_TOTAL_MS - 5_000, afterX.path("totalRemainingX").asLong());
        assertEquals(RoomService.PLAYER_TOTAL_MS, afterX.path("totalRemainingO").asLong());
        assertEquals(clock.get() + RoomService.TURN_MS, afterX.path("deadline").asLong());
        assertEquals(afterX.path("turnStartedAt").asLong() + RoomService.TURN_MS,
                afterX.path("deadline").asLong());

        clock.addAndGet(3_000);
        send(o, "{\"type\":\"move\",\"index\":113}");
        JsonNode afterO = latest(o, "room").path("room");
        assertEquals(RoomService.PLAYER_TOTAL_MS - 5_000, afterO.path("totalRemainingX").asLong());
        assertEquals(RoomService.PLAYER_TOTAL_MS - 3_000, afterO.path("totalRemainingO").asLong());
        assertEquals(clock.get() + RoomService.TURN_MS, afterO.path("deadline").asLong());

        clock.addAndGet(7_000);
        send(x, "{\"type\":\"move\",\"index\":114}");
        JsonNode afterXSecondTurn = latest(x, "room").path("room");
        assertEquals(RoomService.PLAYER_TOTAL_MS - 12_000,
                afterXSecondTurn.path("totalRemainingX").asLong());
        assertEquals(RoomService.PLAYER_TOTAL_MS - 3_000,
                afterXSecondTurn.path("totalRemainingO").asLong());
        assertEquals(clock.get() + RoomService.TURN_MS, afterXSecondTurn.path("deadline").asLong());
    }

    @Test void resignationBroadcastsResultBeforeLoadingStats() throws Exception {
        Client x = connect(null), o = connect(null);
        send(x, "{\"type\":\"create\",\"name\":\"An\"}");
        String roomId = latest(x, "room").path("room").path("id").asText();
        send(o, "{\"type\":\"join\",\"name\":\"Binh\",\"roomId\":\"" + roomId + "\"}");
        x.events.clear();
        o.events.clear();

        send(x, "{\"type\":\"resign\"}");

        assertTrue(eventIndex(x, "room", "finished") >= 0);
        assertTrue(eventIndex(o, "room", "finished") >= 0);
        assertTrue(eventIndex(x, "stats", null) > eventIndex(x, "room", "finished"));
        assertTrue(eventIndex(o, "stats", null) > eventIndex(o, "room", "finished"));
    }
}
