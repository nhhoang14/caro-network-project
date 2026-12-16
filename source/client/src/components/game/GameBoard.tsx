import { memo, type CSSProperties } from "react";
import type { Room } from "../../types";
import { boardAtStep, position } from "../../lib/board";
import { Mark } from "../common/Icon";

function computeStarCells(size: number) {
  const center = Math.floor((size * size) / 2);
  if (size < 9) return new Set([center]);
  const edge = size >= 13 ? 3 : 2;
  const far = size - 1 - edge;
  return new Set([edge * size + edge, edge * size + far, center, far * size + edge, far * size + far]);
}

type BoardProps = {
  board: Room["board"];
  moves: Room["moves"];
  line: Room["line"];
  size: number;
  canMove: boolean;
  mySymbol: "X" | "O";
  reviewStep: number | null;
  onMove: (index: number) => void;
  onSelectStep: (step: number | null) => void;
};

function GameBoard({
  board,
  moves,
  line,
  size,
  canMove,
  mySymbol,
  reviewStep,
  onMove,
  onSelectStep,
}: BoardProps) {
  const centerCell = Math.floor((size * size) / 2);
  const starCells = computeStarCells(size);
  const isReviewing = reviewStep !== null;
  const shownMoveCount = reviewStep ?? moves.length;
  const displayBoard = isReviewing ? boardAtStep(moves, reviewStep, size) : board;
  const lastMove = moves[shownMoveCount - 1]?.index;
  const shownLine = shownMoveCount < moves.length ? [] : line;
  const boardCanMove = canMove && !isReviewing;
  function boardKeyboard(event: React.KeyboardEvent<HTMLButtonElement>, index: number) {
    const delta: Record<string, number> = {
      ArrowLeft: -1,
      ArrowRight: 1,
      ArrowUp: -size,
      ArrowDown: size,
    };
    if (event.key in delta) {
      event.preventDefault();
      const next = Math.max(0, Math.min(size * size - 1, index + delta[event.key]));
      document.querySelector<HTMLButtonElement>(`[data-cell="${next}"]`)?.focus();
    }
  }

  return (
    <div className="board-area" style={{ "--board-size": size } as CSSProperties}>
      <div className="board-coordinate-top">
        <span />
        {Array.from({ length: size }, (_, index) => (
          <span key={index}>{String.fromCharCode(65 + index)}</span>
        ))}
      </div>
      <div className="board-with-labels">
        <div className="board-coordinate-side">
          {Array.from({ length: size }, (_, index) => (
            <span key={index}>{index + 1}</span>
          ))}
        </div>
        <div
          className={`board ${boardCanMove ? "playable" : ""}`}
          role="group"
          aria-label={`Bàn cờ ${size} hàng, ${size} cột. Dùng phím mũi tên để di chuyển, Enter để đánh.`}
        >
          {displayBoard.map((stone, index) => (
            <button
              key={index}
              data-cell={index}
              tabIndex={index === (lastMove ?? centerCell) ? 0 : -1}
              aria-label={`${position(index, size)}${stone ? `: ${stone}` : ": trống"}`}
              aria-disabled={Boolean(stone) || !boardCanMove}
              className={`cell ${stone ? "occupied" : ""} ${shownLine.includes(index) ? "winning" : ""} ${lastMove === index ? "last-move" : ""} ${index === centerCell && !shownMoveCount ? "center-cell" : ""}`}
              onClick={() => {
                if (isReviewing) {
                  onSelectStep(null);
                  return;
                }
                if (!stone && boardCanMove) onMove(index);
              }}
              onKeyDown={(event) => boardKeyboard(event, index)}
            >
              {stone ? <Mark symbol={stone} /> : <span className={`ghost ghost-${mySymbol.toLowerCase()}`} />}
              {starCells.has(index) && !stone && <span className="board-star" />}
            </button>
          ))}
        </div>
      </div>
    </div>
  );
}

export default memo(GameBoard);
