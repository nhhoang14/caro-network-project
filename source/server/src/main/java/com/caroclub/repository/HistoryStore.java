package com.caroclub.repository;

import com.caroclub.model.Match;
import com.caroclub.model.User;
import java.util.List;
import java.util.Map;

public interface HistoryStore {
    void rememberUser(User user);
    void renameUser(String userId, String name);
    void record(Match match);
    List<Map<String, Object>> personal(String userId);
    List<Map<String, Object>> leaderboard();
    default Map<String, Double> allScores() { return Map.of(); }
}

