package com.caroclub.repository;

import com.caroclub.model.Match;
import com.caroclub.model.MatchMove;
import com.caroclub.model.MatchPlayer;
import com.caroclub.model.User;
import com.caroclub.model.UserDetail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.annotation.Id;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

@Service
public class MongoHistoryStore implements HistoryStore {
    private static final Logger log = LoggerFactory.getLogger(MongoHistoryStore.class);
    private final MongoTemplate mongo;
    private final ObjectMapper json;
    private final boolean mongoAvailable;
    private final Map<String, User> memoryUsers = new ConcurrentHashMap<>();
    private final Map<String, UserDetail> memoryUserDetails = new ConcurrentHashMap<>();
    private final List<Match> memoryMatches = new CopyOnWriteArrayList<>();
    /** Ván không có nước đi ở cả định dạng cũ (ví dụ đầu hàng ngay), không cần tra cứu lại. */
    private final Set<String> matchesWithoutMoves = ConcurrentHashMap.newKeySet();

    public MongoHistoryStore(MongoTemplate mongo, ObjectMapper json, @Value("${caro.legacy-history-file:}") String legacyFile) {
        this.mongo = mongo;
        this.json = json;
        boolean available = false;
        try {
            mongo.executeCommand("{ping:1}");
            available = true;
            log.info("Kết nối MongoDB thành công.");
        } catch (Exception e) {
            log.warn("Không thể kết nối MongoDB (sẽ dùng bộ nhớ In-Memory fallback): {}", e.getMessage());
        }
        this.mongoAvailable = available;

        if (mongoAvailable) {
            try { migrateLegacyIdentityData(); }
            catch (Exception e) { log.error("Không thể chuyển dữ liệu accounts/profiles sang users: {}", e.getMessage(), e); }
            if (legacyFile != null && !legacyFile.isBlank()) {
                try { importLegacy(Path.of(legacyFile)); }
                catch (Exception e) { log.warn("Không thể nhập legacy history: {}", e.getMessage()); }
            }
        }
    }

    @Override public void rememberUser(User user) {
        if (user == null || user.username == null) return;
        memoryUsers.compute(user.id, (id, current) -> {
            if (current == null || user.passwordHash != null) return user;
            current.username = user.username;
            current.name = user.name;
            return current;
        });
        memoryUserDetails.computeIfAbsent(user.id, UserDetail::new);
    }

    @Override public void renameUser(String userId, String name) {
        User cached = memoryUsers.get(userId);
        if (cached != null) cached.name = name;
        if (mongoAvailable) {
            try {
                User user = mongo.findById(userId, User.class);
                if (user != null && !name.equals(user.name)) {
                    user.name = name;
                    mongo.save(user);
                    rememberUser(user);
                }
            } catch (Exception e) {
                log.warn("Lỗi lưu tên user vào MongoDB: {}", e.getMessage());
            }
        }
    }

    @Override public void record(Match match) {
        if (match.players == null || match.players.isEmpty() || match.players.getFirst().id == null) return;
        match.moves = orderedMoves(match.moves);
        Match storedMatch = new Match(match.id, match.roomId, match.players, match.winner, match.reason,
                match.moves, match.at);
        boolean newInMemory = memoryMatches.stream().noneMatch(existing -> existing.id.equals(match.id));
        if (newInMemory) {
            memoryMatches.add(storedMatch);
            updateMemoryDetails(storedMatch);
        }
        if (mongoAvailable) {
            try {
                boolean newMatch = !mongo.exists(Query.query(Criteria.where("_id").is(match.id)), Match.class);
                if (newMatch) {
                    mongo.insert(storedMatch);
                    updateMongoDetails(storedMatch);
                }
                if (newMatch) {
                    Query old = new Query().with(Sort.by(Sort.Direction.DESC, "at")).skip(5000);
                    old.fields().include("_id");
                    for (Match record : mongo.find(old, Match.class)) {
                        mongo.remove(record);
                        mongo.remove(Query.query(Criteria.where("matchId").is(record.id)), "matchdetails");
                    }
                }
            } catch (Exception e) {
                log.warn("Lỗi ghi ván cờ vào MongoDB: {}", e.getMessage());
            }
        }
    }

    @Override public List<Map<String, Object>> personal(String userId) {
        if (mongoAvailable) {
            try {
                Query query = Query.query(Criteria.where("players.id").is(userId))
                        .with(Sort.by(Sort.Direction.DESC, "at")).limit(30);
                return historyViews(withMoves(mongo.find(query, Match.class)));
            } catch (Exception e) {
                log.warn("Lỗi đọc lịch sử cá nhân MongoDB: {}", e.getMessage());
            }
        }
        return historyViews(memoryMatches.stream()
                .filter(m -> m.players != null && m.players.stream()
                        .anyMatch(player -> !player.bot && userId.equals(player.id)))
                .sorted(Comparator.comparingLong((Match m) -> m.at).reversed())
                .limit(30)
                .toList());
    }

    private List<Match> getMatches() {
        if (mongoAvailable) {
            try {
                return withMoves(mongo.find(new Query().with(Sort.by(Sort.Direction.DESC, "at")).limit(5000), Match.class));
            } catch (Exception e) {
                return memoryMatches;
            }
        }
        return memoryMatches;
    }

    private List<Match> withMoves(List<Match> matches) {
        List<Match> unresolved = new ArrayList<>();
        for (Match match : matches) {
            if (match.moves != null && !match.moves.isEmpty()) {
                List<MatchMove> ordered = orderedMoves(match.moves);
                if (!ordered.equals(match.moves)) {
                    match.moves = ordered;
                    mongo.save(match);
                }
                continue;
            }
            if (!matchesWithoutMoves.contains(match.id)) unresolved.add(match);
        }
        if (!unresolved.isEmpty()) loadLegacyMoves(unresolved);
        return matches;
    }

    /** Tra cứu theo lô: hàm này chạy khi RoomService đang giữ khóa nên không được truy vấn riêng từng ván. */
    private void loadLegacyMoves(List<Match> matches) {
        List<String> ids = matches.stream().map(match -> match.id).toList();
        Map<String, List<MatchMove>> moves = new HashMap<>();
        for (LegacyMatchMoves legacy : mongo.find(Query.query(Criteria.where("_id").in(ids)),
                LegacyMatchMoves.class, "matches"))
            if (legacy.moves != null) moves.put(legacy.id, migrateMoves(legacy.moves));
        for (LegacyMatchDetails legacy : mongo.find(Query.query(Criteria.where("_id").in(ids)),
                LegacyMatchDetails.class, "matchdetails"))
            if (legacy.moves != null) moves.put(legacy.id, migrateMoves(legacy.moves));
        Map<String, List<MatchMove>> numbered = new HashMap<>();
        for (LegacyMoveDocument detail : mongo.find(Query.query(Criteria.where("matchId").in(ids))
                .with(Sort.by(Sort.Direction.ASC, "sequence")), LegacyMoveDocument.class, "matchdetails"))
            numbered.computeIfAbsent(detail.matchId, id -> new ArrayList<>())
                    .add(new MatchMove(detail.sequence, detail.index));
        moves.putAll(numbered);

        for (Match match : matches) {
            List<MatchMove> found = moves.getOrDefault(match.id, List.of());
            if (found.isEmpty()) {
                matchesWithoutMoves.add(match.id);
                continue;
            }
            match.moves = found;
            mongo.save(match);
        }
    }

    private static List<MatchMove> orderedMoves(List<MatchMove> moves) {
        if (moves == null || moves.isEmpty()) return List.of();
        List<MatchMove> ordered = new ArrayList<>(moves.size());
        for (int i = 0; i < moves.size(); i++) ordered.add(new MatchMove(i + 1, moves.get(i).index()));
        return List.copyOf(ordered);
    }

    private static List<MatchMove> migrateMoves(List<LegacyStoredMove> moves) {
        if (moves == null || moves.isEmpty()) return List.of();
        List<MatchMove> result = new ArrayList<>(moves.size());
        for (int i = 0; i < moves.size(); i++) {
            LegacyStoredMove move = moves.get(i);
            if (move == null || move.index == null)
                throw new IllegalStateException("Legacy match move is missing its board index.");
            result.add(new MatchMove(i + 1, move.index));
        }
        return List.copyOf(result);
    }

    private static Set<String> userIds(Match match) {
        Set<String> userIds = new HashSet<>();
        if (match.players != null) {
            for (MatchPlayer player : match.players) {
                if (!player.bot && player.id != null && !player.id.isBlank()) userIds.add(player.id);
            }
        }
        return userIds;
    }

    private List<Map<String, Object>> historyViews(List<Match> matches) {
        Set<String> userIds = new HashSet<>();
        for (Match match : matches) userIds.addAll(userIds(match));
        Map<String, User> users = usersById(userIds);
        List<Map<String, Object>> result = new ArrayList<>(matches.size());
        for (Match match : matches) {
            List<Map<String, Object>> participants = new ArrayList<>();
            if (match.players != null) {
                for (MatchPlayer player : match.players) {
                    User user = player.bot || player.id == null ? null : users.get(player.id);
                    Map<String, Object> participant = new LinkedHashMap<>();
                    participant.put("id", player.id);
                    participant.put("name", user != null && user.name != null ? user.name
                            : player.name == null ? "Người chơi" : player.name);
                    participant.put("bot", player.bot);
                    participants.add(participant);
                }
            }
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("id", match.id);
            view.put("players", participants);
            view.put("winner", match.winner);
            view.put("reason", match.reason);
            view.put("moves", match.moves == null ? List.of() : match.moves);
            view.put("at", match.at);
            result.add(view);
        }
        return result;
    }

    private static boolean needsMatchPlayerMigration(LegacyMatch match, Map<String, String> userIdsByProfile) {
        if (match.players == null) return match.users != null;
        return match.players.stream().anyMatch(player -> player.bot == null
                || userIdsByProfile.containsKey(player.id)
                        && !player.id.equals(userIdsByProfile.get(player.id)));
    }

    private Map<String, User> usersById(Set<String> userIds) {
        Map<String, User> result = new HashMap<>();
        for (String userId : userIds) {
            User cached = memoryUsers.get(userId);
            if (cached != null) result.put(userId, cached);
        }
        if (mongoAvailable && !userIds.isEmpty()) {
            try {
                List<User> users = mongo.find(Query.query(Criteria.where("_id").in(userIds)), User.class);
                for (User user : users) {
                    result.put(user.id, user);
                    rememberUser(user);
                }
            } catch (Exception e) {
                log.warn("Lỗi tải tên user cho lịch sử: {}", e.getMessage());
            }
        }
        return result;
    }

    private void updateMemoryDetails(Match match) {
        for (String userId : userIds(match)) {
            UserDetail detail = memoryUserDetails.computeIfAbsent(userId, UserDetail::new);
            applyResult(detail, userId, match);
        }
    }

    private void updateMongoDetails(Match match) {
        for (String userId : userIds(match)) {
            UserDetail detail = mongo.findById(userId, UserDetail.class);
            if (detail == null) detail = new UserDetail(userId);
            applyResult(detail, userId, match);
            mongo.save(detail);
            memoryUserDetails.put(userId, detail);
        }
    }

    private static void applyResult(UserDetail detail, String userId, Match match) {
        detail.totalGames++;
        if (match.winner == null) detail.draws++;
        else if (match.winner.equals(userId)) detail.wins++;
        else detail.losses++;
    }

    @Override public Map<String, Double> allScores() {
        Map<String, Double> result = new HashMap<>();
        Map<String, UserDetail> details = new HashMap<>(memoryUserDetails);
        if (mongoAvailable) {
            try {
                for (UserDetail detail : mongo.findAll(UserDetail.class)) {
                    details.put(detail.userId, detail);
                    memoryUserDetails.put(detail.userId, detail);
                }
            } catch (Exception e) {
                log.warn("Lỗi tải thống kê user: {}", e.getMessage());
            }
        }
        for (UserDetail detail : details.values()) {
            result.put(detail.userId, Math.round((detail.wins + detail.draws * 0.5) * 10.0) / 10.0);
        }
        return result;
    }

    @Override public List<Map<String, Object>> leaderboard() {
        List<Match> matches = getMatches();
        Map<String, Score> scores = new HashMap<>();
        Set<String> userIds = new HashSet<>();
        for (Match match : matches) userIds.addAll(userIds(match));
        Map<String, User> users = usersById(userIds);

        for (Match match : matches) {
            Set<String> matchUserIds = userIds(match);
            if (matchUserIds.isEmpty()) continue;
            int moveCount = match.moves != null ? match.moves.size() : 0;

            for (String userId : matchUserIds) {
                User user = users.get(userId);
                String name = user == null || user.name == null ? "Người chơi" : user.name;
                Score sc = scores.computeIfAbsent(userId, id -> new Score(id, name));
                sc.played++;

                for (String opponentId : matchUserIds) {
                    if (!opponentId.equals(userId)) {
                        sc.opponents.add(opponentId);
                    }
                }

                if (userId.equals(match.winner)) {
                    sc.wins++;
                    sc.totalWinMoves += moveCount;
                } else if (match.winner == null) {
                    sc.draws++;
                } else {
                    sc.totalLossMoves += moveCount;
                }
            }
        }

        for (Score sc : scores.values()) {
            sc.computeMetrics(scores);
        }

        return scores.values().stream()
                .sorted((a, b) -> {
                    int c1 = Double.compare(b.score, a.score);
                    if (c1 != 0) return c1;
                    int c2 = Double.compare(b.avgOpponentScore, a.avgOpponentScore);
                    if (c2 != 0) return c2;
                    int c3 = Double.compare(a.avgWinMoves, b.avgWinMoves);
                    if (c3 != 0) return c3;
                    int c4 = Double.compare(b.avgLossMoves, a.avgLossMoves);
                    if (c4 != 0) return c4;
                    return Integer.compare(b.played, a.played);
                })
                .limit(20)
                .map(Score::asMap)
                .toList();
    }

    private void migrateLegacyIdentityData() {
        List<LegacyProfile> profiles = mongo.findAll(LegacyProfile.class, "profiles");
        Map<String, LegacyProfile> profilesById = new HashMap<>();
        for (LegacyProfile profile : profiles) profilesById.put(profile.id, profile);
        Map<String, String> userIdsByProfile = new HashMap<>();

        for (LegacyAccount account : mongo.findAll(LegacyAccount.class, "accounts")) {
            LegacyProfile profile = profilesById.get(account.profileId);
            String name = profile == null || profile.name == null ? account.username : profile.name;
            User user = mongo.findById(account.id, User.class);
            if (user == null) {
                user = new User(account.id, account.username, account.passwordHash, name);
                mongo.insert(user);
            }
            if (mongo.findById(user.id, UserDetail.class) == null) mongo.insert(new UserDetail(user.id));
            userIdsByProfile.put(account.profileId, account.id);
            rememberUser(user);
        }

        for (LegacyMatch legacy : mongo.findAll(LegacyMatch.class, "matches")) {
            if (legacy.id == null || !needsMatchPlayerMigration(legacy, userIdsByProfile)) continue;
            List<MatchPlayer> players = new ArrayList<>();
            if (legacy.players != null) {
                for (LegacyMatchPlayer player : legacy.players) {
                    boolean bot = Boolean.TRUE.equals(player.bot);
                    String playerId = bot ? "bot" : userIdsByProfile.getOrDefault(player.id, player.id);
                    if (!bot) {
                        LegacyProfile profile = profilesById.get(player.id);
                        ensureLegacyUser(playerId, player.name != null ? player.name
                                : profile == null ? null : profile.name);
                    }
                    players.add(new MatchPlayer(playerId, player.name, bot));
                }
            } else if (legacy.users != null) {
                for (String userId : legacy.users) {
                    User user = mongo.findById(userId, User.class);
                    players.add(new MatchPlayer(userId, user == null ? null : user.name, false));
                }
            }
            String winnerId = legacy.winner == null ? null : "bot".equals(legacy.winner)
                    ? "bot" : userIdsByProfile.getOrDefault(legacy.winner, legacy.winner);
            mongo.save(new Match(legacy.id, legacy.roomId, players, winnerId, legacy.reason,
                    migrateMoves(legacy.moves), legacy.at));
        }
        if (mongo.findById("user-details-backfill-v1", MigrationState.class, "schema_migrations") == null) {
            rebuildUserDetails();
            mongo.save(new MigrationState("user-details-backfill-v1"), "schema_migrations");
        }
    }

    private void ensureLegacyUser(String userId, String name) {
        if (userId == null || userId.isBlank()) return;
        User user = mongo.findById(userId, User.class);
        if (user == null) {
            String suffix = UUID.nameUUIDFromBytes(userId.getBytes(java.nio.charset.StandardCharsets.UTF_8))
                    .toString().replace("-", "").substring(0, 16);
            user = new User(userId, "legacy_" + suffix, null,
                    name == null || name.isBlank() ? "Người chơi" : name);
            mongo.insert(user);
        }
        if (mongo.findById(userId, UserDetail.class) == null) mongo.insert(new UserDetail(userId));
        rememberUser(user);
    }

    private void rebuildUserDetails() {
        Map<String, UserDetail> details = new HashMap<>();
        for (UserDetail detail : mongo.findAll(UserDetail.class)) {
            detail.totalGames = 0;
            detail.wins = 0;
            detail.losses = 0;
            detail.draws = 0;
            details.put(detail.userId, detail);
        }
        for (Match match : mongo.findAll(Match.class)) {
            for (String userId : userIds(match)) {
                UserDetail detail = details.computeIfAbsent(userId, UserDetail::new);
                applyResult(detail, userId, match);
            }
        }
        for (UserDetail detail : details.values()) {
            mongo.save(detail);
            memoryUserDetails.put(detail.userId, detail);
        }
    }

    private void importLegacy(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("Legacy history file not found: " + file);
        JsonNode root = json.readTree(Files.readString(file));
        for (JsonNode item : root.path("profiles")) {
            String id = item.path("id").asText();
            if (!id.isBlank()) ensureLegacyUser(id, item.path("name").asText("Người chơi"));
        }
        for (JsonNode item : root.path("matches")) {
            LegacyMatch match = json.treeToValue(item, LegacyMatch.class);
            if (match.id == null || mongo.exists(Query.query(Criteria.where("_id").is(match.id)), Match.class)) continue;
            List<MatchPlayer> players = new ArrayList<>();
            if (match.players != null) {
                for (LegacyMatchPlayer player : match.players) {
                    boolean bot = Boolean.TRUE.equals(player.bot);
                    String id = bot ? "bot" : player.id;
                    if (!bot) ensureLegacyUser(id, player.name);
                    players.add(new MatchPlayer(id, player.name, bot));
                }
            } else if (match.users != null) {
                for (String id : match.users) {
                    ensureLegacyUser(id, null);
                    players.add(new MatchPlayer(id, null, false));
                }
            }
            String winnerId = match.winner;
            mongo.insert(new Match(match.id, match.roomId, players, winnerId, match.reason,
                    migrateMoves(match.moves), match.at));
        }
    }

    private static class LegacyProfile {
        @Id public String id;
        public String name;
        public String tokenHash;
    }

    private static class LegacyAccount {
        @Id public String id;
        public String username;
        public String passwordHash;
        public String profileId;
    }

    private static class LegacyMatch {
        @Id public String id;
        public String roomId;
        public List<String> users;
        public List<LegacyMatchPlayer> players;
        public String winner;
        public String reason;
        public List<LegacyStoredMove> moves;
        public long at;
    }

    private static class LegacyMatchPlayer {
        public String id;
        public String name;
        public Boolean bot;
    }

    private static class LegacyMoveDocument {
        @Id public String id;
        public String matchId;
        public int sequence;
        public int index;
    }

    private static class LegacyMatchDetails {
        @Id public String id;
        public List<LegacyStoredMove> moves;
    }

    private static class LegacyMatchMoves {
        @Id public String id;
        public List<LegacyStoredMove> moves;
    }

    private static class LegacyStoredMove {
        public Integer step;
        public Integer index;
        public String symbol;
    }

    private static class MigrationState {
        @Id public String id;
        public MigrationState() {}
        MigrationState(String id) { this.id = id; }
    }

    private static final class Score {
        final String id;
        String name;
        int wins, draws, played;
        int totalWinMoves, totalLossMoves;
        final List<String> opponents = new ArrayList<>();
        double score;
        double avgOpponentScore;
        double avgWinMoves;
        double avgLossMoves;

        Score(String id, String name) { this.id = id; this.name = name; }

        void computeMetrics(Map<String, Score> allScores) {
            // Tiêu chí 1: Thắng 1đ, Hòa 0.5đ, Thua 0đ
            this.score = this.wins * 1.0 + this.draws * 0.5;

            // Tiêu chí 2: Trung bình điểm của các đối thủ đã gặp
            if (!opponents.isEmpty()) {
                double sum = 0.0;
                for (String oppId : opponents) {
                    Score opp = allScores.get(oppId);
                    if (opp != null) sum += (opp.wins * 1.0 + opp.draws * 0.5);
                }
                this.avgOpponentScore = sum / opponents.size();
            } else {
                this.avgOpponentScore = 0.0;
            }

            // Tiêu chí 3: Trung bình số nước đi trong các trận thắng (ít nước đi hơn thì giỏi hơn -> tăng dần)
            if (this.wins > 0) {
                this.avgWinMoves = (double) this.totalWinMoves / this.wins;
            } else {
                this.avgWinMoves = 999999.0;
            }

            // Tiêu chí 4: Trung bình số nước đi trong các trận thua (nhiều nước đi hơn thì dai hơn -> giảm dần)
            int losses = this.played - this.wins - this.draws;
            if (losses > 0) {
                this.avgLossMoves = (double) this.totalLossMoves / losses;
            } else {
                this.avgLossMoves = 0.0;
            }
        }

        Map<String, Object> asMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("name", name);
            m.put("score", Math.round(score * 10.0) / 10.0);
            m.put("wins", wins);
            m.put("draws", draws);
            m.put("losses", played - wins - draws);
            m.put("played", played);
            m.put("avgOpponentScore", Math.round(avgOpponentScore * 10.0) / 10.0);
            m.put("avgWinMoves", avgWinMoves >= 999999.0 ? 0.0 : Math.round(avgWinMoves * 10.0) / 10.0);
            m.put("avgLossMoves", Math.round(avgLossMoves * 10.0) / 10.0);
            return m;
        }
    }
}
