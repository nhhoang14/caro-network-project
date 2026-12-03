package com.caroclub.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.caroclub.model.Match;
import com.caroclub.model.MatchMove;
import com.caroclub.model.MatchPlayer;
import com.caroclub.model.User;
import com.caroclub.model.UserDetail;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

class MongoHistoryStoreTest {
    @Test
    void storesMatchMovesInsideMatchWithSequentialSteps() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.executeCommand(anyString())).thenReturn(new Document("ok", 1));
        when(mongo.exists(any(Query.class), eq(Match.class))).thenReturn(false);
        when(mongo.find(any(Query.class), eq(Match.class))).thenReturn(List.of());
        MongoHistoryStore history = new MongoHistoryStore(mongo, new ObjectMapper(), "");
        List<MatchMove> moves = List.of(new MatchMove(1, 3), new MatchMove(2, 4));
        history.rememberUser(new User("player-1", "an", null, "An"));

        history.record(new Match("match-1", "room-1", List.of(new MatchPlayer("player-1", "An", false)),
                "player-1", "five", moves, 100L));

        ArgumentCaptor<Match> matchCaptor = ArgumentCaptor.forClass(Match.class);
        verify(mongo).insert(matchCaptor.capture());
        assertEquals("player-1", matchCaptor.getValue().players.getFirst().id);
        assertEquals(moves, matchCaptor.getValue().moves);
        assertEquals("X", matchCaptor.getValue().moves.get(0).symbol());
        assertEquals("O", matchCaptor.getValue().moves.get(1).symbol());
        JsonNode serializedMove = new ObjectMapper().valueToTree(matchCaptor.getValue().moves.get(0));
        assertTrue(serializedMove.path("symbol").isMissingNode());

        ArgumentCaptor<UserDetail> detailCaptor = ArgumentCaptor.forClass(UserDetail.class);
        verify(mongo).save(detailCaptor.capture());
        assertEquals(1, detailCaptor.getValue().totalGames);
        assertEquals(1, detailCaptor.getValue().wins);
    }

    @Test
    void personalHistoryResolvesDisplayNamesWithoutReturningCredentials() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.executeCommand(anyString())).thenReturn(new Document("ok", 1));
        Match match = new Match("match-2", "room-2", List.of(new MatchPlayer("player-2", "Binh", false),
                new MatchPlayer("bot", "Caro Bot", true)), "bot", "five",
                List.of(new MatchMove(1, 7)), 200L);
        when(mongo.find(any(Query.class), eq(Match.class))).thenReturn(List.of(match));
        when(mongo.find(any(Query.class), eq(User.class)))
                .thenReturn(List.of(new User("player-2", "player", "secret-hash", "Binh")));

        MongoHistoryStore history = new MongoHistoryStore(mongo, new ObjectMapper(), "");
        var result = history.personal("player-2");

        assertEquals(1, result.size());
        assertEquals("Binh", ((List<?>) result.getFirst().get("players")).stream()
                .map(item -> ((java.util.Map<?, ?>) item).get("name")).findFirst().orElseThrow());
        assertEquals(true, ((java.util.Map<?, ?>) ((List<?>) result.getFirst().get("players")).getLast()).get("bot"));
        assertFalse(result.getFirst().containsKey("users"));
        assertFalse(result.getFirst().containsKey("passwordHash"));
    }

    @Test
    void doesNotPersistMatchWhenXHasNoUserId() {
        MongoTemplate mongo = mock(MongoTemplate.class);
        when(mongo.executeCommand(anyString())).thenReturn(new Document("ok", 1));
        MongoHistoryStore history = new MongoHistoryStore(mongo, new ObjectMapper(), "");

        history.record(new Match("guest-match", "room", List.of(
                new MatchPlayer(null, "Guest", false),
                new MatchPlayer("bot", "Caro Bot", true)), "bot", "resign", List.of(), 100L));

        verify(mongo, org.mockito.Mockito.never()).insert(any(Match.class));
    }
}
