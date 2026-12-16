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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.domain.Sort;

/** Imports pre-users accounts and move documents once, before the live cache is built. */
final class LegacyMigration {
    private static final Logger log = LoggerFactory.getLogger(LegacyMigration.class);
    private final MongoTemplate mongo;
    private final ObjectMapper json;

    LegacyMigration(MongoTemplate mongo, ObjectMapper json) {
        this.mongo = mongo;
        this.json = json;
    }

    void run(String legacyFile) {
        String key = "embedded-moves-v2";
        if (mongo.findById(key, MigrationState.class, "schema_migrations") == null) {
            migrateLegacyIdentityData();
            migrateMovesInDatabase(mongo.findAll(Match.class));
            mongo.save(new MigrationState(key), "schema_migrations");
        }
        if (legacyFile == null || legacyFile.isBlank()) return;
        try { importLegacy(Path.of(legacyFile)); }
        catch (IOException e) { log.warn("Không đọc được tệp lịch sử cũ.", e); }
    }

    private void migrateMovesInDatabase(List<Match> matches) {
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
            unresolved.add(match);
        }
        if (!unresolved.isEmpty()) loadLegacyMoves(unresolved);
    }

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

    private static boolean needsMatchPlayerMigration(LegacyMatch match, Map<String, String> userIdsByProfile) {
        if (match.players == null) return match.users != null;
        return match.players.stream().anyMatch(player -> player.bot == null
                || userIdsByProfile.containsKey(player.id)
                        && !player.id.equals(userIdsByProfile.get(player.id)));
    }

    private static void applyResult(UserDetail detail, String userId, Match match) {
        detail.totalGames++;
        if (match.winner == null) detail.draws++;
        else if (match.winner.equals(userId)) detail.wins++;
        else detail.losses++;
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

}
