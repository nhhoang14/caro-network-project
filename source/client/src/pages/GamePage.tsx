import { memo, useState } from "react";
import { Icon } from "../components/common/Icon";
import GameCard from "../components/game/GameCard";
import GameResult from "../components/game/GameResult";
import GameActions from "../components/game/GameActions";
import MatchMovePanel from "../components/game/MatchMovePanel";
import ChatPanel from "../components/online/ChatPanel";
import InvitePanel from "../components/online/InvitePanel";
import { useReplay } from "../hooks/useReplay";
import type { Account, Dialog, Room, SendCommand } from "../types";

type Props = {
  room: Room;
  me: string;
  account: Account | null;
  connected: boolean;
  clockOffset: number;
  send: SendCommand;
  notify: (text: string) => void;
  setDialog: (dialog: Dialog) => void;
};

function GamePage({ room, me, account, connected, clockOffset, send, notify, setDialog }: Props) {
  const [rightTab, setRightTab] = useState<"moves" | "chat">("moves");
  const review = useReplay(room.moves.length, room.status === "playing");
  const waiting = !room.bot && room.status === "waiting" && room.players.length < 2;
  const side = room.bot
    ? "practice-side"
    : waiting
      ? "online-side online-waiting-side"
      : "online-side online-live-side";

  return (
    <>
      <GameCard
        room={room}
        me={me}
        displayName={account?.name || "Khách"}
        connected={connected}
        clockOffset={clockOffset}
        send={send}
        reviewStep={review.step}
        onSelectStep={review.selectStep}
      />
      <aside className={`right-column ${side}`}>
        {waiting ? (
          <section className="connect-card">
            <div className="connect-decoration">
              ×<span>○</span>
            </div>
            <h2>Rủ bạn, đấu một ván.</h2>
            <div className="waiting-account">
              <span className="field-label">Tài khoản</span>
              <div>{account ? `${account.name} (@${account.username})` : "Khách"}</div>
            </div>
            <div className="invite-group">
              <InvitePanel roomId={room.id} notify={notify} />
            </div>
            <button className="button full leave-button" onClick={() => send({ type: "leave" })}>
              <Icon name="exit" size={15} />
              Rời phòng
            </button>
          </section>
        ) : (
          <section className="right-tab-card" aria-label="Bảng thông tin ván đấu">
            {room.bot ? (
              <div className="match-move-heading">
                <h2>
                  <Icon name="history" size={18} /> Nước đi
                </h2>
                <span>{room.moves.length}</span>
              </div>
            ) : (
              <div className="right-tabs" role="tablist" aria-label="Chuyển giữa Nước đi và Trò chuyện">
                <button
                  type="button"
                  role="tab"
                  aria-selected={rightTab === "moves"}
                  className={`right-tab ${rightTab === "moves" ? "active" : ""}`}
                  onClick={() => setRightTab("moves")}
                >
                  <Icon name="history" size={16} />
                  <span>Nước đi</span>
                  <span className="right-tab-badge">{room.moves.length}</span>
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={rightTab === "chat"}
                  className={`right-tab ${rightTab === "chat" ? "active" : ""}`}
                  onClick={() => setRightTab("chat")}
                >
                  <Icon name="chat" size={16} />
                  <span>Trò chuyện</span>
                  <span className="right-tab-badge">{room.messages.length}</span>
                </button>
              </div>
            )}
            {(rightTab === "moves" || room.bot) && (
              <MatchMovePanel
                moves={room.moves}
                size={room.size}
                reviewStep={review.step}
                reviewPlaying={review.playing}
                onSelectStep={review.selectStep}
                onTogglePlay={review.togglePlay}
              />
            )}
            {!room.bot && (
              <ChatPanel
                active={rightTab === "chat"}
                messages={room.messages}
                me={me}
                connected={connected}
                send={send}
              />
            )}
            {room.status === "finished" && <GameResult room={room} me={me} />}
            <GameActions
              room={room}
              me={me}
              send={send}
              onResign={() => setDialog("resign")}
              onUndo={() => {
                review.selectStep(null);
                send({ type: "undo" });
              }}
            />
          </section>
        )}
      </aside>
    </>
  );
}

export default memo(GamePage);
