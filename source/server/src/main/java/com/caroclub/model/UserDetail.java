package com.caroclub.model;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

@Document("userdetails")
public class UserDetail {
    @Id public String userId;
    public int elo;
    public int peakElo;
    public int totalGames;
    public int wins;
    public int losses;
    public int draws;

    public UserDetail() {}

    public UserDetail(String userId) {
        this.userId = userId;
    }
}
