package com.caroclub.model;

public class MatchPlayer {
    public String id;
    public String name;
    public boolean bot;

    public MatchPlayer() {}

    public MatchPlayer(String id, String name, boolean bot) {
        this.id = id;
        this.name = name;
        this.bot = bot;
    }
}
