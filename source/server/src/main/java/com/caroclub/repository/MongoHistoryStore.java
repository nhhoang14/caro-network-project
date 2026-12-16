package com.caroclub.repository;

import com.caroclub.model.Match;
import com.caroclub.model.MatchPlayer;
import com.caroclub.model.User;
import com.caroclub.model.UserDetail;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

@Repository
public class MongoHistoryStore {
    public static final int LIMIT = 5000;
    private static final Logger log = LoggerFactory.getLogger(MongoHistoryStore.class);
    private final MongoTemplate mongo;

    public MongoHistoryStore(MongoTemplate mongo, ObjectMapper json,
            @Value("${caro.legacy-history-file:}") String legacyFile) {
        this.mongo = mongo;
        new LegacyMigration(mongo, json).run(legacyFile);
    }

    public List<Match> recent() {
        return mongo.find(new Query().with(Sort.by(Sort.Direction.DESC, "at", "_id")).limit(LIMIT), Match.class);
    }

    public Map<String, String> names(Set<String> ids) {
        Map<String, String> names = new HashMap<>();
        if (ids.isEmpty()) return names;
        Query query = Query.query(Criteria.where("_id").in(ids));
        query.fields().include("name");
        for (User user : mongo.find(query, User.class)) {
            if (user.name != null) names.put(user.id, user.name);
        }
        return names;
    }

    public void renameUser(String userId, String name) {
        var result = mongo.updateFirst(byId(userId), Update.update("name", name), User.class);
        if (result.getMatchedCount() == 0) throw new IllegalStateException("Không tìm thấy tài khoản.");
    }

    public boolean record(Match match) {
        try {
            mongo.insert(match);
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
        // The match is authoritative. A failed counter update must not hide a saved replay.
        try {
            var counters = mongo.bulkOps(BulkOperations.BulkMode.UNORDERED, UserDetail.class);
            for (MatchPlayer player : match.players) {
                if (player.bot || player.id == null) continue;
                String field = match.winner == null ? "draws" : player.id.equals(match.winner) ? "wins" : "losses";
                counters.upsert(byId(player.id), new Update().inc("totalGames", 1).inc(field, 1));
            }
            counters.execute();
        } catch (org.springframework.dao.DataAccessException e) {
            log.error("Đã lưu ván {} nhưng chưa cập nhật đủ thống kê tài khoản.", match.id, e);
        }
        return true;
    }

    public void removeExpired(String matchId) {
        try { mongo.remove(byId(matchId), Match.class); }
        catch (org.springframework.dao.DataAccessException e) { log.warn("Chưa xóa được ván cũ {}.", matchId, e); }
    }

    private static Query byId(String id) {
        return Query.query(Criteria.where("_id").is(id));
    }
}
