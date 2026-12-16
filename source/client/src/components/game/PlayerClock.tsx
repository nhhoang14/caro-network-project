import { useGameTimer } from "../../hooks/useGameTimer";
import type { Room } from "../../types";

function formatClock(ms: number) {
  const totalSeconds = Math.max(0, Math.ceil(ms / 1000));
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return `${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}

type Props = {
  room: Room;
  active: boolean;
  paused: boolean;
  total: number;
  clockOffset: number;
  winner: boolean;
};

export default function PlayerClock({ room, active, paused, total, clockOffset, winner }: Props) {
  const deadline = active && !paused ? room.deadline : null;
  const now = useGameTimer(deadline, clockOffset);
  if (room.status === "finished") {
    return (
      <>
        {winner ? "Chiến thắng" : "Đã kết thúc"} · {formatClock(total)}
      </>
    );
  }
  const elapsed =
    deadline !== null && room.turnStartedAt != null
      ? Math.max(0, Math.min(deadline, now) - room.turnStartedAt)
      : 0;
  const left = Math.max(0, total - elapsed);
  const seconds = Math.max(
    0,
    Math.ceil((deadline === null ? (room.remaining ?? 30000) : deadline - now) / 1000),
  );
  const urgent = left <= 30000 || (active && seconds <= 10);
  return (
    <span className={`player-clock-inline ${active && paused ? "paused" : urgent ? "urgent" : ""}`}>
      {formatClock(left)}
      {active && (paused ? " · Tạm dừng" : ` · ${seconds}s`)}
    </span>
  );
}
