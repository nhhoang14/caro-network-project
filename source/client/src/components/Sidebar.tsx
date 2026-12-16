import { Icon, Mark } from "./common/Icon";
import type { Account, Dialog } from "../types";

type Props = {
  account: Account | null;
  dialog: Dialog;
  setDialog: (dialog: Dialog) => void;
  onlineCount: number;
};

export default function Sidebar({ account, dialog, setDialog, onlineCount }: Props) {
  return (
    <aside className="sidebar">
      <a className="brand" href="/" aria-label="Caro Club trang chủ">
        <span className="brand-logo">
          <Mark symbol="X" />
          <Mark symbol="O" />
        </span>
        <span>
          caro<span className="brand-light">club</span>
          <small>PLAY. CONNECT. REPEAT.</small>
        </span>
      </a>
      <div className="nav-label">KHÔNG GIAN CỦA BẠN</div>
      <nav aria-label="Điều hướng chính">
        <button className={!dialog ? "nav-item active" : "nav-item"} onClick={() => setDialog(null)}>
          <Icon name="grid" />
          <span className="nav-text">Bàn cờ</span>
          <span className="nav-active-dot" />
        </button>
        <button
          className={`nav-item ${dialog === "onlinePlayers" ? "active" : ""}`}
          onClick={() => setDialog("onlinePlayers")}
        >
          <Icon name="users" />
          <span className="nav-text">Kỳ thủ online</span>
          <span className="count-badge">{onlineCount}</span>
        </button>
        <button
          className={`nav-item ${dialog === "history" ? "active" : ""}`}
          onClick={() => setDialog("history")}
        >
          <Icon name="history" />
          <span className="nav-text">Lịch sử</span>
        </button>
        <button
          className={`nav-item ${dialog === "leaderboard" ? "active" : ""}`}
          onClick={() => setDialog("leaderboard")}
        >
          <Icon name="trophy" /> <span className="nav-text">Xếp hạng</span>
        </button>
        <button
          className={`nav-item ${dialog === "rules" ? "active" : ""}`}
          onClick={() => setDialog("rules")}
        >
          <Icon name="book" />
          <span className="nav-text">Cách chơi</span>
        </button>
      </nav>
      {account ? (
        <button
          className="sidebar-bottom"
          type="button"
          onClick={() => setDialog("auth")}
          title="Hồ sơ cá nhân & Đổi tên, Đăng xuất"
        >
          <span className="avatar">{account.name.charAt(0).toUpperCase()}</span>
          <span className="sidebar-account">
            <strong>{account.name}</strong>
            <span>@{account.username}</span>
          </span>
          <span className="green-dot" />
        </button>
      ) : (
        <div className="sidebar-bottom">
          <button
            className="button primary full"
            type="button"
            aria-label="Đăng nhập"
            onClick={() => setDialog("auth")}
          >
            <Icon name="user" size={18} />
            <span className="nav-text">Đăng nhập</span>
          </button>
        </div>
      )}
    </aside>
  );
}
