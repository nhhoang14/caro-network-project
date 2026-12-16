import { useCallback } from "react";
import type { Room, SendCommand } from "../../types";
import { Icon, Mark } from "../common/Icon";
import { useSound } from "../../hooks/useSound";
import GameBoard from "./GameBoard";
import PlayerClock from "./PlayerClock";

type Props = {
  room: Room;
  me: string;
  displayName: string;
  connected: boolean;
  clockOffset: number;
  send: SendCommand;
  reviewStep: number | null;
  onSelectStep: (step: number | null) => void;
};

export default function GameCard({
  room,
  me,
  displayName,
  connected,
  clockOffset,
  send,
  reviewStep,
  onSelectStep,
}: Props) {
  const size = room.size || Math.round(Math.sqrt(room.board.length)) || 15;
  const isOnline = !room.bot;
  const mySymbol = room.players[1]?.id === me ? "O" : "X";
  const paused = isOnline && room.players.some((p) => !p.online);
  const canMove = connected && room.status === "playing" && room.turn === mySymbol && !paused;
  const { sound, toggleSound, beep } = useSound();
  const move = useCallback(
    (index: number) => {
      if (send({ type: "move", index })) beep();
    },
    [send, beep],
  );

  return (
    <section className="game-card" aria-label="Khu vực chơi cờ">
      <div className="player-strip">
        {[0, 1].map((index) => {
          const player = room.players[index];
          const symbol = index === 0 ? "X" : "O";
          const isTurn = room.turn === symbol && room.status === "playing";
          const baseTotal =
            index === 0 ? (room.totalRemainingX ?? 300_000) : (room.totalRemainingO ?? 300_000);
          return (
            <div key={index} className={`player ${isTurn ? "current" : ""}`}>
              <div className={`player-avatar ${index === 1 ? "teal" : ""}`}>
                {player?.id === "bot" ? (
                  <Icon name="bot" size={23} />
                ) : (
                  (player?.name || "?").charAt(0).toUpperCase()
                )}
                <span className={player?.online ? "online-dot" : "offline-dot"} />
              </div>
              <div className="player-info">
                <strong>
                  {player?.id === me ? displayName || "Bạn" : player?.name || "Đang chờ đối thủ"}
                  {player?.id === me && <small> BẠN</small>}
                </strong>
                <span>
                  {!player ? (
                    "Mời một người bạn tham gia"
                  ) : !player.online ? (
                    "Đang mất kết nối"
                  ) : isOnline ? (
                    <PlayerClock
                      room={room}
                      active={isTurn}
                      paused={paused}
                      total={baseTotal}
                      clockOffset={clockOffset}
                      winner={room.winner === player.id}
                    />
                  ) : room.status === "finished" ? (
                    room.winner === player.id ? (
                      "Người chiến thắng"
                    ) : (
                      "Đã kết thúc"
                    )
                  ) : isTurn ? (
                    index === 1 ? (
                      "Đang suy nghĩ…"
                    ) : (
                      "Đang đến lượt"
                    )
                  ) : (
                    "Sẵn sàng"
                  )}
                </span>
              </div>
              <Mark symbol={symbol} small />
            </div>
          );
        })}
        <span className="versus">VS</span>
      </div>

      <GameBoard
        board={room.board}
        moves={room.moves}
        line={room.line}
        size={size}
        canMove={canMove}
        mySymbol={mySymbol}
        reviewStep={reviewStep}
        onMove={move}
        onSelectStep={onSelectStep}
      />
      <div className="board-bottom">
        <span>{isOnline ? `Phòng #${room.id}` : `${size} × ${size}`}</span>
        <button
          className="icon-button"
          title={sound ? "Tắt âm thanh" : "Bật âm thanh"}
          aria-label={sound ? "Tắt âm thanh" : "Bật âm thanh"}
          onClick={toggleSound}
        >
          <Icon name={sound ? "volume" : "mute"} size={18} />
        </button>
      </div>
    </section>
  );
}
