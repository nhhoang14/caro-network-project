import type { Move, Room, Stone } from "../types";

export function boardAtStep(moves: Move[], step: number, size: number) {
  const board = Array<Stone>(size * size).fill(null);
  moves.slice(0, step).forEach((move, index) => {
    if (move.index >= 0 && move.index < board.length) {
      board[move.index] = (move.step || index + 1) % 2 === 1 ? "X" : "O";
    }
  });
  return board;
}

export function position(index: number, size: number) {
  return String.fromCharCode(65 + (index % size)) + (Math.floor(index / size) + 1);
}

// A chat message also contains the entire room. Preserve unchanged board data
// so React can skip rebuilding the cells on these snapshots.
export function reuseBoard(previous: Room | null, next: Room): Room {
  if (!previous || previous.round !== next.round || previous.moves.length !== next.moves.length) {
    return next;
  }

  const sameMoves = next.moves.every(
    (move, i) => move.index === previous.moves[i].index && move.step === previous.moves[i].step,
  );
  const sameLine =
    previous.line.length === next.line.length && next.line.every((cell, i) => cell === previous.line[i]);
  const sameBoard =
    previous.board.length === next.board.length &&
    next.board.every((stone, i) => stone === previous.board[i]);
  if (!sameMoves || !sameLine || !sameBoard) return next;
  return { ...next, moves: previous.moves, board: previous.board, line: previous.line };
}
