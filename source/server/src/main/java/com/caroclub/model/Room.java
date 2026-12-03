package com.caroclub.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** In-memory state for a room and its current Caro round. */
public class Room {
    public String id, round = UUID.randomUUID().toString(), turn = "X", status = "waiting", winner, reason;
    public boolean bot, isPrivate = true;
    public List<User> players = new ArrayList<>();
    public Set<User> spectators = new LinkedHashSet<>();
    public List<String> board = new ArrayList<>(java.util.Collections.nCopies(225, null));
    public List<MatchMove> moves = new ArrayList<>();
    public List<Integer> line = List.of();
    public Long deadline, remaining, botMoveAt, turnStartedAt;
    public long totalRemainingX = 300_000L, totalRemainingO = 300_000L;
    public List<Map<String, Object>> messages = new ArrayList<>();
    public Set<String> rematch = new LinkedHashSet<>();
    public String drawOfferedBy;
    public List<Map<String, Object>> finalPlayers;
}
