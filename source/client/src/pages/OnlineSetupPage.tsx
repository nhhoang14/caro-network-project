import { useState } from "react";
import Button from "../components/common/Button";
import { Icon } from "../components/common/Icon";
import type { Account, SendCommand } from "../types";

type Props = {
  account: Account | null;
  invitedRoom?: string;
  onlineCount: number;
  matchingCount: number;
  matching: boolean;
  connected: boolean;
  send: SendCommand;
  onLogin: () => void;
  choosePractice: () => void;
};

const roomPattern = /^[A-F0-9]{6}$/;

export default function OnlineSetupPage({
  account,
  invitedRoom,
  onlineCount,
  matchingCount,
  matching,
  connected,
  send,
  onLogin,
  choosePractice,
}: Props) {
  const [code, setCode] = useState(() => invitedRoom?.slice(0, 6) ?? "");
  const canEnter = connected && !matching;

  function enterRoom(roomId?: string) {
    if (!canEnter) return;
    if (roomId === undefined) send({ type: "create" });
    else if (roomPattern.test(roomId)) send({ type: "join", roomId });
  }

  if (!account)
    return (
      <div className="game-layout online-setup-layout">
        <section className="online-gate-card" aria-label="Yêu cầu đăng nhập để đấu online">
          <span className="online-gate-kicker">CHẾ ĐỘ ĐẤU ONLINE</span>
          <span className="online-gate-icon">
            <Icon name="link" size={28} />
          </span>
          <h2>Đăng nhập để đấu online</h2>
          <p>
            Bạn đang ở chế độ Khách (chỉ được chơi với bot). Vui lòng đăng nhập tài khoản để tạo phòng, ghép
            trận hoặc thách đấu cùng các kỳ thủ khác.
          </p>
          <div className="gate-actions">
            <Button type="button" onClick={onLogin}>
              <Icon name="user" size={17} /> Đăng nhập / Đăng ký
            </Button>
            <Button variant="secondary" type="button" onClick={() => choosePractice()}>
              <Icon name="bot" size={17} /> Chơi với bot
            </Button>
          </div>
        </section>
      </div>
    );

  return (
    <>
      {invitedRoom && roomPattern.test(invitedRoom) && (
        <section className="invitation-banner" aria-label="Lời mời vào phòng">
          <div>
            <strong>Bạn được mời vào phòng #{invitedRoom}</strong>
            <p>
              Tham gia phòng với tài khoản <strong>{account.name}</strong> (@{account.username}).
            </p>
          </div>
          <Button disabled={!canEnter} onClick={() => enterRoom(invitedRoom)}>
            Vào phòng
          </Button>
        </section>
      )}

      <div className="game-layout online-setup-layout">
        <section className="online-entry-grid" aria-label="Chọn cách đấu online">
          <article className="online-setup-card matchmaking-setup-card">
            <span className="setup-card-icon">
              <Icon name="shuffle" size={25} />
            </span>
            <span className="online-gate-kicker">GHÉP ĐẤU TỰ ĐỘNG</span>
            <h2>{matching ? "Đang tìm đối thủ…" : "Tìm đối thủ phù hợp"}</h2>
            <div className="matchmaking-stats">
              <span>
                <strong>{onlineCount}</strong> đang kết nối
              </span>
              <span>
                <strong>{matchingCount}</strong> đang chờ ghép
              </span>
            </div>
            <Button
              full
              className="setup-match-button"
              variant={matching ? "secondary" : "primary"}
              disabled={!connected}
              onClick={() => send({ type: matching ? "cancelMatch" : "match" })}
            >
              <Icon name="shuffle" size={18} />
              {matching ? "Hủy tìm đối thủ" : "Bắt đầu ghép đấu"}
            </Button>
          </article>

          <article className="online-setup-card room-setup-card">
            <span className="setup-card-icon">
              <Icon name="rooms" size={25} />
            </span>
            <span className="online-gate-kicker">PHÒNG BẰNG MÃ</span>
            <h2>Tạo phòng hoặc tham gia</h2>
            <form
              className="setup-join-form"
              onSubmit={(event) => {
                event.preventDefault();
                enterRoom(code);
              }}
            >
              <input
                aria-label="Mã phòng"
                placeholder="Ví dụ: A1B2C3"
                value={code}
                onChange={(event) =>
                  setCode(
                    event.target.value
                      .toUpperCase()
                      .replace(/[^A-F0-9]/g, "")
                      .slice(0, 6),
                  )
                }
                maxLength={6}
              />
              <Button type="submit" disabled={!canEnter || !roomPattern.test(code)}>
                Vào phòng <Icon name="arrow" size={17} />
              </Button>
            </form>
            <div className="setup-divider room-setup-divider">
              <span />
              hoặc tạo phòng mới
              <span />
            </div>
            <Button full className="setup-primary-action" disabled={!canEnter} onClick={() => enterRoom()}>
              <Icon name="plus" size={18} />
              Tạo phòng mới
              <Icon name="arrow" size={17} />
            </Button>
          </article>
        </section>
      </div>
    </>
  );
}
