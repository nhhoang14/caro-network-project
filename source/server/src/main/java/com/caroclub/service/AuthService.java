package com.caroclub.service;

import com.caroclub.model.AuthSession;
import com.caroclub.model.User;
import com.caroclub.model.UserDetail;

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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    public static final String COOKIE = "caro_auth";
    public static final Duration SESSION_LIFETIME = Duration.ofDays(30);
    private static final BCryptPasswordEncoder PASSWORDS = new BCryptPasswordEncoder(12);
    private static final String DUMMY_HASH = PASSWORDS.encode("dummy-password-for-unknown-user");
    private final MongoTemplate mongo;
    private static final long SESSION_CACHE_MS = 30_000;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();
    private record CachedSession(String accountId, long validUntil) {}
    private final ConcurrentHashMap<String, CachedSession> sessions = new ConcurrentHashMap<>();

    public AuthService(MongoTemplate mongo) { this.mongo = mongo; }

    public record AccountView(String id, String username, String name, String profileId) {}
    public record LoginResult(AccountView account, String token) {}
    private record Attempts(int count, long until) {}
    public static class AuthError extends RuntimeException {
        public final int status;
        public AuthError(int status, String message) { super(message); this.status = status; }
    }

    private static boolean validToken(String token) {
        return token != null && token.length() == 64 && token.matches("[a-f0-9]{64}");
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
        sessions.put(session.id, cache(session));
        return new LoginResult(view(user), token);
    }

    public LoginResult register(String rawUsername, String password) {
        String user = username(rawUsername);
        checkPassword(password);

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
        return issue(newUser);
    }

    public LoginResult login(String rawUsername, String password, String remoteAddress) {
        String user = username(rawUsername);
        if (password == null || password.length() > 256) throw new AuthError(401, "Tên tài khoản hoặc mật khẩu không đúng.");
        String key = remoteAddress + ":" + user;
        Attempts existing = attempts.get(key);
        if (existing != null && existing.count >= 5 && existing.until > System.currentTimeMillis())
            throw new AuthError(429, "Đăng nhập sai quá nhiều lần. Vui lòng thử lại sau 5 phút.");

        User foundUser;
        try {
            foundUser = mongo.findOne(Query.query(Criteria.where("username").is(user)), User.class);
        } catch (Exception e) {
            log.warn("Truy vấn user MongoDB thất bại: {}", e.getMessage());
            throw new AuthError(503, "Chưa thể kiểm tra tài khoản. Vui lòng thử lại.");
        }

        String hash = foundUser == null || foundUser.passwordHash == null ? DUMMY_HASH : foundUser.passwordHash;
        if (!PASSWORDS.matches(password, hash) || foundUser == null || foundUser.passwordHash == null) {
            attempts.compute(key, (k, old) -> new Attempts(old == null || old.until < System.currentTimeMillis() ? 1 : old.count + 1,
                    System.currentTimeMillis() + Duration.ofMinutes(5).toMillis()));
            throw new AuthError(401, "Tên tài khoản hoặc mật khẩu không đúng.");
        }
        attempts.remove(key);
        return issue(foundUser);
    }

    // A new connection or /me always gets the current account, including any new display name.
    public AccountView fromToken(String token) {
        if (!validToken(token)) return null;
        CachedSession session = session(token);
        if (session == null) return null;
        try {
            User user = mongo.findById(session.accountId, User.class);
            if (user == null) return null;
            return view(user);
        } catch (RuntimeException e) {
            log.warn("Không thể đọc tài khoản của phiên.", e);
            return null;
        }
    }

    /** Only for an already authenticated socket. Never extend a session past its real expiry. */
    public boolean isActive(String token) {
        return token != null && session(token) != null;
    }

    private CachedSession cache(AuthSession session) {
        long until = Math.min(session.expiresAt.getTime(), System.currentTimeMillis() + SESSION_CACHE_MS);
        return new CachedSession(session.accountId, until);
    }

    private CachedSession session(String token) {
        long now = System.currentTimeMillis();
        CachedSession active = sessions.compute(digest(token), (id, cached) -> {
            if (cached != null && cached.validUntil > now) return cached;
            try {
                AuthSession session = mongo.findById(id, AuthSession.class);
                if (session == null || session.expiresAt.getTime() <= now) return null;
                return cache(session);
            } catch (RuntimeException e) {
                log.warn("Không thể kiểm tra phiên đăng nhập.", e);
                return null;
            }
        });
        return active != null && active.validUntil > System.currentTimeMillis() ? active : null;
    }

    public void logout(String token) {
        if (!validToken(token)) return;
        String id = digest(token);
        try {
            mongo.remove(Query.query(Criteria.where("_id").is(id)), AuthSession.class);
        } catch (RuntimeException e) {
            throw new AuthError(503, "Chưa thể thu hồi phiên. Vui lòng thử lại.");
        } finally {
            sessions.remove(id);
        }
    }

    @Scheduled(fixedDelay = 60_000)
    void clearExpiredEntries() {
        long now = System.currentTimeMillis();
        sessions.values().removeIf(session -> session.validUntil <= now);
        attempts.values().removeIf(attempt -> attempt.until <= now);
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
