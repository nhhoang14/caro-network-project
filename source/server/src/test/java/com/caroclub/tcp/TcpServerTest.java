package com.caroclub.tcp;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.caroclub.model.Profile;
import com.caroclub.repository.HistoryStore;
import com.caroclub.service.AuthService;
import com.caroclub.service.RoomService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TcpServerTest {
    private static final String LOGIN = "{\"type\":\"login\",\"username\":\"player\",\"password\":\"password123\"}";
    private final ObjectMapper json = new ObjectMapper();
    private final AuthService auth = mock(AuthService.class);
    private final HistoryStore history = mock(HistoryStore.class);
    private final RoomService rooms = new RoomService(history);
    private TcpServer server;
    private Socket socket;
    private DataInputStream in;
    private DataOutputStream out;

    @BeforeEach void start() throws Exception {
        when(history.profile(any())).thenAnswer(call ->
                new HistoryStore.ProfileSession(new Profile("guest", "hash", "Khách"), "guest-token"));
        when(history.profileById("profile")).thenReturn(
                new HistoryStore.ProfileSession(new Profile("profile", "hash", "Player"), "account-token"));
        AuthService.AccountView view = new AuthService.AccountView("id", "player", "Player", "profile");
        when(auth.login(eq("player"), eq("password123"), anyString()))
                .thenReturn(new AuthService.LoginResult(view, "token"));
        when(auth.login(eq("player"), eq("wrong"), anyString()))
                .thenThrow(new AuthService.AuthError(401, "Sai mật khẩu"));
        when(auth.fromToken("token")).thenReturn(view);

        int port;
        try (ServerSocket free = new ServerSocket(0)) { port = free.getLocalPort(); }
        server = new TcpServer(port, rooms, auth, json);
        server.start();
        for (int i = 0; socket == null; i++) {
            try { socket = new Socket("127.0.0.1", port); }
            catch (ConnectException e) { if (i == 50) throw e; Thread.sleep(20); }
        }
        socket.setSoTimeout(3000);
        in = new DataInputStream(socket.getInputStream());
        out = new DataOutputStream(socket.getOutputStream());
        send("{\"type\":\"hello\"}");
        await("welcome");
    }
    @AfterEach void stop() throws Exception { socket.close(); server.stop(); }

    private void send(String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length); out.write(bytes); out.flush();
    }
    private JsonNode await(String type) throws IOException {
        while (true) {
            byte[] bytes = new byte[in.readInt()];
            in.readFully(bytes);
            JsonNode node = json.readTree(bytes);
            if (type.equals(node.path("type").asText())) return node;
        }
    }

    @Test void guestsCannotUseOnlineCommands() throws Exception {
        for (String type : new String[] {"create", "join", "match", "cancelMatch", "invite", "inviteResponse", "spectate"}) {
            send("{\"type\":\"" + type + "\",\"name\":\"An\"}");
            assertTrue(await("error").path("message").asText().contains("cần đăng nhập"), type);
        }
        assertEquals(0, rooms.roomCount());
    }

    @Test void loginUsesTheAccountProfileAndAllowsCreatingARoom() throws Exception {
        send(LOGIN);
        assertEquals("player", await("loggedIn").path("username").asText());
        assertEquals("profile", await("welcome").path("profileId").asText());
        send("{\"type\":\"create\",\"name\":\"An\"}");
        assertEquals("waiting", await("room").path("room").path("status").asText());
    }

    @Test void failedLoginLeavesTheConnectionAsGuest() throws Exception {
        send("{\"type\":\"login\",\"username\":\"player\",\"password\":\"wrong\"}");
        assertEquals("Sai mật khẩu", await("error").path("message").asText());
        send("{\"type\":\"create\",\"name\":\"An\"}");
        assertTrue(await("error").path("message").asText().contains("cần đăng nhập"));
    }

    @Test void logoutAndExpiredSessionsBlockOnlineCommandsAgain() throws Exception {
        send(LOGIN);
        await("loggedIn");
        send("{\"type\":\"logout\"}");
        await("loggedOut");
        verify(auth).logout("token");
        send("{\"type\":\"create\",\"name\":\"An\"}");
        assertTrue(await("error").path("message").asText().contains("cần đăng nhập"));

        send(LOGIN);
        await("loggedIn");
        when(auth.fromToken("token")).thenReturn(null);
        send("{\"type\":\"create\",\"name\":\"An\"}");
        assertTrue(await("error").path("message").asText().contains("hết hạn"));
        await("loggedOut");
        assertEquals(0, rooms.roomCount());
    }
}
