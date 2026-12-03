import { Icon } from "../components/GamePrimitives";
import type { ConnectionStatus, LobbyRoom } from "../types";

type OnlineSetupPageProps = {
  loading: boolean;
  playMode: "practice" | "online";
  authenticated: boolean;
  connection: ConnectionStatus;
  matching: boolean;
  onlineCount: number;
  matchingCount: number;
  rooms: LobbyRoom[];
  code: string;
  onCodeChange: (nextCode: string) => void;
  onOpenAuth: () => void;
  onChoosePractice: () => void;
  onFindMatch: () => void;
  onEnterRoom: (roomId?: string) => void;
  onOpenRooms: () => void;
};

export default function OnlineSetupPage({
  loading,
  playMode,
  authenticated,
  connection,
  matching,
  onlineCount,
  matchingCount,
  rooms,
  code,
  onCodeChange,
  onOpenAuth,
  onChoosePractice,
  onFindMatch,
  onEnterRoom,
  onOpenRooms,
}: OnlineSetupPageProps) {
  if (loading) {
    return (
      <section className="online-gate-card" aria-live="polite">
        <span className="online-gate-icon">
          <Icon name={playMode === "practice" ? "bot" : "link"} size={28} />
        </span>
        <h2>Đang chuẩn bị bàn chơi…</h2>
        <p>Chỉ một chút nữa thôi.</p>
      </section>
    );
  }

  if (!authenticated) {
    return (
      <section className="online-gate-card" aria-label="Yêu cầu đăng nhập để đấu online">
        <span className="online-gate-kicker">CHẾ ĐỘ ĐẤU ONLINE</span>
        <span className="online-gate-icon">
          <Icon name="link" size={28} />
        </span>
        <h2>Đăng nhập để đấu online</h2>
        <p>
          Bạn đang ở chế độ Khách (chỉ được chơi với bot). Vui lòng đăng nhập tài khoản để tạo phòng,
          ghép trận hoặc thách đấu cùng các kỳ thủ khác.
        </p>
        <div style={{ display: "flex", gap: "12px", justifyContent: "center", marginTop: "1.2rem", flexWrap: "wrap" }}>
          <button className="button primary" type="button" onClick={onOpenAuth}>
            <Icon name="user" size={17} /> Đăng nhập / Đăng ký
          </button>
          <button className="button secondary" type="button" onClick={onChoosePractice}>
            <Icon name="bot" size={17} /> Chơi với bot
          </button>
        </div>
      </section>
    );
  }

  return (
    <section className="online-entry-grid" aria-label="Chọn cách đấu online">
      <article className="online-setup-card matchmaking-setup-card">
        <span className="setup-card-icon">
          <Icon name="shuffle" size={25} />
        </span>
        <span className="online-gate-kicker">GHÉP ĐẤU TỰ ĐỘNG</span>
        <h2>{matching ? "Đang tìm đối thủ…" : "Tìm đối thủ phù hợp"}</h2>
        <p>
          {matching
            ? "Bạn đang ở trong hàng chờ. Có thể hủy bất cứ lúc nào nếu muốn chọn cách chơi khác."
            : "Vào hàng chờ và để server tự động kết nối bạn với một người chơi khác đang sẵn sàng."}
        </p>
        <div className="matchmaking-stats">
          <span>
            <strong>{onlineCount}</strong> đang kết nối
          </span>
          <span>
            <strong>{matchingCount}</strong> đang chờ ghép
          </span>
        </div>
        <button
          className={`button full setup-match-button ${matching ? "secondary" : "primary"}`}
          disabled={connection !== "online"}
          onClick={onFindMatch}
        >
          <Icon name="shuffle" size={18} />
          {matching ? "Hủy tìm đối thủ" : "Bắt đầu ghép đấu"}
        </button>
        <small>Hệ thống ghép tự động · Không cần mã phòng</small>
      </article>

      <article className="online-setup-card room-setup-card">
        <span className="setup-card-icon">
          <Icon name="rooms" size={25} />
        </span>
        <span className="online-gate-kicker">PHÒNG RIÊNG</span>
        <h2>Tạo hoặc tìm phòng</h2>
        <p>Tạo phòng để mời bạn bè, xem danh sách phòng đang mở hoặc tham gia nhanh bằng mã.</p>
        <button
          className="button primary full setup-primary-action"
          disabled={connection !== "online" || matching}
          onClick={() => onEnterRoom()}
        >
          <Icon name="plus" size={18} />
          Tạo phòng mới
          <Icon name="arrow" size={17} />
        </button>
        <button className="button secondary full" type="button" onClick={onOpenRooms}>
          <Icon name="rooms" size={17} />
          Xem phòng đang mở{rooms.length ? ` · ${rooms.length}` : ""}
        </button>
        <div className="setup-divider">
          <span />hoặc nhập mã phòng<span />
        </div>
        <form
          className="setup-join-form"
          onSubmit={(event) => {
            event.preventDefault();
            onEnterRoom(code);
          }}
        >
          <input
            aria-label="Mã phòng"
            placeholder="Ví dụ: A1B2C3"
            value={code}
            onChange={(event) =>
              onCodeChange(event.target.value.toUpperCase().replace(/[^A-F0-9]/g, "").slice(0, 6))
            }
            maxLength={6}
          />
          <button
            type="submit"
            className="button primary"
            disabled={connection !== "online" || matching || code.length !== 6}
          >
            Vào phòng <Icon name="arrow" size={17} />
          </button>
        </form>
      </article>
    </section>
  );
}
