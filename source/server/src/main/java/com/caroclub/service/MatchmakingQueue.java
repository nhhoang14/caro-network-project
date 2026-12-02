package com.caroclub.service;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Keeps queue policy out of the room/game command handler. */
final class MatchmakingQueue {
    private final Set<RoomService.User> waiting = new LinkedHashSet<>();

    boolean contains(RoomService.User user) { return waiting.contains(user); }
    boolean remove(RoomService.User user) { return waiting.remove(user); }
    void add(RoomService.User user) { waiting.add(user); }
    int size() { return waiting.size(); }

    RoomService.User findOpponent(RoomService.User user, Predicate<RoomService.User> eligible) {
        return waiting.stream()
                .filter(candidate -> candidate.online()
                        && !candidate.id.equals(user.id)
                        && !candidate.profile.profile().id.equals(user.profile.profile().id)
                        && eligible.test(candidate))
                .findFirst()
                .orElse(null);
    }
}
