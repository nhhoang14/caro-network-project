package com.caroclub.model;

/** One numbered move and its board position. */
public record MatchMove(int step, int index) {
    public String symbol() {
        return step % 2 == 1 ? "X" : "O";
    }
}
