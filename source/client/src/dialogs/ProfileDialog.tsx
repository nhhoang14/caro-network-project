import { useState } from "react";
import Button from "../components/common/Button";
import { Icon } from "../components/common/Icon";
import type { Account, Score } from "../types";

type Props = {
  account: Account;
  myScore?: Score;
  lobbyScore?: number;
  playing: boolean;
  onLogout: () => Promise<void>;
  onRename: () => void;
};

export default function ProfileDialog({ account, myScore, lobbyScore, playing, onLogout, onRename }: Props) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const score = myScore?.score ?? lobbyScore;

  async function logout() {
    setBusy(true);
    try {
      await onLogout();
    } catch (e) {
      setError(e instanceof Error ? e.message : "Không thể kết nối server.");
      setBusy(false);
    }
  }
  return (
    <div className="auth-profile">
      <div className="auth-profile-avatar">{account.name.charAt(0).toUpperCase()}</div>
      <strong>{account.name}</strong>
      <span>@{account.username}</span>
      <div className="auth-profile-stats">
        <div className="auth-profile-stat auth-profile-stat-score">
          <small>Điểm online</small>
          <strong>{score == null ? "—" : score.toFixed(1) + " đ"}</strong>
        </div>
        <div className="auth-profile-stat">
          <small>Thành tích</small>
          <strong>{myScore ? `${myScore.wins}T · ${myScore.played} ván` : "—"}</strong>
        </div>
      </div>
      <div className="profile-actions">
        <Button full onClick={onRename} disabled={busy}>
          <Icon name="edit" size={15} /> Đổi tên hiển thị
        </Button>
        {error && (
          <p className="auth-error" role="alert">
            {error}
          </p>
        )}
        <Button
          full
          variant="secondary"
          className="logout-button"
          onClick={logout}
          disabled={busy || playing}
        >
          <Icon name="exit" size={15} /> Đăng xuất
        </Button>
      </div>
      {playing && <small className="logout-hint">Hãy kết thúc hoặc rời ván hiện tại để đăng xuất.</small>}
    </div>
  );
}

export function RenameDialog({
  name,
  onSave,
  onClose,
}: {
  name: string;
  onSave: (name: string) => void;
  onClose: () => void;
}) {
  const [value, setValue] = useState(name);
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (value.trim()) onSave(value.trim());
      }}
    >
      <p className="modal-description">Tên mới sẽ hiển thị cho các kỳ thủ khác và trên bảng xếp hạng.</p>
      <input
        className="name-input"
        placeholder="Nhập tên hiển thị mới"
        aria-label="Tên hiển thị mới"
        maxLength={24}
        value={value}
        onChange={(event) => setValue(event.target.value)}
        autoFocus
      />
      <div className="modal-actions">
        <Button variant="secondary" onClick={onClose}>
          Hủy
        </Button>
        <Button type="submit" disabled={!value.trim()}>
          Lưu tên
        </Button>
      </div>
    </form>
  );
}
