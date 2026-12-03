import type { CSSProperties, KeyboardEvent } from "react";
import type { Room } from "../types";
import { Icon, Mark } from "./GamePrimitives";

type GameCardProps = {
  room: Room;
  isOnline: boolean;
  isSpectator: boolean;
  me: string;
  displayName: string;
  paused: boolean;
  myTurn: boolean;
  canMove: boolean;
  remaining: number;
  now: number;
  clockOffset: number;
  mySymbol: "X" | "O";
  sound: boolean;
  onMove: (index: number) => void;
  onBoardKeyDown: (event: KeyboardEvent<HTMLButtonElement>, index: number) => void;
  onToggleSound: () => void;
  reviewStep?: number | null;
  onExitReview?: () => void;
};

function computeStarCells(size: number) {
  const center = Math.floor((size * size) / 2);
  if (size < 9) return new Set([center]);
  const edge = size >= 13 ? 3 : 2;
  const far = size - 1 - edge;
  return new Set([
    edge * size + edge,
    edge * size + far,
    center,
    far * size + edge,
    far * size + far,
  ]);
}

function formatClock(ms: number) {
  const totalSeconds = Math.max(0, Math.ceil(ms / 1000));
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return `${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}

export default function GameCard({
  room,
  isOnline,
  isSpectator,
  me,
  displayName,
  paused,
  myTurn,
  canMove,
  remaining,
  now,
  clockOffset,
  mySymbol,
  sound,
  onMove,
  onBoardKeyDown,
  onToggleSound,
  reviewStep = null,
  onExitReview,
}: GameCardProps) {
  const size = room.size || Math.round(Math.sqrt(room.board.length)) || 15;
  const centerCell = Math.floor((size * size) / 2);
  const starCells = computeStarCells(size);
  const isReviewing = reviewStep !== null;
  const shownMoveCount = isReviewing ? reviewStep : room.moves.length;
  const displayBoard = isReviewing
    ? (() => {
        const snapshot = Array<"X" | "O" | null>(size * size).fill(null);
        room.moves.slice(0, reviewStep).forEach((move, idx) => {
          const symbol = (move.step || idx + 1) % 2 === 1 ? "X" : "O";
          if (move.index >= 0 && move.index < snapshot.length) {
            snapshot[move.index] = symbol;
          }
        });
        return snapshot;
      })()
    : room.board;
  const lastMove = isReviewing
    ? room.moves[reviewStep - 1]?.index
    : room.moves.at(-1)?.index;
  const shownLine = isReviewing && reviewStep < room.moves.length ? [] : room.line;
  const boardCanMove = canMove && !isReviewing;

  return (
    <section className="game-card" aria-label="Khu vực chơi cờ">
      <div className="player-strip">
        {[0, 1].map((index) => {
          const player = room.players[index];
          const symbol = index === 0 ? "X" : "O";
          const isTurn = room.turn === symbol && room.status === "playing";
          const baseTotal = index === 0 ? (room.totalRemainingX ?? 300_000) : (room.totalRemainingO ?? 300_000);
          const activeTurn = isOnline && isTurn && !paused;
          const turnElapsedMs = activeTurn && room.turnStartedAt != null
            ? Math.max(0, now + clockOffset - room.turnStartedAt)
            : 0;
          const elapsedSeconds = Math.floor(turnElapsedMs / 1000);
          const displayedTotalSeconds = Math.max(
            0,
            Math.ceil(baseTotal / 1000) - elapsedSeconds,
          );
          const totalLeftMs = displayedTotalSeconds * 1000;
          const turnDurationSeconds = room.deadline != null && room.turnStartedAt != null
            ? Math.ceil((room.deadline - room.turnStartedAt) / 1000)
            : Math.min(30, remaining);
          const turnSeconds = Math.max(
            0,
            turnDurationSeconds - (activeTurn ? elapsedSeconds : 0),
          );
          return (
            <div key={index} className={`player ${isTurn ? "current" : ""}`}>
              <div className={`player-avatar ${index === 1 ? "teal" : ""}`}>
                {player?.id === "bot" ? <Icon name="bot" size={23} /> : (player?.name || "?").charAt(0).toUpperCase()}
                <span className={player?.online ? "online-dot" : "offline-dot"} />
              </div>
              <div className="player-info">
                <strong>
                  {player?.id === me ? displayName || "Bạn" : player?.name || "Đang chờ đối thủ"}
                  {player?.id === me && <small> BẠN</small>}
                </strong>
                <span>
                  {!player
                    ? "Mời một người bạn tham gia"
                    : !player.online
                      ? "Đang mất kết nối"
                      : isOnline
                        ? room.status === "finished"
                          ? `${room.winner === player.id ? "Chiến thắng" : "Đã kết thúc"} · ${formatClock(baseTotal)}`
                          : isTurn
                            ? (
                              <span className={`player-clock-inline ${paused ? "paused" : turnSeconds <= 10 || totalLeftMs <= 30_000 ? "urgent" : ""}`}>
                                {formatClock(totalLeftMs)} · {paused ? "Tạm dừng" : `${turnSeconds}s`}
                              </span>
                            )
                            : (
                              <span className={`player-clock-inline ${totalLeftMs <= 30_000 ? "urgent" : ""}`}>
                                {formatClock(totalLeftMs)}
                              </span>
                            )
                        : room.status === "finished"
                          ? room.winner === player.id ? "Người chiến thắng" : "Đã kết thúc"
                          : isTurn
                            ? index === 1 ? "Đang suy nghĩ…" : "Đang đến lượt"
                            : "Sẵn sàng"}
                </span>
              </div>
              <Mark symbol={symbol} small />
            </div>
          );
        })}
        <span className="versus">VS</span>
      </div>

      <div className="board-area" style={{ "--board-size": size } as CSSProperties}>
        <div className="board-coordinate-top">
          <span />
          {Array.from({ length: size }, (_, index) => <span key={index}>{String.fromCharCode(65 + index)}</span>)}
        </div>
        <div className="board-with-labels">
          <div className="board-coordinate-side">
            {Array.from({ length: size }, (_, index) => <span key={index}>{index + 1}</span>)}
          </div>
          <div className={`board ${boardCanMove ? "playable" : ""}`} role="group" aria-label={`Bàn cờ ${size} hàng, ${size} cột. Dùng phím mũi tên để di chuyển, Enter để đánh.`}>
            {displayBoard.map((stone, index) => (
              <button
                key={index}
                data-cell={index}
                tabIndex={index === (lastMove ?? centerCell) ? 0 : -1}
                aria-label={`${String.fromCharCode(65 + (index % size))}${Math.floor(index / size) + 1}${stone ? `: ${stone}` : ": trống"}`}
                aria-disabled={Boolean(stone) || !boardCanMove}
                className={`cell ${stone ? "occupied" : ""} ${shownLine.includes(index) ? "winning" : ""} ${lastMove === index ? "last-move" : ""} ${index === centerCell && !shownMoveCount ? "center-cell" : ""}`}
                onClick={() => {
                  if (isReviewing) {
                    onExitReview?.();
                    return;
                  }
                  onMove(index);
                }}
                onKeyDown={(event) => onBoardKeyDown(event, index)}
              >
                {stone ? <Mark symbol={stone} /> : <span className={`ghost ghost-${mySymbol.toLowerCase()}`} />}
                {starCells.has(index) && !stone && <span className="board-star" />}
              </button>
            ))}
          </div>
        </div>
      </div>

      <div className="board-bottom">
        <span><span className="tiny-dot" />{shownMoveCount.toString().padStart(2, "0")} nước đi</span>
        <span>{isOnline ? `Phòng #${room.id}` : `${size} × ${size}`} <i /> {isSpectator ? `Đang xem (${room.spectators || 0})` : "5 quân liên tiếp"}</span>
        <button className="icon-button" title={sound ? "Tắt âm thanh" : "Bật âm thanh"} aria-label={sound ? "Tắt âm thanh" : "Bật âm thanh"} onClick={onToggleSound}>
          <Icon name={sound ? "volume" : "mute"} size={18} />
        </button>
      </div>
    </section>
  );
}
