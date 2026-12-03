package com.caroclub.tcp;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.caroclub.service.RoomService;
import com.caroclub.service.AuthService;
import com.caroclub.model.Match;
import com.caroclub.repository.HistoryStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Socket;
import java.util.List;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TcpServerTest {
    @Test void splitAndCoalescedFramesPlayOneGameThroughTheAsyncSender() throws Exception {
        var history = mock(HistoryStore.class);
        when(history.personal(anyString())).thenReturn(List.of());
        when(history.leaderboard()).thenReturn(List.of());
        var auth = mock(AuthService.class);
        when(auth.fromToken(anyString())).thenAnswer(call -> {
            String id = call.getArgument(0);
            return new AuthService.AccountView(id, id, id, id);
        });
        var rooms = new RoomService(history);
        var json = new ObjectMapper();
        var server = new TcpServer(0, rooms, auth, json);
        server.start();
        try (Socket x = new Socket("127.0.0.1", server.localPort());
             Socket o = new Socket("127.0.0.1", server.localPort())) {
            x.setSoTimeout(3_000); o.setSoTimeout(3_000);
            var xi = new DataInputStream(x.getInputStream());
            var oi = new DataInputStream(o.getInputStream());
            byte[] hello = frame("{\"type\":\"hello\",\"authToken\":\"tcp-x\"}");
            // Split header and UTF-8 payload, followed immediately by another frame.
            x.getOutputStream().write(hello, 0, 2);
            x.getOutputStream().write(hello, 2, hello.length - 2);
            x.getOutputStream().write(frame("{\"type\":\"create\",\"name\":\"Người chơi X\"}"));
            JsonNode waiting = nextRoom(xi, json);
            assertEquals("waiting", waiting.path("status").asText());
            String roomId = waiting.path("id").asText();
            var combined = new java.io.ByteArrayOutputStream();
            combined.write(frame("{\"type\":\"hello\",\"authToken\":\"tcp-o\"}"));
            combined.write(frame("{\"type\":\"join\",\"roomId\":\"" + roomId + "\"}"));
            o.getOutputStream().write(combined.toByteArray());
            assertEquals("playing", nextRoom(oi, json).path("status").asText());
            assertEquals("playing", nextRoom(xi, json).path("status").asText());
            x.getOutputStream().write(frame("{\"type\":\"move\",\"index\":112}"));
            JsonNode moved = nextRoom(oi, json);
            assertEquals("X", moved.path("board").get(112).asText());
            assertEquals(1, moved.path("moves").size());
            assertEquals("Người chơi X", moved.path("players").get(0).path("name").asText());
            o.getOutputStream().write(frame("{\"type\":\"resign\"}"));
            assertEquals("finished", nextRoom(oi, json).path("status").asText());
            verify(history, timeout(3000).times(1)).record(any(Match.class));
        } finally {
            server.stop();
            rooms.destroy();
        }
    }

    private static byte[] frame(String text) throws Exception {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        var buffer = new java.io.ByteArrayOutputStream();
        var output = new DataOutputStream(buffer);
        output.writeInt(bytes.length); output.write(bytes);
        return buffer.toByteArray();
    }

    private static JsonNode nextRoom(DataInputStream input, ObjectMapper json) throws Exception {
        while (true) {
            JsonNode event = json.readTree(input.readNBytes(input.readInt()));
            if ("room".equals(event.path("type").asText())) return event.path("room");
        }
    }

    @Test void stopClosesAnAcceptedSocketBlockedReadingTheNextHeader() throws Exception {
        TcpServer server = new TcpServer(0, mock(RoomService.class), mock(AuthService.class), new ObjectMapper());
        server.start();
        try (Socket socket = new Socket("127.0.0.1", server.localPort())) {
            socket.setSoTimeout(2_000);
            var out = new DataOutputStream(socket.getOutputStream());
            byte[] ping = "{\"type\":\"ping\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            out.writeInt(ping.length); out.write(ping); out.flush();
            var in = new DataInputStream(socket.getInputStream());
            assertTrue(new String(in.readNBytes(in.readInt()), java.nio.charset.StandardCharsets.UTF_8).contains("pong"));
            server.stop();
            assertEquals(-1, in.read());
            server.stop(); // Idempotent shutdown.
        } finally { server.stop(); }
    }
}
