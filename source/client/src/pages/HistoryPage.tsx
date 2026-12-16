import Button from "../components/common/Button";
import { Icon } from "../components/common/Icon";
import type { Replay } from "../components/game/ReplayPanel";
import { localHistoryWithoutServerDuplicates, serverMatchMode } from "../lib/matchHistory";
import type { HistoryItem, ServerMatch } from "../types";

type Props = {
  accountId?: string;
  history: HistoryItem[];
  serverHistory: ServerMatch[];
  openReplay: (replay: Replay) => void;
  onLogin: () => void;
};

const dateFormat = new Intl.DateTimeFormat("vi-VN", {
  day: "2-digit",
  month: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
});

export default function HistoryPage({ accountId, history, serverHistory, openReplay, onLogin }: Props) {
  if (!accountId)
    return (
      <div className="modal-empty history-login-empty">
        <Icon name="history" size={36} />
        <h3>Lịch sử đang trống.</h3>
        <p>Đăng nhập để lưu lại và xem lịch sử các ván đấu của bạn.</p>
        <Button onClick={onLogin}>
          <Icon name="user" size={17} /> Đăng nhập
        </Button>
      </div>
    );

  const items: HistoryItem[] = serverHistory.map((match) => ({
    id: match.id,
    opponent: match.players.find((p) => p.id !== accountId)?.name || "Đối thủ",
    result: !match.winner ? "Hòa" : match.winner === accountId ? "Thắng" : "Thua",
    mode: serverMatchMode(match),
    moves: match.moves.length,
    at: match.at,
    sequence: match.moves,
    players: match.players,
  }));
  items.push(...localHistoryWithoutServerDuplicates(history, serverHistory));
  if (!items.length)
    return (
      <div className="modal-empty">
        <Icon name="history" size={36} />
        <h3>Câu chuyện của bạn bắt đầu từ đây.</h3>
        <p>Hoàn thành một ván cờ để lưu dấu hành trình.</p>
      </div>
    );
  return (
    <div className="history-list">
      {items.map((item) => {
        const replay = item.sequence
          ? {
              id: item.id,
              players: item.players || [{ name: "Bạn" }, { name: item.opponent }],
              moves: item.sequence,
              reason: null,
            }
          : null;
        return (
          <div className="history-row" key={item.id}>
            <span
              className={`result-badge ${item.result === "Thắng" ? "win" : item.result === "Thua" ? "loss" : ""}`}
            >
              {item.result}
            </span>
            <div>
              <strong>vs. {item.opponent}</strong>
              <small>
                {item.mode} · {item.moves} nước đi
              </small>
            </div>
            <time>{dateFormat.format(item.at)}</time>
            {replay && (
              <Button variant="secondary" onClick={() => openReplay(replay)}>
                Xem lại
              </Button>
            )}
          </div>
        );
      })}
    </div>
  );
}
