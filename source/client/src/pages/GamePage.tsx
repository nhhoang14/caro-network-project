import type { FormEvent, KeyboardEvent, RefObject } from "react";
import InvitePanel from "../InvitePanel";
import GameCard from "../components/GameCard";
import { Icon } from "../components/GamePrimitives";
import MatchMovePanel from "../components/MatchMovePanel";
import type { Account, ClientCommand, ConnectionStatus, Room } from "../types";

type GamePageProps = {
  playMode: "practice" | "online";
  room: Room;
  isOnline: boolean;
  isSpectator: boolean;
  showOnlinePanels: boolean;
  account: Account | null;
  name: string;
  me: string;
  activeSize: number;
  paused: boolean;
  myTurn: boolean;
  canMove: boolean;
  remaining: number;
  now: number;
  clockOffset: number;
  mySymbol: "X" | "O";
  sound: boolean;
  connection: ConnectionStatus;
  rightTab: "moves" | "chat";
  reviewStep: number | null;
  reviewPlaying: boolean;
  resultText: string;
  reasonMessage: string;
  rematchRequested: boolean;
  opponentRequestedRematch: boolean;
  rematchRequesterName?: string;
  chat: string;
  chatEnd: RefObject<HTMLDivElement | null>;
  onRightTabChange: (tab: "moves" | "chat") => void;
  onMove: (index: number) => void;
  onBoardKeyDown: (event: KeyboardEvent<HTMLButtonElement>, index: number) => void;
  onToggleSound: () => void;
  onSelectReviewStep: (step: number | null) => void;
  onToggleReviewPlay: () => void;
  onNewPractice: () => void;
  onUndo: () => void;
  onOpenResign: () => void;
  onOpenLeave: () => void;
  onChatChange: (text: string) => void;
  onSubmitChat: (event: FormEvent) => void;
  onNotify: (message: string) => void;
  onSend: (command: ClientCommand) => boolean;
};

export default function GamePage({
  playMode,
  room,
  isOnline,
  isSpectator,
  showOnlinePanels,
  account,
  name,
  me,
  activeSize,
  paused,
  myTurn,
  canMove,
  remaining,
  now,
  clockOffset,
  mySymbol,
  sound,
  connection,
  rightTab,
  reviewStep,
  reviewPlaying,
  resultText,
  reasonMessage,
  rematchRequested,
  opponentRequestedRematch,
  rematchRequesterName,
  chat,
  chatEnd,
  onRightTabChange,
  onMove,
  onBoardKeyDown,
  onToggleSound,
  onSelectReviewStep,
  onToggleReviewPlay,
  onNewPractice,
  onUndo,
  onOpenResign,
  onOpenLeave,
  onChatChange,
  onSubmitChat,
  onNotify,
  onSend,
}: GamePageProps) {
  function renderResultPanel(subtext: string) {
    if (room.status !== "finished") return null;
    return (
      <div className="result-panel" role="status">
        <span className="result-icon">
          <Icon name="trophy" size={23} />
        </span>
        <div>
          <strong>{resultText}</strong>
          <p>{subtext}</p>
        </div>
      </div>
    );
  }

  return (
    <>
      <GameCard
        room={room}
        isOnline={isOnline}
        isSpectator={isSpectator}
        me={me}
        displayName={name}
        paused={paused}
        myTurn={myTurn}
        canMove={canMove}
        remaining={remaining}
        now={now}
        clockOffset={clockOffset}
        mySymbol={mySymbol}
        sound={sound}
        onMove={onMove}
        onBoardKeyDown={onBoardKeyDown}
        onToggleSound={onToggleSound}
        reviewStep={reviewStep}
        onExitReview={() => onSelectReviewStep(null)}
      />

      {playMode === "practice" && (
        <aside className="right-column practice-side">
          <section className="right-tab-card" aria-label="Bảng thông tin ván đấu">
            <div className="match-move-heading">
              <h2>
                <Icon name="history" size={18} /> Nước đi
              </h2>
              <span>{room.moves.length}</span>
            </div>
            <MatchMovePanel
              moves={room.moves}
              size={activeSize}
              reviewStep={reviewStep}
              reviewPlaying={reviewPlaying}
              onSelectStep={onSelectReviewStep}
              onTogglePlay={onToggleReviewPlay}
            />
            {renderResultPanel(reasonMessage)}
            <div className="game-actions">
              {room.status === "finished" ? (
                <>
                  <button type="button" className="text-button primary-action" onClick={onNewPractice}>
                    <Icon name="undo" size={17} /> Đấu lại
                  </button>
                  <button type="button" className="text-button resign" onClick={onNewPractice}>
                    <Icon name="exit" size={17} /> Thoát
                  </button>
                </>
              ) : (
                <>
                  <button className="text-button" disabled={isOnline || !room.moves.length} onClick={onUndo}>
                    <Icon name="undo" size={17} /> Đi lại
                  </button>
                  <button
                    className="text-button resign"
                    disabled={room.status !== "playing" || isSpectator}
                    onClick={onOpenResign}
                  >
                    <Icon name="flag" size={17} /> Đầu hàng
                  </button>
                </>
              )}
            </div>
          </section>
        </aside>
      )}

      {playMode === "online" && isOnline && (
        <aside
          className={`right-column online-side ${showOnlinePanels ? "online-live-side" : "online-waiting-side"}`}
        >
          {showOnlinePanels ? (
            <section className="right-tab-card" aria-label="Bảng thông tin ván đấu">
              <div className="right-tabs" role="tablist" aria-label="Chuyển giữa Nước đi và Trò chuyện">
                <button
                  type="button"
                  role="tab"
                  aria-selected={rightTab === "moves"}
                  className={`right-tab ${rightTab === "moves" ? "active" : ""}`}
                  onClick={() => onRightTabChange("moves")}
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
                  onClick={() => onRightTabChange("chat")}
                >
                  <Icon name="chat" size={16} />
                  <span>Trò chuyện</span>
                  <span className="right-tab-badge">{room.messages.length}</span>
                </button>
              </div>
              {rightTab === "moves" ? (
                <MatchMovePanel
                  moves={room.moves}
                  size={activeSize}
                  reviewStep={reviewStep}
                  reviewPlaying={reviewPlaying}
                  onSelectStep={onSelectReviewStep}
                  onTogglePlay={onToggleReviewPlay}
                />
              ) : (
                <div className="right-tab-chat">
                  <div className="chat-messages" role="log" aria-label="Tin nhắn trong phòng" aria-live="polite">
                    {room.messages.length ? (
                      room.messages.map((message) => (
                        <div key={message.id} className={`message ${message.userId === me ? "mine" : ""}`}>
                          <div className="message-meta">
                            <strong>{message.userId === me ? "Bạn" : message.name}</strong>
                            <time>
                              {new Date(message.at).toLocaleTimeString("vi-VN", {
                                hour: "2-digit",
                                minute: "2-digit",
                              })}
                            </time>
                          </div>
                          <p>{message.text}</p>
                        </div>
                      ))
                    ) : (
                      <div className="empty-chat">
                        <span>
                          <Icon name="chat" size={28} />
                          <span className="chat-spark">✧</span>
                        </span>
                        <strong>Một lời chào, thêm một người bạn.</strong>
                        <p>Gửi lời chào để bắt đầu câu chuyện nhé.</p>
                      </div>
                    )}
                    <div ref={chatEnd} />
                  </div>
                  <form className="chat-form" onSubmit={onSubmitChat}>
                    <input
                      aria-label="Nội dung tin nhắn"
                      value={chat}
                      onChange={(e) => onChatChange(e.target.value)}
                      maxLength={300}
                      placeholder="Gửi một lời chào…"
                      disabled={!isOnline || isSpectator || connection !== "online"}
                    />
                    <button
                      aria-label="Gửi tin nhắn"
                      type="submit"
                      disabled={!isOnline || isSpectator || !chat.trim() || connection !== "online"}
                    >
                      <Icon name="send" size={17} />
                    </button>
                  </form>
                </div>
              )}
              {renderResultPanel(
                opponentRequestedRematch
                  ? `${rematchRequesterName || "Đối thủ"} mời bạn đấu lại.`
                  : rematchRequested
                    ? "Đã gửi lời mời đấu lại. Đang chờ đối thủ xác nhận…"
                    : reasonMessage,
              )}
              <div className="game-actions">
                {room.status === "finished" ? (
                  <>
                    {!isSpectator && !opponentRequestedRematch && (
                      <button
                        type="button"
                        className="text-button primary-action"
                        disabled={rematchRequested}
                        onClick={() => onSend({ type: "rematch" })}
                      >
                        <Icon name="undo" size={17} />
                        {rematchRequested ? "Đang chờ…" : "Đấu lại"}
                      </button>
                    )}
                    {opponentRequestedRematch && (
                      <>
                        <button
                          type="button"
                          className="text-button primary-action"
                          onClick={() => onSend({ type: "rematch" })}
                        >
                          <Icon name="undo" size={17} /> Đồng ý
                        </button>
                        <button
                          type="button"
                          className="text-button"
                          onClick={() => onSend({ type: "rematchDecline" })}
                        >
                          Từ chối
                        </button>
                      </>
                    )}
                    <button type="button" className="text-button resign" onClick={() => onSend({ type: "leave" })}>
                      <Icon name="exit" size={17} /> Thoát
                    </button>
                  </>
                ) : (
                  <>
                    {!isSpectator && room.status === "playing" && (
                      <button
                        className="text-button"
                        disabled={Boolean(room.drawOfferedBy)}
                        onClick={() => onSend({ type: "drawOffer" })}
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
                      className="text-button resign"
                      disabled={room.status !== "playing" || isSpectator}
                      onClick={onOpenResign}
                    >
                      <Icon name="flag" size={17} /> Đầu hàng
                    </button>
                  </>
                )}
              </div>
            </section>
          ) : (
            <section className="connect-card">
              <div className="connect-decoration">
                ×<span>○</span>
              </div>
              <span className="card-overline">NIỀM VUI KHI CÓ ĐÔI</span>
              <h2>Rủ bạn, đấu một ván.</h2>
              <p>
                Một mã phòng. Hai người chơi.
                <br />
                Vô vàn nước cờ thú vị.
              </p>
              <div style={{ margin: "10px 0" }}>
                <span className="field-label">Tài khoản</span>
                <div style={{ fontWeight: 600, fontSize: "1.05rem" }}>
                  {account ? `${account.name} (@${account.username})` : name}
                </div>
              </div>
              {!isSpectator && room.status === "waiting" && room.players[0]?.id === me && (
                <div className="room-visibility-card">
                  <span className="field-label">Chế độ phòng</span>
                  <div className="room-visibility-switch" role="group" aria-label="Chế độ phòng">
                    <button
                      type="button"
                      className={room.isPrivate !== false ? "active" : ""}
                      onClick={() => onSend({ type: "roomVisibility", isPrivate: true })}
                    >
                      Riêng tư
                    </button>
                    <button
                      type="button"
                      className={room.isPrivate === false ? "active" : ""}
                      onClick={() => onSend({ type: "roomVisibility", isPrivate: false })}
                    >
                      Công khai
                    </button>
                  </div>
                  <p>
                    {room.isPrivate !== false
                      ? "Chỉ người có mã mới vào chơi được; người khác chỉ vào xem."
                      : "Đang tự động tìm đối thủ ghép trận và cho phép tham gia từ danh sách phòng."}
                  </p>
                </div>
              )}
              {!isSpectator && <InvitePanel roomId={room.id} notify={onNotify} />}
              {isSpectator && (
                <div className="spectator-card">
                  <Icon name="eye" size={23} />
                  <strong>Chế độ khán giả</strong>
                  <span>Bạn đang theo dõi ván cờ trực tiếp. Nước đi và chat chỉ dành cho hai người chơi.</span>
                </div>
              )}
              <button className="leave-button" onClick={onOpenLeave}>
                <Icon name="exit" size={15} />
                Rời phòng
              </button>
              <div className="connect-footnote">
                <Icon name="shield" size={13} />
                {account ? `Tài khoản @${account.username}` : "Đang chơi online"}
              </div>
            </section>
          )}
        </aside>
      )}
    </>
  );
}
