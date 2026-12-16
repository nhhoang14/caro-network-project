package com.caroclub.service;

import com.caroclub.model.Match;
import com.caroclub.model.MatchPlayer;
import com.caroclub.repository.MongoHistoryStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/** One writer updates the recent matches. Readers only see completed, immutable snapshots. */
@Service
public class StatsService {
    private static final Comparator<Match> NEWEST = Comparator.comparingLong((Match m) -> m.at)
            .thenComparing(m -> m.id).reversed();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ArrayNode EMPTY = JSON.createArrayNode();
    private final MongoHistoryStore store;
    private final TreeSet<Match> matches = new TreeSet<>(NEWEST);
    private final Map<String, PlayerStats> players = new HashMap<>();
    private final Map<String, String> names = new HashMap<>();
    private final Map<String, ArrayNode> histories = new HashMap<>();
    private volatile Snapshot current;

    record Snapshot(Map<String, Double> points, JsonNode leaderboard, Map<String, ArrayNode> histories) {
        ObjectNode message(String id) {
            ObjectNode message = JSON.createObjectNode().put("type", "stats");
            message.set("leaderboard", leaderboard);
            message.set("history", id == null ? EMPTY : histories.getOrDefault(id, EMPTY));
            return message;
        }
    }

    public StatsService(MongoHistoryStore store) {
        this.store = store;
        for (Match match : store.recent()) add(match);
        names.putAll(store.names(Set.copyOf(players.keySet())));
        publish(players.keySet());
    }

    Snapshot snapshot() { return current; }

    private void add(Match match) {
        if (match.players == null) return;
        if (match.moves == null) match.moves = List.of();
        matches.add(match);
        for (MatchPlayer p : match.players) {
            if (p.bot || p.id == null) continue;
            names.putIfAbsent(p.id, p.name == null ? "Người chơi" : p.name);
            PlayerStats player = players.computeIfAbsent(p.id, PlayerStats::new);
            if (player.games.add(match)) player.applyResult(match, 1);
        }
    }

    synchronized void record(Match match) {
        if (!store.record(match)) return;
        add(match);
        Set<String> changed = ids(match);
        if (matches.size() > MongoHistoryStore.LIMIT) {
            Match oldest = matches.pollLast();
            for (String id : ids(oldest)) {
                PlayerStats player = players.get(id);
                player.games.remove(oldest);
                player.applyResult(oldest, -1);
                if (player.games.isEmpty()) {
                    players.remove(id);
                    names.remove(id);
                }
                changed.add(id);
            }
            store.removeExpired(oldest.id);
        }
        publish(changed);
    }

    synchronized void rename(String id, String name) {
        store.renameUser(id, name);
        names.put(id, name);
        PlayerStats player = players.get(id);
        if (player == null) return;
        Set<String> changed = new HashSet<>();
        for (Match match : player.games) changed.addAll(ids(match));
        publish(changed);
    }

    private static Set<String> ids(Match match) {
        Set<String> result = new HashSet<>();
        for (MatchPlayer p : match.players) if (!p.bot && p.id != null) result.add(p.id);
        return result;
    }

    private void publish(Set<String> changed) {
        Map<String, JsonNode> views = new HashMap<>();
        for (String id : changed) {
            PlayerStats player = players.get(id);
            if (player == null) {
                histories.remove(id);
                continue;
            }
            ArrayNode history = JSON.createArrayNode();
            player.games.stream().limit(30).forEach(match ->
                    history.add(views.computeIfAbsent(match.id, key -> view(match))));
            histories.put(id, history);
        }
        Map<String, Double> points = new HashMap<>();
        for (PlayerStats p : players.values()) points.put(p.id, p.points());
        // An opponent's new result can change a tie-break for a player who didn't play.
        for (PlayerStats p : players.values()) p.updateOpponentScore(points);
        List<PlayerStats> top = players.values().stream().sorted(PlayerStats.ORDER).limit(20).toList();
        ArrayNode table = JSON.createArrayNode();
        top.forEach(player -> table.add(player.line(names.get(player.id))));
        current = new Snapshot(Map.copyOf(points), table, Map.copyOf(histories));
    }

    private JsonNode view(Match match) {
        ObjectNode view = JSON.createObjectNode().put("id", match.id).put("winner", match.winner)
                .put("reason", match.reason).put("at", match.at);
        ArrayNode participants = view.putArray("players");
        for (MatchPlayer p : match.players) {
            participants.addObject().put("id", p.id).put("bot", p.bot)
                    .put("name", p.bot ? p.name : names.getOrDefault(p.id, p.name));
        }
        view.set("moves", JSON.valueToTree(match.moves));
        return view;
    }

    private static final class PlayerStats {
        static final Comparator<PlayerStats> ORDER = Comparator.comparingDouble(PlayerStats::points).reversed()
                .thenComparing(Comparator.comparingDouble((PlayerStats p) -> p.opponentScore).reversed())
                .thenComparingDouble(p -> p.winMoves)
                .thenComparing(Comparator.comparingDouble((PlayerStats p) -> p.lossMoves).reversed())
                .thenComparingInt(p -> -p.games.size()).thenComparing(p -> p.id);
        final String id;
        final TreeSet<Match> games = new TreeSet<>(NEWEST);
        final Map<String, Integer> opponents = new HashMap<>();
        int wins, draws, losses, totalWinMoves, totalLossMoves;
        double winMoves, lossMoves, opponentScore;

        PlayerStats(String id) { this.id = id; }

        double points() {
            double points = 0;
            for (Match match : games.descendingSet()) {
                if (match.winner == null) points += 0.5;
                else if (id.equals(match.winner)) points += 1;
                else points = Math.max(0, points - 1);
            }
            return points;
        }

        // +1 for a completed game and -1 when it leaves the recent-match window.
        void applyResult(Match match, int delta) {
            for (MatchPlayer p : match.players) {
                if (p.bot || p.id == null || id.equals(p.id)) continue;
                if (opponents.merge(p.id, delta, Integer::sum) == 0) opponents.remove(p.id);
            }
            if (match.winner == null) draws += delta;
            else if (id.equals(match.winner)) {
                wins += delta;
                totalWinMoves += delta * match.moves.size();
            } else {
                losses += delta;
                totalLossMoves += delta * match.moves.size();
            }
            winMoves = wins == 0 ? Double.POSITIVE_INFINITY : (double) totalWinMoves / wins;
            lossMoves = losses == 0 ? 0 : (double) totalLossMoves / losses;
        }

        void updateOpponentScore(Map<String, Double> points) {
            double sum = 0;
            int count = 0;
            for (var entry : opponents.entrySet()) {
                sum += points.get(entry.getKey()) * entry.getValue();
                count += entry.getValue();
            }
            opponentScore = count == 0 ? 0 : sum / count;
        }

        ObjectNode line(String name) {
            return JSON.createObjectNode().put("id", id).put("name", name).put("score", points())
                    .put("wins", wins).put("draws", draws).put("losses", losses).put("played", games.size())
                    .put("avgWinMoves", wins == 0 ? 0 : rounded(winMoves))
                    .put("avgLossMoves", rounded(lossMoves));
        }

        private static double rounded(double value) { return Math.round(value * 10) / 10.0; }
    }
}
