package com.caroclub.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class GameRules {
    public static final int SIZE = 15;
    public static final int CELL_COUNT = SIZE * SIZE;
    private static final int[][] AXES = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};

    private GameRules() {}

    public static List<String> emptyBoard() {
        return new ArrayList<>(Collections.nCopies(CELL_COUNT, null));
    }

    /** Five or more consecutive stones win, including lines blocked at both ends. */
    public static List<Integer> winningLine(List<String> board, int index, String symbol) {
        int row = index / SIZE, col = index % SIZE;
        for (int[] axis : AXES) {
            List<Integer> line = new ArrayList<>();
            line.add(index);
            for (int direction : new int[] {-1, 1}) {
                int r = row + axis[0] * direction, c = col + axis[1] * direction;
                while (r >= 0 && r < SIZE && c >= 0 && c < SIZE && symbol.equals(board.get(r * SIZE + c))) {
                    line.add(r * SIZE + c);
                    r += axis[0] * direction;
                    c += axis[1] * direction;
                }
            }
            if (line.size() >= 5) return line;
        }
        return List.of();
    }

    public static int chooseBotMove(List<String> board) {
        return chooseBotMove(board, "O");
    }

    /** A lightweight practice opponent: win, block, then develop nearby lines. */
    public static int chooseBotMove(List<String> board, String symbol) {
        String botSymbol = symbol == null ? "O" : symbol;
        String opponent = "X".equals(botSymbol) ? "O" : "X";
        List<String> workingBoard = new ArrayList<>(board);
        List<Integer> available = new ArrayList<>();
        for (int i = 0; i < workingBoard.size(); i++) {
            if (workingBoard.get(i) == null) available.add(i);
        }
        if (available.size() == CELL_COUNT) return CELL_COUNT / 2;
        if (available.isEmpty()) return -1;

        for (String side : new String[] {botSymbol, opponent}) {
            for (int i : available) {
                workingBoard.set(i, side);
                boolean wins = !winningLine(workingBoard, i, side).isEmpty();
                workingBoard.set(i, null);
                if (wins) return i;
            }
        }

        int center = SIZE / 2;
        double best = Double.NEGATIVE_INFINITY;
        int choice = available.getFirst();
        for (int i : available) {
            int row = i / SIZE, col = i % SIZE;
            double score = center - Math.max(Math.abs(row - center), Math.abs(col - center));
            for (String side : new String[] {botSymbol, opponent}) {
                for (int[] axis : AXES) {
                    int count = 0, open = 0;
                    for (int dir : new int[] {-1, 1}) {
                        int r = row + axis[0] * dir, c = col + axis[1] * dir;
                        while (r >= 0 && r < SIZE && c >= 0 && c < SIZE && side.equals(workingBoard.get(r * SIZE + c))) {
                            count++;
                            r += axis[0] * dir;
                            c += axis[1] * dir;
                        }
                        if (r >= 0 && r < SIZE && c >= 0 && c < SIZE && workingBoard.get(r * SIZE + c) == null) {
                            open++;
                        }
                    }
                    if (open > 0) {
                        score += Math.pow(10, count) * open * (side.equals(botSymbol) ? 1.1 : 1.0);
                    }
                }
            }
            if (score > best) {
                best = score;
                choice = i;
            }
        }
        return choice;
    }
}
