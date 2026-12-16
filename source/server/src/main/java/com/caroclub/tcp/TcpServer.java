package com.caroclub.tcp;

import com.caroclub.service.RoomService;
import com.caroclub.service.AuthService;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Native TCP Socket Server (Tầng Transport) cho học phần Lập trình mạng.
 * Lắng nghe tại cổng 3001, sử dụng kỹ thuật Framing 4-byte Big-Endian Integer độ dài + JSON UTF-8.
 */
@Component
public class TcpServer implements InitializingBean, DisposableBean {
    private static final Logger log = LoggerFactory.getLogger(TcpServer.class);
    private final int port;
    private final RoomService roomService;
    private final AuthService authService;
    private final ObjectMapper json;
    private ExecutorService threadPool;
    private final Set<Socket> activeSockets = ConcurrentHashMap.newKeySet();
    private ServerSocket serverSocket;
    private volatile boolean running;

    public TcpServer(@Value("${tcp.port:3001}") int port, RoomService roomService, AuthService authService, ObjectMapper json) {
        this.port = port;
        this.roomService = roomService;
        this.authService = authService;
        this.json = json;
    }

    @Override
    public void afterPropertiesSet() {
        start();
    }

    @Override
    public void destroy() {
        stop();
    }

    public synchronized void start() {
        if (running) return;
        try {
            serverSocket = new ServerSocket(port);
        } catch (IOException e) {
            throw new IllegalStateException("Không thể mở TCP ServerSocket trên cổng " + port, e);
        }
        running = true;
        threadPool = Executors.newCachedThreadPool();
        ServerSocket listener = serverSocket;
        ExecutorService workers = threadPool;
        threadPool.submit(() -> {
            try {
                log.info("TCP Socket Server đã khởi động thành công trên cổng {}", listener.getLocalPort());
                while (running && !listener.isClosed()) {
                    try {
                        Socket clientSocket = listener.accept();
                        activeSockets.add(clientSocket);
                        if (!running) {
                            closeSocket(clientSocket);
                            activeSockets.remove(clientSocket);
                            break;
                        }
                        try {
                            workers.submit(new ClientHandler(clientSocket));
                        } catch (RejectedExecutionException e) {
                            closeSocket(clientSocket);
                            activeSockets.remove(clientSocket);
                        }
                    } catch (SocketException se) {
                        if (!running || listener.isClosed()) break;
                        log.warn("Lỗi accept TCP client: {}", se.getMessage());
                    }
                }
            } catch (IOException e) {
                log.error("Không thể mở TCP ServerSocket trên cổng {}: {}", port, e.getMessage());
            }
        });
    }

    public synchronized void stop() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) serverSocket.close();
        } catch (IOException ignored) {}
        activeSockets.forEach(TcpServer::closeSocket);
        if (threadPool != null) {
            threadPool.shutdownNow();
            try { threadPool.awaitTermination(2, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    int localPort() {
        return serverSocket.getLocalPort();
    }

    private static void closeSocket(Socket socket) {
        try { socket.close(); } catch (IOException ignored) { }
    }

    private final class ClientHandler implements Runnable {
        private final Socket socket;
        private RoomService.Connected connected;
        private boolean loggedIn;
        /** Phiên do lệnh login tạo ra; không gồm token mượn từ trình duyệt qua hello. */
        private String issuedToken;

        ClientHandler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try (socket;
                 DataInputStream in = new DataInputStream(socket.getInputStream());
                 DataOutputStream out = new DataOutputStream(socket.getOutputStream())) {

                while (running && !socket.isClosed()) {
                    int length;
                    try {
                        length = in.readInt();
                    } catch (EOFException | SocketException e) {
                        break;
                    }
                    if (length <= 0 || length > 1_000_000) {
                        log.warn("Độ dài frame TCP không hợp lệ: {}", length);
                        break;
                    }
                    byte[] payload = new byte[length];
                    in.readFully(payload);
                    String text = new String(payload, StandardCharsets.UTF_8);
                    JsonNode data = json.readTree(text);

                    if (connected == null) {
                        String type = data.path("type").asText("");
                        if (!"hello".equals(type) && !"ping".equals(type)) {
                            sendFrame(out, json.createObjectNode().put("type", "error").put("message", "Cần gửi lệnh hello trước."));
                            continue;
                        }
                        if ("ping".equals(type)) {
                            sendFrame(out, json.createObjectNode().put("type", "pong"));
                            continue;
                        }
                        String token = data.path("token").isTextual() ? data.path("token").asText() : null;
                        String profileToken = data.path("profileToken").isTextual() ? data.path("profileToken").asText() : null;
                        String authToken = data.path("authToken").isTextual() ? data.path("authToken").asText() : null;
                        AuthService.AccountView account = authService.fromToken(authToken);

                        connect(out, token, profileToken, account);
                    } else {
                        String type = data.path("type").asText("");
                        if ("ping".equals(type)) {
                            sendFrame(out, json.createObjectNode().put("type", "pong"));
                            continue;
                        }
                        if ("login".equals(type)) {
                            login(out, data);
                            continue;
                        }
                        if ("logout".equals(type)) {
                            logout(out);
                            continue;
                        }
                        roomService.handle(connected.user(), data);
                    }
                }
            } catch (Exception e) {
                // Connection closed or error
            } finally {
                activeSockets.remove(socket);
                if (connected != null) {
                    roomService.disconnect(connected.user(), connected.connectionId());
                }
                // Token này không được gửi cho client nên không còn ai dùng sau khi ngắt kết nối.
                authService.logout(issuedToken);
            }
        }

        private void connect(DataOutputStream out, String token, String profileToken, AuthService.AccountView account) {
            loggedIn = account != null;
            connected = roomService.connect(token, obj -> {
                try {
                    sendFrame(out, obj);
                } catch (Exception e) {
                    try { socket.close(); } catch (IOException ignored) {}
                }
            }, () -> {
                try { socket.close(); } catch (IOException ignored) {}
            }, profileToken, account == null ? null : account.id(),
                    account == null ? null : account.username(),
                    account == null ? null : account.name());
        }

        private void login(DataOutputStream out, JsonNode data) throws IOException {
            AuthService.LoginResult result;
            try {
                result = authService.login(data.path("username").asText(""), data.path("password").asText(""),
                        socket.getInetAddress().getHostAddress());
            } catch (AuthService.AuthError e) {
                sendFrame(out, Map.of("type", "error", "message", e.getMessage()));
                return;
            }
            authService.logout(issuedToken);
            issuedToken = result.token();
            roomService.disconnect(connected.user(), connected.connectionId());
            sendFrame(out, Map.of("type", "loggedIn", "username", result.account().username()));
            connect(out, null, null, result.account());
        }

        private void logout(DataOutputStream out) throws IOException {
            if (!loggedIn) {
                sendFrame(out, Map.of("type", "error", "message", "Bạn chưa đăng nhập."));
                return;
            }
            authService.logout(issuedToken);
            issuedToken = null;
            roomService.disconnect(connected.user(), connected.connectionId());
            sendFrame(out, Map.of("type", "loggedOut"));
            connect(out, null, null, null);
        }

        private void sendFrame(DataOutputStream out, Object obj) throws IOException {
            byte[] bytes = json.writeValueAsBytes(obj);
            synchronized (out) {
                out.writeInt(bytes.length);
                out.write(bytes);
                out.flush();
            }
        }
    }
}
