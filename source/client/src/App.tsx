import { useEffect, useState } from "react";
import { Icon } from "./components/common/Icon";
import Sidebar from "./components/Sidebar";
import AppDialogs from "./dialogs/AppDialogs";
import { useAuth } from "./hooks/useAuth";
import { useCaroSocket } from "./hooks/useCaroSocket";
import { useGame } from "./hooks/useGame";
import { useMatchHistory } from "./hooks/useMatchHistory";
import GamePage from "./pages/GamePage";
import OnlineSetupPage from "./pages/OnlineSetupPage";
import type { Dialog } from "./types";

export default function App() {
  const [toast, setToast] = useState("");
  const [dialog, setDialog] = useState<Dialog>(null);
  const socket = useCaroSocket(setToast);
  const auth = useAuth(socket);
  const { account, accountChecked } = auth;
  const game = useGame(socket, account, accountChecked, setDialog, setToast);
  const { room, me, playMode, isOnline, choosePractice, chooseOnline } = game;
  const history = useMatchHistory(account?.id, room, me);
  const connected = socket.connection === "online";

  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(""), 4000);
    return () => clearTimeout(timer);
  }, [toast]);

  return (
    <div className="app-shell">
      <Sidebar
        account={account}
        dialog={dialog}
        setDialog={setDialog}
        onlineCount={socket.onlineUsers.length}
      />
      <div className="workspace">
        <main>
          <section className="page-heading">
            <div>
              <div className="eyebrow">
                <span /> CHƠI CỜ, KẾT NỐI BẠN BÈ
              </div>
              <h1>
                Một nước cờ. <span>Một kết nối.</span>
              </h1>
            </div>
          </section>

          <section className="mode-picker" aria-label="Chọn chế độ chơi">
            <div className="mode-options">
              <button
                type="button"
                className={`mode-option ${playMode === "practice" ? "selected" : ""}`}
                aria-pressed={playMode === "practice"}
                onClick={choosePractice}
              >
                <Icon name="bot" size={20} />
                <span>
                  Đấu với máy<small>Luyện tập cùng Caro Bot</small>
                </span>
              </button>
              <button
                type="button"
                className={`mode-option ${playMode === "online" ? "selected" : ""}`}
                aria-pressed={playMode === "online"}
                onClick={chooseOnline}
              >
                <Icon name="link" size={20} />
                <span>
                  Đấu online<small>Tạo phòng, mời bạn bằng QR</small>
                </span>
              </button>
            </div>
          </section>

          {!accountChecked ? (
            <div className="game-layout">
              <section className="online-gate-card" aria-live="polite">
                <span className="online-gate-icon">
                  <Icon name={playMode === "practice" ? "bot" : "link"} size={28} />
                </span>
                <h2>Đang chuẩn bị bàn chơi…</h2>
                <p>Chỉ một chút nữa thôi.</p>
              </section>
            </div>
          ) : playMode === "online" && !isOnline ? (
            <OnlineSetupPage
              account={account}
              invitedRoom={game.invitedRoom}
              onlineCount={socket.onlineCount}
              matchingCount={socket.matchingCount}
              matching={socket.matching}
              connected={connected}
              send={socket.send}
              onLogin={() => setDialog("auth")}
              choosePractice={choosePractice}
            />
          ) : (
            <div className={`game-layout ${isOnline ? "online-layout" : "practice-layout"}`}>
              <GamePage
                key={room.round}
                room={room}
                me={me}
                account={account}
                connected={connected && Boolean(socket.onlineRoom)}
                clockOffset={socket.clockOffset}
                send={socket.send}
                notify={setToast}
                setDialog={setDialog}
              />
            </div>
          )}
          <footer>
            <span>
              <span className="footer-brand">caroclub</span> Một chút chiến thuật. Một chút kết nối.
            </span>
          </footer>
        </main>
      </div>

      <AppDialogs
        dialog={dialog}
        setDialog={setDialog}
        auth={auth}
        game={game}
        socket={socket}
        history={history}
        notify={setToast}
      />
      {toast && (
        <div className="toast" role="status">
          <Icon name="bolt" size={18} />
          {toast}
          <button aria-label="Đóng thông báo" onClick={() => setToast("")}>
            <Icon name="close" size={16} />
          </button>
        </div>
      )}
    </div>
  );
}
