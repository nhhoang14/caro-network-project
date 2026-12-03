package com.caroclub.model;

import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("matches")
public class Match {
    @Id public String id;
    public String roomId;
    public List<MatchPlayer> players;
    public String winner;
    public String reason;
    public List<MatchMove> moves;
    @Indexed public long at;

    public Match() {}
    public Match(String id, String roomId, List<MatchPlayer> players, String winner, String reason, List<MatchMove> moves, long at) {
        this.id = id;
        this.roomId = roomId;
        this.players = players;
        this.winner = winner;
        this.reason = reason;
        this.moves = moves;
        this.at = at;
    }
}
