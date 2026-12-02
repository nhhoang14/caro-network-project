package com.caroclub;

import static org.junit.jupiter.api.Assertions.*;

import com.caroclub.service.GameRules;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class GameRulesTest {
    @Test void detectsHorizontalVerticalAndBothDiagonalWinsAtBoardEdges() {
        int[][] lines = {
            {0, 1, 2, 3, 4},
            {0, 15, 30, 45, 60},
            {0, 16, 32, 48, 64},
            {14, 28, 42, 56, 70}
        };
        for (int[] line : lines) {
            List<String> board = GameRules.emptyBoard();
            for (int index : line) board.set(index, "X");
            List<Integer> winning = GameRules.winningLine(board, line[2], "X");
            assertEquals(5, winning.size());
            for (int index : line) assertTrue(winning.contains(index));
        }
    }

    @Test void doesNotWrapRowsOrCountFourStonesAsWin() {
        List<String> board = GameRules.emptyBoard();
        for (int index : new int[] {13, 14, 15, 16, 17}) board.set(index, "O");
        assertTrue(GameRules.winningLine(board, 15, "O").isEmpty());

        List<String> four = GameRules.emptyBoard();
        for (int index = 0; index < 4; index++) four.set(index, "X");
        assertTrue(GameRules.winningLine(four, 2, "X").isEmpty());
    }

    @Test void sixStonesAndFiveBlockedAtBothEndsAreWinningLines() {
        List<String> board = GameRules.emptyBoard();
        for (int index : new int[] {16, 17, 18, 19, 20}) board.set(index, "X");
        board.set(15, "O");
        board.set(21, "O");
        assertEquals(5, GameRules.winningLine(board, 18, "X").size());
        board.set(21, "X");
        assertEquals(6, GameRules.winningLine(board, 18, "X").size());
    }

    @Test void botWinsBlocksAndNeverMutatesBoard() {
        assertEquals(GameRules.CELL_COUNT / 2, GameRules.chooseBotMove(GameRules.emptyBoard()));
        for (String symbol : new String[] {"O", "X"}) {
            List<String> board = GameRules.emptyBoard();
            for (int index = 0; index < 4; index++) board.set(index, symbol);
            List<String> before = new ArrayList<>(board);
            assertEquals(4, GameRules.chooseBotMove(board));
            assertEquals(before, board);
        }
        assertEquals(-1, GameRules.chooseBotMove(Collections.nCopies(GameRules.CELL_COUNT, "X")));
    }
}
