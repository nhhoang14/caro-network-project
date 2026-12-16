package com.caroclub.network;

import com.caroclub.service.RoomService;
import com.caroclub.service.AuthService;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Native TCP Socket Server (Tầng Transport) cho học phần Lập trình mạng.
 * Lắng nghe tại cổng 3001, sử dụng kỹ thuật Framing 4-byte Big-Endian Integer
 * độ dài + JSON UTF-8.
 */
@Component
public class TcpServer {
    private static final Logger log = LoggerFactory.getLogger(TcpServer.class);
    private final int port;
    private final RoomService roomService;
    private final AuthService authService;
    private final ObjectMapper json;
    private ExecutorService threadPool;
    private final Map<Socket, ClientHandler> activeSockets = new ConcurrentHashMap<>();
    private ServerSocket serverSocket;
    private volatile boolean running;

    public TcpServer(@Value("${tcp.port:3001}") int port, RoomService roomService, AuthService authService,
            ObjectMapper json) {
        this.port = port;
        this.roomService = roomService;
        this.authService = authService;
        this.json = json;
    }

    @PostConstruct
    synchronized void start() {
        if (running)
            return;
        try {
            serverSocket = new ServerSocket(port);
        } catch (IOException e) {
            throw new IllegalStateException("Không thể mở TCP ServerSocket trên cổng " + port, e);
        }
        running = true;
        threadPool = Executors.newVirtualThreadPerTaskExecutor();
        ServerSocket listener = serverSocket;
        ExecutorService workers = threadPool;
        threadPool.submit(() -> {
            try {
                log.info("TCP Socket Server đã khởi động thành công trên cổng {}", listener.getLocalPort());
                while (running && !listener.isClosed()) {
                    try {
                        Socket clientSocket = listener.accept();
                        if (activeSockets.size() >= 1000) {
                            closeSocket(clientSocket);
                            continue;
                        }
                        ClientHandler handler = new ClientHandler(clientSocket);
                        activeSockets.put(clientSocket, handler);
                        if (!running) {
                            closeSocket(clientSocket);
                            activeSockets.remove(clientSocket);
                            break;
                        }
                        try {
                            workers.submit(handler);
                        } catch (RejectedExecutionException e) {
                            closeSocket(clientSocket);
                            activeSockets.remove(clientSocket);
                        }
                    } catch (SocketException se) {
                        if (!running || listener.isClosed())
                            break;
                        log.warn("Lỗi accept TCP client: {}", se.getMessage());
                    }
                }
            } catch (IOException e) {
                log.error("Không thể mở TCP ServerSocket trên cổng {}: {}", port, e.getMessage());
            }
        });
    }

    @PreDestroy
    synchronized void stop() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed())
                serverSocket.close();
        } catch (IOException ignored) {
        }
        activeSockets.keySet().forEach(TcpServer::closeSocket);
        if (threadPool != null) {
            threadPool.shutdownNow();
            try {
                threadPool.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public void closeForSession(String token) {
        if (token == null)
            return;
        activeSockets.forEach((socket, handler) -> {
            if (token.equals(handler.authToken))
                closeSocket(socket);
        });
    }

    private static void closeSocket(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private final class ClientHandler implements Runnable {
        private final Socket socket;
        private RoomService.Connected connected;
        private volatile String authToken;
        /**
         * Phiên do lệnh login tạo ra; không gồm token mượn từ trình duyệt qua hello.
         */
        private String issuedToken;

        ClientHandler(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try (socket;
                    DataInputStream in = new DataInputStream(socket.getInputStream());
                    DataOutputStream out = new DataOutputStream(socket.getOutputStream())) {

                socket.setSoTimeout(10_000);
                while (running && !socket.isClosed()) {
                    int length = in.readInt();
                    if (length <= 0 || length > 1_000_000) {
                        log.warn("Độ dài frame TCP không hợp lệ: {}", length);
                        break;
                    }
                    byte[] payload = new byte[length];
                    in.readFully(payload);
                    JsonNode data = json.readTree(payload);

                    if (authToken != null && !authService.isActive(authToken))
                        break;
                    String type = data.path("type").asText("");
                    if ("ping".equals(type)) {
                        sendFrame(out, Map.of("type", "pong"));
                    } else if (connected == null) {
                        if (!"hello".equals(type)) {
                            sendFrame(out, Map.of("type", "error", "message", "Cần gửi lệnh hello trước."));
                            continue;
                        }
                        authToken = data.path("authToken").textValue();
                        AuthService.AccountView account = authService.fromToken(authToken);
                        if (account == null)
                            authToken = null;
                        connect(out, data.path("token").textValue(), account);
                        socket.setSoTimeout(35_000);
                    } else {
                        switch (type) {
                            case "login" -> login(out, data);
                            case "logout" -> logout(out);
                            default -> roomService.handle(connected.user(), data);
                        }
                    }
                }
            } catch (SocketTimeoutException | EOFException | SocketException ignored) {
                // Closed by the client or no heartbeat.
            } catch (Exception e) {
                log.warn("Không xử lý được kết nối TCP: {}", e.getMessage());
            } finally {
                activeSockets.remove(socket);
                if (connected != null) {
                    roomService.disconnect(connected.user(), connected.connectionId());
                }
                // Token này không được gửi cho client nên không còn ai dùng sau khi ngắt kết
                // nối.
                try {
                    authService.logout(issuedToken);
                } catch (AuthService.AuthError e) {
                    log.warn("Không thể thu hồi phiên TCP khi ngắt kết nối.");
                }
            }
        }

        private void connect(DataOutputStream out, String token, AuthService.AccountView account) {
            connected = roomService.connect(token, obj -> {
                try {
                    sendFrame(out, obj);
                } catch (IOException e) {
                    closeSocket(socket);
                }
            }, () -> closeSocket(socket), account);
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
            authToken = issuedToken = result.token();
            roomService.disconnect(connected.user(), connected.connectionId());
            sendFrame(out, Map.of("type", "loggedIn", "username", result.account().username()));
            connect(out, null, result.account());
        }

        private void logout(DataOutputStream out) throws IOException {
            if (authToken == null) {
                sendFrame(out, Map.of("type", "error", "message", "Bạn chưa đăng nhập."));
                return;
            }
            authService.logout(issuedToken);
            authToken = issuedToken = null;
            roomService.disconnect(connected.user(), connected.connectionId());
            sendFrame(out, Map.of("type", "loggedOut"));
            connect(out, null, null);
        }

        private void sendFrame(DataOutputStream out, Object obj) throws IOException {
            sendFrame(out, json.writeValueAsBytes(obj));
        }

        private void sendFrame(DataOutputStream out, byte[] bytes) throws IOException {
            synchronized (out) {
                out.writeInt(bytes.length);
                out.write(bytes);
                out.flush();
            }
        }
    }
}
