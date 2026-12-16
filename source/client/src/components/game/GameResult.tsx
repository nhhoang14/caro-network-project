import type { Room } from "../../types";
import { Icon } from "../common/Icon";

export function rematchStatus(room: Room, me: string) {
  const requester = room.rematch.length === 1 ? room.rematch[0] : null;
  return {
    rematchRequested: room.rematch.includes(me),
    opponentRequestedRematch: Boolean(!room.bot && requester && requester !== me),
  };
}

export default function GameResult({ room, me }: { room: Room; me: string }) {
  const opponent = room.players.find((player) => player.id !== me);
  const { rematchRequested, opponentRequestedRematch } = rematchStatus(room, me);
  const isZeroMoveTimeout = room.reason === "timeout" && !room.moves.length;
  const resultText = isZeroMoveTimeout
    ? "Ván cờ xử hòa (0 nước đi)"
    : !room.winner
      ? "Một ván hòa đầy cân sức!"
      : room.winner === me
        ? "Bạn đã chiến thắng!"
        : `${opponent?.name || "Đối thủ"} đã chiến thắng`;
  const reasonText: Record<string, string> = {
    agreement: "Hai người chơi đã đồng ý hòa.",
    five: "5 quân liên tiếp — một nước đi thật đẹp.",
    draw: "Bàn cờ đã kín. Hẹn nhau ở ván tiếp theo!",
    timeout: !room.moves.length
      ? "Hết thời gian khi chưa đánh bước nào. Xử hòa cho hai bên."
      : "Ván đấu kết thúc do hết thời gian.",
    resign: "Ván đấu kết thúc do đầu hàng.",
    leave: "Đối thủ đã rời phòng hoặc mất kết nối quá 30 giây.",
  };

  return (
    <div className="result-panel" role="status">
      <span className="result-icon">
        <Icon name="trophy" size={23} />
      </span>
      <div>
        <strong>{resultText}</strong>
        <p>
          {opponentRequestedRematch
            ? `${opponent?.name || "Đối thủ"} mời bạn đấu lại.`
            : rematchRequested
              ? "Đã gửi lời mời đấu lại. Đang chờ đối thủ xác nhận…"
              : reasonText[room.reason || "five"]}
        </p>
      </div>
    </div>
  );
}
