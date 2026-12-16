import type { Room, SendCommand } from "../../types";
import { Icon } from "../common/Icon";
import { rematchStatus } from "./GameResult";

type Props = {
  room: Room;
  me: string;
  send: SendCommand;
  onResign: () => void;
  onUndo: () => void;
};

export default function GameActions({ room, me, send, onResign, onUndo }: Props) {
  const { rematchRequested, opponentRequestedRematch } = rematchStatus(room, me);
  return (
    <div className="game-actions">
      {room.status === "finished" ? (
        room.bot ? (
          <button
            type="button"
            className="text-button primary-action"
            onClick={() => send({ type: "practice" })}
          >
            <Icon name="undo" size={17} /> Đấu lại
          </button>
        ) : (
          <>
            <button
              type="button"
              className="text-button primary-action"
              disabled={rematchRequested}
              onClick={() => send({ type: "rematch" })}
            >
              <Icon name="undo" size={17} />
              {opponentRequestedRematch ? "Đồng ý" : rematchRequested ? "Đang chờ…" : "Đấu lại"}
            </button>
            {opponentRequestedRematch && (
              <button type="button" className="text-button" onClick={() => send({ type: "rematchDecline" })}>
                Từ chối
              </button>
            )}
            <button type="button" className="text-button resign" onClick={() => send({ type: "leave" })}>
              <Icon name="exit" size={17} /> Thoát
            </button>
          </>
        )
      ) : (
        <>
          {room.bot ? (
            <button type="button" className="text-button" disabled={!room.moves.length} onClick={onUndo}>
              <Icon name="undo" size={17} /> Đi lại
            </button>
          ) : (
            <button
              className="text-button"
              disabled={Boolean(room.drawOfferedBy)}
              onClick={() => send({ type: "drawOffer" })}
            >
              <Icon name="handshake" size={17} />{" "}
              {room.drawOfferedBy === me
                ? "Đang chờ hòa…"
                : room.drawOfferedBy
                  ? "Đối thủ xin hòa…"
                  : "Xin hòa"}
            </button>
          )}
          <button
            type="button"
            className="text-button resign"
            disabled={room.status !== "playing"}
            onClick={onResign}
          >
            <Icon name="flag" size={17} /> Đầu hàng
          </button>
        </>
      )}
    </div>
  );
}
