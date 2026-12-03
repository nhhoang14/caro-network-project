package com.caroclub.service;

import com.caroclub.model.AuthSession;
import com.caroclub.model.User;
import com.caroclub.model.UserDetail;
import com.caroclub.repository.HistoryStore;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Date;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    public static final String COOKIE = "caro_auth";
    public static final Duration SESSION_LIFETIME = Duration.ofDays(30);
    private static final BCryptPasswordEncoder PASSWORDS = new BCryptPasswordEncoder(12);
    private static final String DUMMY_HASH = PASSWORDS.encode("dummy-password-for-unknown-user");
    private final MongoTemplate mongo;
    private final HistoryStore history;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, User> memoryUsers = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AuthSession> memorySessions = new ConcurrentHashMap<>();

    @Autowired
    public AuthService(MongoTemplate mongo, HistoryStore history) {
        this.mongo = mongo;
        this.history = history;
    }

    public AuthService(MongoTemplate mongo) {
        this(mongo, null);
    }

    public record AccountView(String id, String username, String name, String profileId) {}
    public record LoginResult(AccountView account, String token) {}
    private record Attempts(int count, long until) {}
    public static class AuthError extends RuntimeException {
        public final int status;
        public AuthError(int status, String message) { super(message); this.status = status; }
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private String randomToken() {
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
    private static String username(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
        if (!normalized.matches("[a-z0-9_]{3,24}"))
            throw new AuthError(400, "Tên tài khoản cần 3–24 ký tự: chữ thường, số hoặc dấu gạch dưới.");
        return normalized;
    }
    private static void checkPassword(String password) {
        if (password == null || password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new AuthError(400, "Mật khẩu cần ít nhất 8 ký tự và không quá 72 byte.");
    }
    private AccountView view(User user) {
        if (history != null) history.rememberUser(user);
        return new AccountView(user.id, user.username, user.name, user.id);
    }

    private LoginResult issue(User user) {
        String token = randomToken();
        AuthSession session = new AuthSession(digest(token), user.id, Date.from(java.time.Instant.now().plus(SESSION_LIFETIME)));
        try {
            mongo.insert(session);
        } catch (Exception e) {
            log.warn("Không thể lưu phiên đăng nhập: {}", e.getMessage());
            throw new AuthError(503, "Chưa lưu được phiên đăng nhập. Vui lòng thử lại khi kết nối dữ liệu ổn định.");
        }
        memorySessions.put(session.id, session);
        return new LoginResult(view(user), token);
    }

    public LoginResult register(String rawUsername, String password) {
        String user = username(rawUsername);
        checkPassword(password);
        if (memoryUsers.containsKey(user)) {
            throw new AuthError(409, "Tên tài khoản đã được sử dụng.");
        }
        try {
            if (mongo.exists(Query.query(Criteria.where("username").is(user)), User.class))
                throw new AuthError(409, "Tên tài khoản đã được sử dụng.");
        } catch (AuthError ae) {
            throw ae;
        } catch (Exception e) {
            log.warn("Không thể kiểm tra tài khoản MongoDB: {}", e.getMessage());
            throw new AuthError(503, "Chưa kết nối được cơ sở dữ liệu. Vui lòng thử lại sau.");
        }

        User newUser = new User(UUID.randomUUID().toString(), user, PASSWORDS.encode(password), user);

        boolean userInserted = false;
        try {
            mongo.insert(newUser);
            userInserted = true;
            mongo.insert(new UserDetail(newUser.id));
        } catch (org.springframework.dao.DuplicateKeyException e) {
            if (userInserted) try { mongo.remove(newUser); } catch (Exception ignored) {}
            throw new AuthError(409, "Tên tài khoản đã được sử dụng.");
        } catch (Exception e) {
            if (userInserted) try { mongo.remove(newUser); } catch (Exception ignored) {}
            log.warn("Không thể lưu tài khoản MongoDB: {}", e.getMessage());
            throw new AuthError(503, "Chưa lưu được tài khoản. Vui lòng thử lại sau.");
        }
        memoryUsers.put(user, newUser);
        return issue(newUser);
    }

    public LoginResult login(String rawUsername, String password, String remoteAddress) {
        String user = username(rawUsername);
        if (password == null || password.length() > 256) throw new AuthError(401, "Tên tài khoản hoặc mật khẩu không đúng.");
        String key = remoteAddress + ":" + user;
        Attempts existing = attempts.get(key);
        if (existing != null && existing.count >= 5 && existing.until > System.currentTimeMillis())
            throw new AuthError(429, "Đăng nhập sai quá nhiều lần. Vui lòng thử lại sau 5 phút.");

        User foundUser = null;
        try {
            foundUser = mongo.findOne(Query.query(Criteria.where("username").is(user)), User.class);
        } catch (Exception e) {
            log.warn("Truy vấn user MongoDB thất bại: {}", e.getMessage());
        }
        if (foundUser == null) {
            foundUser = memoryUsers.get(user);
        }

        if (foundUser == null || foundUser.passwordHash == null
                || !PASSWORDS.matches(password, foundUser == null ? DUMMY_HASH : foundUser.passwordHash)) {
            attempts.compute(key, (k, old) -> new Attempts(old == null || old.until < System.currentTimeMillis() ? 1 : old.count + 1,
                    System.currentTimeMillis() + Duration.ofMinutes(5).toMillis()));
            throw new AuthError(401, "Tên tài khoản hoặc mật khẩu không đúng.");
        }
        attempts.remove(key);
        return issue(foundUser);
    }

    public AccountView fromToken(String token) {
        if (token == null || !token.matches("[a-f0-9]{64}")) return null;
        String hashed = digest(token);
        AuthSession session = null;
        try {
            session = mongo.findById(hashed, AuthSession.class);
        } catch (Exception e) {
            log.warn("Truy vấn session MongoDB thất bại: {}", e.getMessage());
        }
        if (session == null) {
            session = memorySessions.get(hashed);
        }
        if (session == null || !session.expiresAt.after(new Date())) return null;

        User user = null;
        try {
            user = mongo.findById(session.accountId, User.class);
        } catch (Exception e) {
            log.warn("Truy vấn user MongoDB thất bại: {}", e.getMessage());
        }
        if (user == null) {
            for (User candidate : memoryUsers.values()) {
                if (candidate.id.equals(session.accountId)) {
                    user = candidate;
                    break;
                }
            }
        }
        return user == null ? null : view(user);
    }

    public void logout(String token) {
        if (token != null && token.matches("[a-f0-9]{64}")) {
            String hashed = digest(token);
            memorySessions.remove(hashed);
            try {
                mongo.remove(Query.query(Criteria.where("_id").is(hashed)), AuthSession.class);
            } catch (Exception ignored) {}
        }
    }

    public static String cookieToken(String header) {
        if (header == null) return null;
        for (String item : header.split(";")) {
            String part = item.trim();
            if (part.startsWith(COOKIE + "=")) return part.substring(COOKIE.length() + 1);
        }
        return null;
    }
}
