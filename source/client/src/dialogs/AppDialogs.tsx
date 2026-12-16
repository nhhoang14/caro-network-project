import { useState } from "react";
import Modal from "../components/common/Modal";
import ReplayPanel, { type Replay } from "../components/game/ReplayPanel";
import OnlinePanel from "../components/online/OnlinePanel";
import type { useAuth } from "../hooks/useAuth";
import type { CaroSocket } from "../hooks/useCaroSocket";
import type { useGame } from "../hooks/useGame";
import HistoryPage from "../pages/HistoryPage";
import type { Dialog, HistoryItem } from "../types";
import AuthDialog from "./AuthDialog";
import ConfirmDialog from "./ConfirmDialog";
import LeaderboardDialog from "./LeaderboardDialog";
import ProfileDialog, { RenameDialog } from "./ProfileDialog";
import RulesDialog from "./RulesDialog";

type Props = {
  dialog: Dialog;
  setDialog: (dialog: Dialog) => void;
  auth: ReturnType<typeof useAuth>;
  socket: CaroSocket;
  game: ReturnType<typeof useGame>;
  history: HistoryItem[];
  notify: (message: string) => void;
};

export default function AppDialogs({ dialog, setDialog, auth, socket, game, history, notify }: Props) {
  const [replay, setReplay] = useState<Replay | null>(null);
  const { account } = auth;
  const { invitation, drawOfferFrom, send, onlineUsers, leaderboard, profileId, boardSize } = socket;
  const close = () => setDialog(null);
  const login = () => setDialog("auth");
  const done = (message: string) => {
    close();
    notify(message);
  };

  if (drawOfferFrom)
    return (
      <Modal key="draw" title="Đề nghị hòa cờ" size="compact">
        <ConfirmDialog
          decline="Tiếp tục đánh"
          accept="Đồng ý hòa"
          respond={(accept) => {
            if (send({ type: "drawResponse", accept })) socket.setDrawOfferFrom(null);
          }}
        >
          Đối thủ <strong>{drawOfferFrom}</strong> đề nghị hòa ván cờ này. Bạn có đồng ý không?
        </ConfirmDialog>
      </Modal>
    );

  if (invitation)
    return (
      <Modal key="invite" title="Lời mời thách đấu" size="compact">
        <ConfirmDialog
          decline="Từ chối"
          accept="Chấp nhận"
          respond={(accept) => {
            if (send({ type: "inviteResponse", invitationId: invitation.id, accept }))
              socket.setInvitation(null);
          }}
        >
          Kỳ thủ <strong>{invitation.fromName}</strong> muốn thách đấu một ván Caro cùng bạn!
        </ConfirmDialog>
      </Modal>
    );

  switch (dialog) {
    case "auth":
      return (
        <Modal
          key={dialog}
          title={account ? "Hồ sơ cá nhân" : "Đăng nhập tài khoản"}
          size="compact"
          onClose={close}
        >
          {account ? (
            <ProfileDialog
              account={account}
              myScore={leaderboard.find((item) => item.id === account.id)}
              lobbyScore={onlineUsers.find((item) => item.id === account.id)?.score}
              playing={game.isOnline && game.room.status === "playing"}
              onRename={() => setDialog("rename")}
              onLogout={async () => {
                await auth.logout();
                game.resetMode();
                done("Đã đăng xuất. Bạn đang ở chế độ Khách (chỉ đấu với máy).");
              }}
            />
          ) : (
            <AuthDialog login={auth.login} isOnline={game.isOnline} onSuccess={done} />
          )}
        </Modal>
      );
    case "rename":
      return (
        account && (
          <Modal key={dialog} title="Đổi tên hiển thị" size="compact" onClose={close}>
            <RenameDialog
              name={account.name}
              onClose={close}
              onSave={(name) => {
                if (send({ type: "rename", name })) close();
              }}
            />
          </Modal>
        )
      );
    case "onlinePlayers":
      return (
        <Modal key={dialog} title="Kỳ thủ trực tuyến" size="medium" onClose={close}>
          <OnlinePanel
            users={onlineUsers}
            myUserId={game.me}
            isOnline={game.isOnline}
            matching={socket.matching}
            onInvite={game.invite}
          />
        </Modal>
      );
    case "history":
      return (
        <Modal key={dialog} title="Những ván cờ đã qua" onClose={close}>
          <HistoryPage
            accountId={account?.id}
            history={history}
            serverHistory={socket.serverHistory}
            openReplay={(item) => {
              setReplay(item);
              setDialog("replay");
            }}
            onLogin={login}
          />
        </Modal>
      );
    case "replay":
      return (
        replay && (
          <Modal key={dialog} title="Xem lại ván đấu" onClose={close}>
            <ReplayPanel replay={replay} boardSize={boardSize} />
          </Modal>
        )
      );
    case "leaderboard":
      return (
        <Modal key={dialog} title="Bảng xếp hạng" size="wide" onClose={close}>
          <LeaderboardDialog leaderboard={leaderboard} profileId={profileId} />
        </Modal>
      );
    case "rules":
      return (
        <Modal key={dialog} title="Cách chơi" onClose={close}>
          <RulesDialog boardSize={boardSize} onClose={close} />
        </Modal>
      );
    case "practice":
    case "resign": {
      const practice = dialog === "practice";
      return (
        <Modal
          key={dialog}
          title={practice ? "Chuyển sang đấu với máy?" : "Dừng ván cờ tại đây?"}
          size="compact"
          onClose={close}
        >
          <ConfirmDialog
            danger
            decline="Ở lại chơi"
            accept={practice ? "Chuyển sang đấu với máy" : "Đầu hàng"}
            respond={(accepted) => {
              if (!accepted) return close();
              if (practice) return game.startPractice();
              if (send({ type: "resign" })) close();
            }}
          >
            {practice
              ? "Rời ván online đang chơi sẽ tính là thua. Sau đó bạn sẽ bắt đầu một ván mới với Caro Bot."
              : "Đầu hàng sẽ tính là thua ván này. Bạn có thể bắt đầu một ván mới sau đó."}
          </ConfirmDialog>
        </Modal>
      );
    }
    default:
      return null;
  }
}
