package com.caroclub.service;

import com.caroclub.model.User;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Keeps queue policy out of the room/game command handler. */
final class MatchmakingQueue {
    private final Set<User> waiting = new LinkedHashSet<>();

    boolean contains(User user) { return waiting.contains(user); }
    boolean remove(User user) { return waiting.remove(user); }
    void add(User user) { waiting.add(user); }
    int size() { return waiting.size(); }

    User findOpponent(User user, Predicate<User> eligible) {
        return waiting.stream()
                .filter(candidate -> candidate.online()
                        && !candidate.id.equals(user.id)
                        && eligible.test(candidate))
                .findFirst()
                .orElse(null);
    }
}
