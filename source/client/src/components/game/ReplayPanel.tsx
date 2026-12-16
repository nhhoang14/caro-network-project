import type { CSSProperties } from "react";
import type { Move } from "../../types";
import { useReplay } from "../../hooks/useReplay";
import { boardAtStep, position } from "../../lib/board";

export type Replay = {
  id: string;
  size?: number;
  players: { name: string }[];
  moves: Move[];
  reason: string | null;
};

export default function ReplayPanel({ replay, boardSize = 15 }: { replay: Replay; boardSize?: number }) {
  const { step: selected, playing, selectStep, togglePlay } = useReplay(replay.moves.length, false, 0);
  const step = selected ?? 0;
  const size = replay.size || boardSize;
  const board = boardAtStep(replay.moves, step, size);
  const current = replay.moves[step - 1];
  const currentSymbol = current ? ((current.step || step) % 2 === 1 ? "X" : "O") : null;
  return (
    <div className="replay-panel">
      <p className="modal-description">
        {replay.players[0]?.name || "X"} <span className="replay-versus">VS</span>{" "}
        {replay.players[1]?.name || "O"}
      </p>
      <div
        className="replay-board"
        style={{ "--board-size": size } as CSSProperties}
        role="img"
        aria-label={`Bàn cờ sau ${step} trên ${replay.moves.length} nước đi`}
      >
        {board.map((stone, index) => (
          <span key={index} className={`replay-cell ${current?.index === index ? "is-current" : ""}`}>
            {stone && <i className={`mark mark-${stone.toLowerCase()}`} aria-label={stone} />}
          </span>
        ))}
      </div>
      <div className="replay-progress">
        <span>
          Nước {step} / {replay.moves.length}
        </span>
        <span>{current ? `${position(current.index, size)} · ${currentSymbol}` : "Bắt đầu"}</span>
      </div>
      <input
        className="replay-range"
        type="range"
        min={0}
        max={replay.moves.length}
        value={step}
        aria-label="Chọn nước đi"
        onChange={(e) => {
          selectStep(Number(e.target.value));
        }}
      />
      <div className="replay-controls">
        <button
          className="button secondary"
          onClick={() => {
            selectStep(0);
          }}
        >
          Đầu ván
        </button>
        <button
          className="button secondary"
          disabled={step === 0}
          onClick={() => {
            selectStep(step - 1);
          }}
        >
          ← Trước
        </button>
        <button className="button primary" onClick={togglePlay}>
          {playing ? "Tạm dừng" : "▶ Phát"}
        </button>
        <button
          className="button secondary"
          disabled={step === replay.moves.length}
          onClick={() => {
            selectStep(step + 1);
          }}
        >
          Sau →
        </button>
      </div>
    </div>
  );
}
