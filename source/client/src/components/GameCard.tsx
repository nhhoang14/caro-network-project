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
  mySymbol: "X" | "O";
  resultText: string;
  reasonText: string;
  sound: boolean;
  onMove: (index: number) => void;
  onBoardKeyDown: (event: KeyboardEvent<HTMLButtonElement>, index: number) => void;
  onPlayAgain: () => void;
  onDeclineRematch: () => void;
  onReplay: () => void;
  onUndo: () => void;
  onToggleSound: () => void;
  onResign: () => void;
  onDrawOffer?: () => void;
  onLeave?: () => void;
  onToggleVisibility?: (isPrivate: boolean) => void;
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
  mySymbol,
  resultText,
  reasonText,
  sound,
  onMove,
  onBoardKeyDown,
  onPlayAgain,
  onDeclineRematch,
  onReplay,
  onUndo,
  onToggleSound,
  onResign,
  onDrawOffer,
  onLeave,
  onToggleVisibility,
}: GameCardProps) {
  const size = room.size || Math.round(Math.sqrt(room.board.length)) || 15;
  const centerCell = Math.floor((size * size) / 2);
  const starCells = computeStarCells(size);
  const lastMove = room.moves.at(-1)?.index;
  const isPrivate = room.isPrivate !== false;
  const isHost = isOnline && !isSpectator && room.players[0]?.id === me;
  const rematchRequested = room.rematch.includes(me);
  const rematchRequester = room.rematch.length === 1 ? room.rematch[0] : null;
  const opponentRequestedRematch = Boolean(
    isOnline && rematchRequester && rematchRequester !== me,
  );
  const rematchRequesterName = room.players.find(
    (player) => player.id === rematchRequester,
  )?.name;

  return (
    <section className="game-card" aria-label="Khu vực chơi cờ">
      <div className="game-card-top">
        <div className="board-title">
          <span className="section-icon"><Icon name="grid" size={19} /></span>
          <div>
            <h2>Bàn cờ của bạn</h2>
            <span>{isOnline ? `PHÒNG #${room.id} · ${isPrivate ? "RIÊNG TƯ" : "CÔNG KHAI"}` : "MỘT VÁN NHẸ NHÀNG, MỘT NGÀY THẬT VUI"}</span>
          </div>
        </div>
        <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <span className={`mode-badge ${isOnline ? "online-mode" : ""}`}>
            <Icon name={isOnline ? "link" : "bot"} size={15} />
            {isSpectator ? "Đang xem" : isOnline ? "Đấu online" : "Đấu với máy"}
          </span>
          {isOnline && onLeave && (
            <button
              type="button"
              className="button secondary"
              style={{ fontSize: 13, padding: "5px 12px", height: "auto" }}
              onClick={onLeave}
              title="Thoát khỏi bàn cờ"
            >
              <Icon name="exit" size={14} /> Thoát
            </button>
          )}
        </div>
      </div>

      <div className="player-strip">
        {[0, 1].map((index) => {
          const player = room.players[index];
          const symbol = index === 0 ? "X" : "O";
          return (
            <div key={index} className={`player ${room.turn === symbol && room.status === "playing" ? "current" : ""}`}>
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
                      : room.status === "finished"
                        ? room.winner === player.id ? "Người chiến thắng" : "Đã kết thúc"
                        : room.turn === symbol
                          ? index === 1 && !isOnline ? "Đang suy nghĩ…" : "Đang đến lượt"
                          : "Sẵn sàng"}
                </span>
              </div>
              <Mark symbol={symbol} small />
            </div>
          );
        })}
        <span className="versus">VS</span>
      </div>

      <div className={`turn-bar ${paused ? "warning" : ""}`} role="status">
        <span className="turn-description">
          <span className="pulse-dot" />
          {room.status === "waiting"
            ? isPrivate
              ? "Phòng riêng tư · Chỉ người có mã mới vào chơi được (người khác chỉ xem)."
              : "Phòng công khai · Đang tự động ghép trận & mở cho người khác tham gia."
            : room.status === "finished"
              ? resultText
              : isSpectator
                ? `Đang xem trực tiếp · ${room.spectators || 0} khán giả`
                : paused
                  ? "Tạm dừng · chờ đối thủ kết nối lại (30 giây)"
                  : myTurn
                    ? "Đến lượt bạn. Nước đi tiếp theo là gì?"
                    : isOnline ? "Đối thủ đang suy nghĩ…" : "Caro Bot đang suy nghĩ…"}
        </span>
        {isHost && room.status === "waiting" && onToggleVisibility ? (
          <button
            type="button"
            className={`room-vis-pill ${isPrivate ? "is-private" : "is-public"}`}
            onClick={() => onToggleVisibility(!isPrivate)}
            title={isPrivate ? "Chuyển sang Công khai để tự động ghép trận" : "Chuyển về Riêng tư (chỉ vào bằng mã)"}
          >
            {isPrivate ? "Riêng tư · Bật công khai" : "Công khai · Chuyển riêng tư"}
          </button>
        ) : (
          <span className={`timer ${isOnline && remaining <= 10 ? "urgent" : ""}`}>
            <Icon name="clock" size={15} />
            {room.status === "finished"
              ? "Đã kết thúc"
              : room.status === "waiting"
                ? "Chờ đối thủ"
                : isOnline ? `${remaining}s` : "Không giới hạn"}
          </span>
        )}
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
          <div className={`board ${canMove ? "playable" : ""}`} role="group" aria-label={`Bàn cờ ${size} hàng, ${size} cột. Dùng phím mũi tên để di chuyển, Enter để đánh.`}>
            {room.board.map((stone, index) => (
              <button
                key={index}
                data-cell={index}
                tabIndex={index === (lastMove ?? centerCell) ? 0 : -1}
                aria-label={`${String.fromCharCode(65 + (index % size))}${Math.floor(index / size) + 1}${stone ? `: ${stone}` : ": trống"}`}
                aria-disabled={Boolean(stone) || !canMove}
                className={`cell ${stone ? "occupied" : ""} ${room.line.includes(index) ? "winning" : ""} ${lastMove === index ? "last-move" : ""} ${index === centerCell && !room.moves.length ? "center-cell" : ""}`}
                onClick={() => onMove(index)}
                onKeyDown={(event) => onBoardKeyDown(event, index)}
              >
                {stone ? <Mark symbol={stone} /> : <span className={`ghost ghost-${mySymbol.toLowerCase()}`} />}
                {starCells.has(index) && !stone && <span className="board-star" />}
              </button>
            ))}
          </div>
        </div>
      </div>

      {room.status === "finished" && (
        <div className="result-panel">
          <span className="result-icon"><Icon name="trophy" size={25} /></span>
          <div><strong>{resultText}</strong><p>{reasonText}</p></div>
          {!isSpectator && !opponentRequestedRematch && (
            <div style={{ display: "flex", gap: 8, alignItems: "center", marginLeft: "auto" }}>
              <button className="button primary" disabled={isOnline && rematchRequested} onClick={onPlayAgain}>
                <Icon name="undo" size={16} />
                {!isOnline
                  ? "Chơi lại"
                  : rematchRequested
                    ? "Đang chờ xác nhận…"
                    : "Mời chơi lại"}
              </button>
              {isOnline && onLeave && (
                <button type="button" className="button secondary" onClick={onLeave}>
                  <Icon name="exit" size={16} /> Thoát
                </button>
              )}
            </div>
          )}
          {opponentRequestedRematch && (
            <div className="rematch-response" role="group" aria-label="Phản hồi lời mời chơi lại" style={{ marginLeft: "auto" }}>
              <span>{rematchRequesterName || "Đối thủ"} mời bạn chơi lại</span>
              <button className="button secondary" onClick={onDeclineRematch}>Từ chối</button>
              <button className="button primary" onClick={onPlayAgain}>Đồng ý</button>
            </div>
          )}
          {isOnline && !isSpectator && rematchRequested && (
            <small>Lời mời đã được gửi. Ván mới chỉ bắt đầu khi đối thủ đồng ý.</small>
          )}
        </div>
      )}

      <div className="board-bottom">
        <span><span className="tiny-dot" />{room.moves.length.toString().padStart(2, "0")} nước đi</span>
        <span>{size} × {size} <i /> 5 quân liên tiếp</span>
        <button className="icon-button" title={sound ? "Tắt âm thanh" : "Bật âm thanh"} aria-label={sound ? "Tắt âm thanh" : "Bật âm thanh"} onClick={onToggleSound}>
          <Icon name={sound ? "volume" : "mute"} size={18} />
        </button>
      </div>
      <div className="game-actions">
        <button className="text-button" disabled={!room.moves.length || (isOnline && room.status !== "finished")} onClick={onReplay}>
          <Icon name="history" size={17} /> Xem lại ván
        </button>
        <button className="text-button" disabled={isOnline || !room.moves.length || room.status === "finished"} onClick={onUndo}>
          <Icon name="undo" size={17} /> Đi lại
        </button>
        {isOnline && !isSpectator && room.status === "playing" && onDrawOffer && (
          <button className="text-button" disabled={Boolean(room.drawOfferedBy)} onClick={onDrawOffer}>
            <Icon name="handshake" size={17} /> {room.drawOfferedBy === me
              ? "Đang chờ hòa…"
              : room.drawOfferedBy ? "Đối thủ xin hòa…" : "Xin hòa"}
          </button>
        )}
        <span className="action-note">{isOnline ? "Nước đi được xác nhận bởi server" : "Thử chiến thuật, tự tin hơn mỗi ván"}</span>
        <button className="text-button resign" disabled={room.status !== "playing" || isSpectator} onClick={onResign}>
          <Icon name="flag" size={17} /> Đầu hàng
        </button>
      </div>
    </section>
  );
}
