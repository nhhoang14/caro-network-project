import type { OnlineUser } from "../../types";
import { Icon } from "../common/Icon";

type OnlinePanelProps = {
  users: OnlineUser[];
  myUserId: string;
  isOnline: boolean;
  matching: boolean;
  onInvite: (targetUserId: string) => void;
};

export default function OnlinePanel({ users, myUserId, isOnline, matching, onInvite }: OnlinePanelProps) {
  return (
    <div className="online-panel">
      <p className="modal-description">
        Danh sách tất cả người chơi đang kết nối hệ thống trong thời gian thực.
      </p>

      {users.length === 0 ? (
        <div className="modal-empty">
          <Icon name="users" size={36} />
          <h3>Chưa có người chơi trực tuyến.</h3>
          <p>Mở thêm một tab hoặc trình duyệt khác để thử nghiệm thi đấu đối kháng.</p>
        </div>
      ) : (
        <div className="rooms-list">
          {users.map((u) => {
            const isMe = u.id === myUserId;

            const canInvite = !isMe && Boolean(u.profileId) && u.status === "idle" && !isOnline && !matching;
            const status =
              u.status === "idle" ? "Đang rỗi" : u.status === "matching" ? "Đang bận (tìm trận)" : "Đang bận";
            return (
              <div
                key={u.id}
                className={`room-row ${isMe ? "is-me" : ""} ${canInvite ? "can-invite" : ""}`}
                onClick={() => {
                  if (canInvite) onInvite(u.id);
                }}
                title={canInvite ? `Thách đấu với ${u.name}` : undefined}
              >
                <div className="online-user">
                  <div className="online-avatar">{u.name?.charAt(0) || "P"}</div>
                  <div>
                    <div className="online-name">
                      <strong>
                        {u.name}
                        {isMe ? " (Bạn)" : ""}
                      </strong>
                      <span>{(u.score ?? 0).toFixed(1)} đ</span>
                    </div>
                    <div className={`online-status ${u.status}`}>{status}</div>
                  </div>
                </div>
                {!isMe && (
                  <button
                    type="button"
                    className="button primary"
                    disabled={!canInvite}
                    title={
                      !u.profileId
                        ? "Người chơi chưa đăng nhập"
                        : isOnline
                          ? "Bạn đang trong phòng chơi"
                          : matching
                            ? "Bạn đang tìm trận"
                            : u.status !== "idle"
                              ? "Người chơi đang bận"
                              : "Gửi lời mời thách đấu"
                    }
                  >
                    Mời đấu
                  </button>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
