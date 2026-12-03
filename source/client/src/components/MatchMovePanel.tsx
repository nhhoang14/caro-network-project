import { useEffect, useRef } from "react";
import type { Move } from "../types";
import { Icon } from "./GamePrimitives";

export default function MatchMovePanel({
  moves,
  size = 15,
  reviewStep,
  reviewPlaying,
  onSelectStep,
  onTogglePlay,
}: {
  moves: Move[];
  size?: number;
  reviewStep: number | null;
  reviewPlaying: boolean;
  onSelectStep: (step: number | null) => void;
  onTogglePlay: () => void;
}) {
  const list = useRef<HTMLDivElement>(null);
  const currentStep = reviewStep ?? moves.length;
  const isReviewing = reviewStep !== null;

  useEffect(() => {
    if (!list.current) return;
    if (reviewStep === null) {
      list.current.scrollTop = list.current.scrollHeight;
    } else {
      const activeRow = list.current.querySelector<HTMLElement>(".match-move-row.is-active");
      activeRow?.scrollIntoView({ block: "nearest" });
    }
  }, [moves.length, reviewStep]);

  return (
    <div className="match-move-body">
      {moves.length ? (
        <div className="match-move-list" ref={list} role="log" aria-live="polite">
          {moves.map((move, index) => {
            const step = move.step || index + 1;
            const symbol = step % 2 === 1 ? "X" : "O";
            const position = `${String.fromCharCode(65 + (move.index % size))}${Math.floor(move.index / size) + 1}`;
            const isActive = currentStep === step;
            return (
              <button
                type="button"
                className={`match-move-row ${isActive ? "is-active" : ""}`}
                key={`${step}-${move.index}`}
                onClick={() => onSelectStep(step)}
                title={`Xem bàn cờ tại nước ${step}`}
              >
                <span className="match-move-step">{step}</span>
                <span className={`match-move-stone stone-${symbol.toLowerCase()}`}>{symbol}</span>
                <span className="match-move-position">{position}</span>
              </button>
            );
          })}
        </div>
      ) : (
        <div className="match-move-empty">
          <Icon name="grid" size={28} />
          <p>Nước đi sẽ xuất hiện ở đây khi ván đấu bắt đầu.</p>
        </div>
      )}

      <div className="inline-replay-bar">
        <div className="inline-replay-meta">
          <span>
            {isReviewing
              ? `Đang xem nước ${currentStep} / ${moves.length}`
              : moves.length
                ? `${moves.length} nước đi`
                : "Chưa có nước đi"}
          </span>
        </div>
        <div className="replay-controls">
          <button
            type="button"
            className="button secondary icon-only"
            disabled={!moves.length || currentStep === 0}
            onClick={() => onSelectStep(0)}
            aria-label="Đầu ván"
            title="Đầu ván"
          >
            <Icon name="first" size={16} />
          </button>
          <button
            type="button"
            className="button secondary icon-only"
            disabled={!moves.length || currentStep === 0}
            onClick={() => onSelectStep(Math.max(0, currentStep - 1))}
            aria-label="Bước trước"
            title="Bước trước"
          >
            <Icon name="prev" size={16} />
          </button>
          <button
            type="button"
            className="button primary icon-only"
            disabled={!moves.length}
            onClick={onTogglePlay}
            aria-label={reviewPlaying ? "Tạm dừng" : "Phát"}
            title={reviewPlaying ? "Tạm dừng" : "Phát"}
          >
            <Icon name={reviewPlaying ? "pause" : "play"} size={16} />
          </button>
          <button
            type="button"
            className="button secondary icon-only"
            disabled={!moves.length || currentStep >= moves.length}
            onClick={() => {
              const next = currentStep + 1;
              onSelectStep(next >= moves.length ? null : next);
            }}
            aria-label="Bước sau"
            title="Bước sau"
          >
            <Icon name="next" size={16} />
          </button>
          <button
            type="button"
            className="button secondary icon-only"
            disabled={!moves.length || !isReviewing}
            onClick={() => onSelectStep(null)}
            aria-label="Bước hiện tại"
            title="Bước hiện tại"
          >
            <Icon name="last" size={16} />
          </button>
        </div>
      </div>
    </div>
  );
}
