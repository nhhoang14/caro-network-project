import {
  useEffect,
  useRef,
  useState,
  type FormEvent,
} from "react";
import OnlinePanel from "./OnlinePanel";
import InvitePanel from "./InvitePanel";
import ReplayPanel, { type Replay } from "./ReplayPanel";
import GameCard from "./components/GameCard";
import MatchMovePanel from "./components/MatchMovePanel";
import { Icon, Mark } from "./components/GamePrimitives";
import { useCaroSocket } from "./hooks/useCaroSocket";
import { loadStored, saveStored } from "./lib/storage";
import { localHistoryWithoutServerDuplicates, serverMatchMode } from "./lib/matchHistory";
import { validateAuth, type AuthField, type AuthFieldErrors } from "./lib/authValidation";
import GamePage from "./pages/GamePage";
import OnlineSetupPage from "./pages/OnlineSetupPage";
import { authenticate, endSession, getCurrentAccount } from "./services/authApi";
import type { Account, Dialog, HistoryItem, Room } from "./types";

export default function App() {
  const [name, setName] = useState("Khách");
  const [account, setAccount] = useState<Account | null>(null);
  const [accountChecked, setAccountChecked] = useState(false);
  const [playMode, setPlayMode] = useState<"practice" | "online">(() =>
    new URLSearchParams(location.search).has("room") ? "online" : "practice",
  );
  const [authMode, setAuthMode] = useState<"login" | "register">("login");
  const [authUsername, setAuthUsername] = useState("");
  const [authPassword, setAuthPassword] = useState("");
  const [authPasswordConfirm, setAuthPasswordConfirm] = useState("");
  const [authBusy, setAuthBusy] = useState(false);
  const [authError, setAuthError] = useState("");
  const [authFieldErrors, setAuthFieldErrors] = useState<AuthFieldErrors>({});

  const [replaySource, setReplaySource] = useState<Replay | null>(null);
  const [code, setCode] = useState(
    () =>
      new URLSearchParams(location.search)
        .get("room")
        ?.toUpperCase()
        .slice(0, 6) || "",
  );
  const [invitedRoom] = useState(() => {
    const value =
      new URLSearchParams(location.search).get("room")?.toUpperCase() || "";
    return /^[A-F0-9]{6}$/.test(value) ? value : null;
  });
  const [chat, setChat] = useState("");
  const [toast, setToast] = useState("");
  const [dialog, setDialog] = useState<Dialog>(null);
  useEffect(() => {
    setAuthFieldErrors({});
  }, [authMode, dialog]);
  const [renameInput, setRenameInput] = useState("");
  const [sound, setSound] = useState(() => loadStored("caro-sound", false));
  const [history, setHistory] = useState<HistoryItem[]>([]);
  const [now, setNow] = useState(Date.now());
  const [rightTab, setRightTab] = useState<"moves" | "chat">("moves");
  const [reviewStep, setReviewStep] = useState<number | null>(null);
  const [reviewPlaying, setReviewPlaying] = useState(false);
  const audio = useRef<AudioContext | null>(null);
  const chatEnd = useRef<HTMLDivElement>(null);
  const recorded = useRef(new Set<string>());
  const roomEntryPending = useRef(false);
  const practiceRequested = useRef(false);
  const {
    onlineRoom,
    userId,
    connection,
    rooms,
    onlineUsers,
    onlineCount,
    matchingCount,
    matching,
    serverHistory,
    leaderboard,
    profileId,
    boardSize,
    clockOffset,
    invitation,
    setInvitation,
    drawOfferFrom,
    setDrawOfferFrom,
    send,
    reconnect,
    resetServerData,
  } = useCaroSocket(setToast);

  useEffect(() => {
    if (roomEntryPending.current && onlineRoom && !onlineRoom.bot) {
      roomEntryPending.current = false;
      setDialog(null);
    }
  }, [onlineRoom]);

  const fallbackRoom: Room = {
    id: "practice",
    round: "pending",
    size: boardSize,
    bot: true,
    board: Array(boardSize * boardSize).fill(null),
    status: "playing",
    turn: "X",
    players: [
      { id: userId || "you", name: name || "Bạn", online: connection === "online" },
      { id: "bot", name: "Caro Bot", online: true },
    ],
    moves: [],
    winner: null,
    line: [],
    reason: null,
    deadline: null,
    remaining: null,
    messages: [],
    rematch: [],
  };
  const room = onlineRoom || fallbackRoom;
  const isOnline = Boolean(onlineRoom && !onlineRoom.bot);
  const activeSize = room.size || boardSize || 15;
  const me = onlineRoom ? userId : userId || "you";
  const myIndex = room.players.findIndex((p) => p.id === me);
  const isSpectator = isOnline && myIndex === -1;
  const showOnlinePanels = Boolean(
    isOnline &&
      onlineRoom &&
      (isSpectator || room.players.length > 1 || room.moves.length > 0 || room.status === "finished"),
  );
  const mySymbol = myIndex === 1 ? "O" : "X";
  const paused =
    isOnline &&
    room.status === "playing" &&
    room.players.some((p) => !p.online);
  const myTurn = !isSpectator && room.status === "playing" && room.turn === mySymbol && !paused;
  const canMove = myTurn && connection === "online" && Boolean(onlineRoom);
  const opponent = room.players.find((p) => p.id !== me);
  const remaining = room.deadline
    ? Math.max(0, Math.ceil((room.deadline - now - clockOffset) / 1000))
    : room.remaining != null
      ? Math.ceil(room.remaining / 1000)
      : 30;
  const myScore = leaderboard.find((score) => score.id === profileId);
  const playerReady = Boolean(account);

  function notify(message: string) {
    setToast(message);
  }
  useEffect(() => {
    let active = true;
    getCurrentAccount()
      .then((current) => {
        if (active && current) {
          setAccount(current);
          setName(current.name);
          try {
            const saved = localStorage.getItem("caro-history-" + current.id);
            if (saved) setHistory(JSON.parse(saved));
          } catch {}
        } else if (active) {
          setAccount(null);
          setName("Khách");
          setHistory([]);
        }
      })
      .catch(() => {
        if (active) {
          setAccount(null);
          setName("Khách");
          setHistory([]);
        }
      })
      .finally(() => {
        if (active) setAccountChecked(true);
      });
    return () => { active = false; };
  }, []);
  function editAuthField(field: AuthField, value: string) {
    if (field === "username") setAuthUsername(value);
    else if (field === "password") setAuthPassword(value);
    else setAuthPasswordConfirm(value);
    setAuthFieldErrors({});
    setAuthError("");
  }

  async function submitAuth(event: FormEvent) {
    event.preventDefault();
    if (authBusy) return;
    if (isOnline) { setAuthError("Hãy rời phòng trước khi đổi tài khoản."); return; }
    const errors = validateAuth(authMode, authUsername, authPassword, authPasswordConfirm);
    setAuthFieldErrors(errors);
    const message = Object.values(errors)[0];
    if (message) {
      setAuthError(message);
      return;
    }
    setAuthBusy(true);
    setAuthError("");
    try {
      const next = await authenticate(authMode, authUsername, authPassword);
      setAccount(next);
      setName(next.name);
      recorded.current.clear();
      try {
        const saved = localStorage.getItem("caro-history-" + next.id);
        if (saved) setHistory(JSON.parse(saved));
        else setHistory([]);
      } catch {
        setHistory([]);
      }
      resetServerData();
      setAuthPassword("");
      setAuthPasswordConfirm("");
      setDialog(null);
      reconnect();
      notify(authMode === "register" ? "Đã tạo tài khoản và đăng nhập." : "Đăng nhập thành công.");
    } catch (error) {
      const message = error instanceof Error ? error.message : "Không thể kết nối server.";
      setAuthError(message);
      if (/Tên tài khoản đã|Tên tài khoản cần/.test(message)) {
        setAuthFieldErrors({ username: message });
      } else if (/Mật khẩu cần/.test(message)) {
        setAuthFieldErrors({ password: message });
      } else if (/Tên tài khoản hoặc mật khẩu không đúng/.test(message)) {
        setAuthFieldErrors({ username: message, password: message });
      }
    } finally { setAuthBusy(false); }
  }
  async function logout() {
    if (isOnline && room.status === "playing") {
      setAuthError("Hãy kết thúc hoặc rời ván đang chơi trước khi đăng xuất.");
      return;
    }
    setAuthBusy(true);
    setAuthError("");
    try {
      if (onlineRoom) send({ type: "leave" });
      await endSession();
      setAccount(null);
      setName("Khách");
      recorded.current.clear();
      setHistory([]);
      try {
        localStorage.removeItem("caro-name");
      } catch {}
      setPlayMode("practice");
      resetServerData(true);
      setDialog(null);
      reconnect();
      notify("Đã đăng xuất. Bạn đang ở chế độ Khách (chỉ đấu với máy).");
    } catch (error) {
      setAuthError(error instanceof Error ? error.message : "Không thể kết nối server.");
    } finally { setAuthBusy(false); }
  }
  function beep() {
    if (!sound) return;
    try {
      audio.current ??= new AudioContext();
      void audio.current.resume();
      const oscillator = audio.current.createOscillator(),
        gain = audio.current.createGain();
      oscillator.type = "sine";
      oscillator.frequency.value = 510;
      gain.gain.setValueAtTime(0.06, audio.current.currentTime);
      gain.gain.exponentialRampToValueAtTime(
        0.001,
        audio.current.currentTime + 0.1,
      );
      oscillator.connect(gain);
      gain.connect(audio.current.destination);
      oscillator.start();
      oscillator.stop(audio.current.currentTime + 0.1);
    } catch {
      /* audio unavailable */
    }
  }
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 250);
    return () => clearInterval(timer);
  }, []);
  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(""), 4000);
    return () => clearTimeout(timer);
  }, [toast]);
  useEffect(() => {
    if (account) {
      saveStored("caro-name", name);
    }
  }, [name, account]);
  useEffect(() => {
    saveStored("caro-sound", sound);
  }, [sound]);
  useEffect(() => {
    if (onlineRoom) {
      setPlayMode(onlineRoom.bot ? "practice" : "online");
    }
  }, [onlineRoom]);
  useEffect(() => {
    const container = chatEnd.current?.parentElement;
    container?.scrollTo({ top: container.scrollHeight, behavior: "smooth" });
  }, [room.messages.length, rightTab]);
  useEffect(() => {
    setReviewStep(null);
    setReviewPlaying(false);
  }, [room.round]);
  useEffect(() => {
    if (room.status === "playing" && reviewStep !== null) {
      setReviewStep(null);
      setReviewPlaying(false);
    }
  }, [room.moves.length]);
  useEffect(() => {
    if (!reviewPlaying) return;
    const step = reviewStep ?? 0;
    if (step >= room.moves.length) {
      setReviewPlaying(false);
      return;
    }
    const timer = setTimeout(() => {
      const next = step + 1;
      if (next >= room.moves.length && room.status === "playing") {
        setReviewPlaying(false);
        setReviewStep(null);
      } else {
        setReviewStep(next);
      }
    }, 650);
    return () => clearTimeout(timer);
  }, [reviewPlaying, reviewStep, room.moves.length, room.status]);
  useEffect(() => {
    if (onlineRoom || playMode !== "practice" || connection !== "online") {
      practiceRequested.current = false;
      return;
    }
    if (practiceRequested.current) return;
    practiceRequested.current = true;
    send({ type: "practice", name: name.trim() || undefined });
  }, [onlineRoom, playMode, connection, name, send]);
  useEffect(() => {
    if (!account) return;
    if (room.status !== "finished" || isSpectator) return;
    const id = `${room.round}-${me}`;
    if (recorded.current.has(id)) return;
    recorded.current.add(id);
    const isZeroMoveTimeout =
      room.reason === "timeout" && (!room.moves || !room.moves.length);
    const effectiveWinner = isZeroMoveTimeout ? null : room.winner;
    const item = {
      id,
      roundId: room.round,
      opponent: opponent?.name || (isOnline ? "Đối thủ" : "Caro Bot"),
      result: !effectiveWinner ? "Hòa" : effectiveWinner === me ? "Thắng" : "Thua",
      moves: room.moves.length,
      at: Date.now(),
      mode: isOnline ? "Online" : "Đấu với máy",
      sequence: room.moves.map((move) => ({ ...move })),
      players: room.players.map((player) => ({ name: player.name })),
    };
    setHistory((current) => {
      const next = [item, ...current.filter((h) => h.id !== id)].slice(0, 30);
      // Khi là Khách (chưa đăng nhập): KHÔNG lưu vào database/storage, CHỈ lưu trên RAM
      if (account) {
        try {
          localStorage.setItem("caro-history-" + account.id, JSON.stringify(next));
        } catch {}
      }
      return next;
    });
  }, [account, room.status, room.winner, room.reason]);
  useEffect(() => {
    if (!dialog) return;
    const previous = document.activeElement as HTMLElement | null;
    const modal = document.querySelector<HTMLElement>(".modal");
    const focusable = () => [
      ...(modal?.querySelectorAll<HTMLElement>(
        "button:not(:disabled), input, a[href]",
      ) || []),
    ];
    focusable()[0]?.focus();
    function keyboard(event: KeyboardEvent) {
      if (event.key === "Escape") setDialog(null);
      if (event.key === "Tab") {
        const items = focusable(),
          first = items[0],
          last = items.at(-1);
        if (event.shiftKey && document.activeElement === first) {
          event.preventDefault();
          last?.focus();
        } else if (!event.shiftKey && document.activeElement === last) {
          event.preventDefault();
          first?.focus();
        }
      }
    }
    document.addEventListener("keydown", keyboard);
    return () => {
      document.removeEventListener("keydown", keyboard);
      previous?.focus();
    };
  }, [dialog]);

  function move(index: number) {
    if (room.board[index]) return;
    if (connection !== "online" || !onlineRoom) {
      notify("Đang kết nối server, vui lòng thử lại sau ít giây.");
      return;
    }
    if (!canMove) return;
    beep();
    send({ type: "move", index });
  }
  function enterRoom(roomId?: string) {
    if (!account) {
      notify("Vui lòng đăng nhập tài khoản để vào phòng online.");
      setAuthMode("login");
      setAuthError("");
      setDialog("auth");
      return;
    }
    if (isOnline || matching) {
      notify("Hãy rời phòng hiện tại trước khi vào phòng khác.");
      return;
    }
    if (roomId != null && !/^[A-F0-9]{6}$/.test(roomId.trim().toUpperCase())) {
      notify("Mã phòng gồm 6 ký tự, ví dụ A1B2C3.");
      return;
    }
    const command = roomId == null
      ? { type: "create" as const, name: name.trim() }
      : { type: "join" as const, name: name.trim(), roomId };
    if (send(command)) {
      roomEntryPending.current = true;
      setPlayMode("online");
    }
  }
  function newPractice() {
    recorded.current.clear();
    send({ type: "practice", name: name.trim() || undefined });
  }
  function startPractice() {
    if (isOnline && !send({ type: "leave" })) return;
    setPlayMode("practice");
    newPractice();
    setDialog(null);
  }
  function choosePractice() {
    if (isOnline && room.status === "playing" && !isSpectator) setDialog("practice");
    else if (isOnline) startPractice();
    else {
      setPlayMode("practice");
      setDialog(null);
    }
  }
  function chooseOnline() {
    if (!account) {
      notify("Vui lòng đăng nhập tài khoản để tham gia đấu online.");
      setAuthMode("login");
      setAuthError("");
      setDialog("auth");
      return;
    }
    if (onlineRoom?.bot) send({ type: "leave" });
    setPlayMode("online");
    setDialog(null);
  }
  function openRooms() {
    if (account) {
      if (onlineRoom?.bot) send({ type: "leave" });
      setPlayMode("online");
    }
    setDialog("rooms");
  }
  function requestLogin(message: string) {
    notify(message);
    setAuthMode("login");
    setAuthError("");
    setDialog("auth");
  }
  function findMatch() {
    if (!account) {
      notify("Vui lòng đăng nhập tài khoản để ghép đấu online.");
      setAuthMode("login");
      setAuthError("");
      setDialog("auth");
      return;
    }
    if (isOnline) { notify("Hãy rời phòng hiện tại trước."); return; }
    if (send({ type: matching ? "cancelMatch" : "match", name: name.trim() })) {
      setPlayMode("online");
      setDialog(null);
    }
  }
  function openReplay(replay: Replay) {
    setReplaySource({ ...replay, size: replay.size || boardSize });
    setDialog("replay");
  }
  function undo() {
    if (isOnline || !onlineRoom?.bot || !room.moves.length || room.status === "finished") return;
    setReviewPlaying(false);
    setReviewStep(null);
    send({ type: "undo" });
  }
  function selectReviewStep(step: number | null) {
    setReviewPlaying(false);
    setReviewStep(step);
  }
  function toggleReviewPlay() {
    if (!room.moves.length) return;
    if (reviewPlaying) {
      setReviewPlaying(false);
      return;
    }
    if (reviewStep === null || reviewStep >= room.moves.length) {
      setReviewStep(0);
    }
    setReviewPlaying(true);
  }
  function submitChat(event: FormEvent) {
    event.preventDefault();
    if (chat.trim() && send({ type: "chat", text: chat.trim() })) setChat("");
  }
  function boardKeyboard(
    event: React.KeyboardEvent<HTMLButtonElement>,
    index: number,
  ) {
    const delta: Record<string, number> = {
      ArrowLeft: -1,
      ArrowRight: 1,
      ArrowUp: -activeSize,
      ArrowDown: activeSize,
    };
    if (event.key in delta) {
      event.preventDefault();
      const next = Math.max(
        0,
        Math.min(activeSize * activeSize - 1, index + delta[event.key]),
      );
      document
        .querySelector<HTMLButtonElement>(`[data-cell="${next}"]`)
        ?.focus();
    }
  }
  const localOnlyHistory = localHistoryWithoutServerDuplicates(history, serverHistory);
  const isZeroMoveTimeout =
    room.status === "finished" &&
    room.reason === "timeout" &&
    (!room.moves || !room.moves.length);
  const effectiveWinner = isZeroMoveTimeout ? null : room.winner;
  const resultText = isSpectator
    ? effectiveWinner
      ? `${room.players.find((p) => p.id === effectiveWinner)?.name || "Người chơi"} chiến thắng!`
      : "Ván đấu hòa"
    : room.status === "finished"
      ? !effectiveWinner
        ? isZeroMoveTimeout
          ? "Ván cờ xử hòa (0 nước đi)"
          : "Một ván hòa đầy cân sức!"
        : effectiveWinner === me
          ? "Bạn đã chiến thắng!"
          : `${opponent?.name || "Đối thủ"} đã chiến thắng`
      : "";
  const reasonText: Record<string, string> = {
    five: "5 quân liên tiếp — một nước đi thật đẹp.",
    draw: "Bàn cờ đã kín. Hẹn nhau ở ván tiếp theo!",
    timeout: !room.moves.length
      ? "Hết thời gian khi chưa đánh bước nào. Xử hòa cho hai bên."
      : "Ván đấu kết thúc do hết thời gian.",
    resign: "Ván đấu kết thúc do đầu hàng.",
    leave: "Đối thủ đã rời phòng hoặc mất kết nối quá 30 giây.",
  };
  const rematchRequested = room.rematch.includes(me);
  const rematchRequester = room.rematch.length === 1 ? room.rematch[0] : null;
  const opponentRequestedRematch = Boolean(
    isOnline && rematchRequester && rematchRequester !== me,
  );
  const rematchRequesterName = room.players.find(
    (player) => player.id === rematchRequester,
  )?.name;

  return (
    <div className="app-shell">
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
          <button
            className={!dialog ? "nav-item active" : "nav-item"}
            onClick={() => setDialog(null)}
          >
            <Icon name="grid" />
            <span className="nav-text">Bàn cờ</span>
            <span className="nav-active-dot" />
          </button>
          <button
            className={`nav-item ${dialog === "rooms" ? "active" : ""}`}
            onClick={openRooms}
          >
            <Icon name="rooms" />
            <span className="nav-text">Phòng chơi</span><span className="count-badge">{rooms.length}</span>
          </button>
          <button
            className={`nav-item ${dialog === "onlinePlayers" ? "active" : ""}`}
            onClick={() => setDialog("onlinePlayers")}
          >
            <Icon name="users" />
            <span className="nav-text">Kỳ thủ online</span>
            <span className="count-badge">{onlineUsers.length}</span>
          </button>
          <button
            className={`nav-item ${dialog === "history" ? "active" : ""}`}
            onClick={() => setDialog("history")}
          >
            <Icon name="history" />
            <span className="nav-text">Lịch sử</span>
          </button>
          <button className={`nav-item ${dialog === "leaderboard" ? "active" : ""}`} onClick={() => setDialog("leaderboard")}>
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
        {account ? <div
          className="sidebar-bottom"
          style={{ cursor: "pointer" }}
          onClick={() => {
            setAuthError("");
            setDialog("auth");
          }}
          title="Hồ sơ cá nhân & Đổi tên, Đăng xuất"
        >
          <div className="avatar">{account.name.charAt(0).toUpperCase()}</div>
          <div>
            <strong>{account.name}</strong>
            <span>@{account.username}</span>
          </div>
          <span className="green-dot" />
        </div> : <div className="sidebar-bottom">
          <button
            className="button primary full"
            type="button"
            aria-label="Đăng nhập"
            onClick={() => {
              setAuthMode("login");
              setAuthError("");
              setDialog("auth");
            }}
          >
            <Icon name="user" size={18} />
            <span className="nav-text">Đăng nhập</span>
          </button>
        </div>}
      </aside>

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
            {playMode === "online" && playerReady && (
              <button
                className="button secondary room-browse"
                onClick={() => setDialog("rooms")}
              >
                <Icon name="rooms" size={18} />
                Khám phá phòng
                <Icon name="arrow" size={17} />
              </button>
            )}
          </section>

        <section className="mode-picker" aria-label="Chọn chế độ chơi">
          <div className="mode-options">
            <button type="button" className={`mode-option ${playMode === "practice" ? "selected" : ""}`} aria-pressed={playMode === "practice"} onClick={choosePractice}>
              <Icon name="bot" size={20} /><span>Đấu với máy<small>Luyện tập cùng Caro Bot</small></span>
            </button>
            <button type="button" className={`mode-option ${playMode === "online" ? "selected" : ""}`} aria-pressed={playMode === "online"} onClick={chooseOnline}>
              <Icon name="link" size={20} /><span>Đấu online<small>Tạo phòng, mời bạn bằng QR</small></span>
            </button>
          </div>
          {(playMode === "practice" || isSpectator || isOnline) && <p>{playMode === "practice"
            ? "Bạn cầm X và đi trước. Bấm vào ô trống để đánh, Caro Bot sẽ tự đáp lại."
            : isSpectator
              ? `Bạn đang xem trực tiếp phòng #${room.id} cùng ${room.spectators || 0} khán giả.`
              : isOnline
                ? "Bạn đang ở phòng online. Chọn Đấu với máy để chuyển sang luyện tập."
                : null}</p>}
        </section>
        {playMode === "online" && account && !isOnline && invitedRoom && (
            <section
              className="invitation-banner"
              aria-label="Lời mời vào phòng"
            >
              <div>
                <strong>Bạn được mời vào phòng #{invitedRoom}</strong>
                <p>Tham gia phòng với tài khoản <strong>{account.name}</strong> (@{account.username}).</p>
              </div>
              <button
                className="button primary"
                disabled={connection !== "online"}
                onClick={() => enterRoom(invitedRoom)}
              >
                Vào phòng
              </button>
            </section>
          )}
          <div className={`game-layout ${playMode === "practice" ? "practice-layout" : !isOnline ? "online-setup-layout" : "online-layout"}`}>
            {!accountChecked ? (
              <section className="online-gate-card" aria-live="polite">
                <span className="online-gate-icon"><Icon name={playMode === "practice" ? "bot" : "link"} size={28} /></span>
                <h2>Đang chuẩn bị bàn chơi…</h2>
                <p>Chỉ một chút nữa thôi.</p>
              </section>
            ) : playMode === "online" && !account ? (
              <section className="online-gate-card" aria-label="Yêu cầu đăng nhập để đấu online">
                <span className="online-gate-kicker">CHẾ ĐỘ ĐẤU ONLINE</span>
                <span className="online-gate-icon"><Icon name="link" size={28} /></span>
                <h2>Đăng nhập để đấu online</h2>
                <p>Bạn đang ở chế độ Khách (chỉ được chơi với bot). Vui lòng đăng nhập tài khoản để tạo phòng, ghép trận hoặc thách đấu cùng các kỳ thủ khác.</p>
                <div style={{ display: "flex", gap: "12px", justifyContent: "center", marginTop: "1.2rem", flexWrap: "wrap" }}>
                  <button className="button primary" type="button" onClick={() => { setAuthMode("login"); setAuthError(""); setDialog("auth"); }}>
                    <Icon name="user" size={17} /> Đăng nhập / Đăng ký
                  </button>
                  <button className="button secondary" type="button" onClick={() => choosePractice()}>
                    <Icon name="bot" size={17} /> Chơi với bot
                  </button>
                </div>
              </section>
            ) : playMode === "practice" || isOnline ? <GameCard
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
              onMove={move}
              onBoardKeyDown={boardKeyboard}
              onToggleSound={() => setSound(!sound)}
              reviewStep={reviewStep}
              onExitReview={() => selectReviewStep(null)}
            /> : (
              <section className="online-entry-grid" aria-label="Chọn cách đấu online">
                <article className="online-setup-card matchmaking-setup-card">
                  <span className="setup-card-icon"><Icon name="shuffle" size={25} /></span>
                  <span className="online-gate-kicker">GHÉP ĐẤU TỰ ĐỘNG</span>
                  <h2>{matching ? "Đang tìm đối thủ…" : "Tìm đối thủ phù hợp"}</h2>
                  <p>{matching
                    ? "Bạn đang ở trong hàng chờ. Có thể hủy bất cứ lúc nào nếu muốn chọn cách chơi khác."
                    : "Vào hàng chờ và để server tự động kết nối bạn với một người chơi khác đang sẵn sàng."}</p>
                  <div className="matchmaking-stats">
                    <span><strong>{onlineCount}</strong> đang kết nối</span>
                    <span><strong>{matchingCount}</strong> đang chờ ghép</span>
                  </div>
                  <button
                    className={`button full setup-match-button ${matching ? "secondary" : "primary"}`}
                    disabled={connection !== "online"}
                    onClick={findMatch}
                  >
                    <Icon name="shuffle" size={18} />
                    {matching ? "Hủy tìm đối thủ" : "Bắt đầu ghép đấu"}
                  </button>
                  <small>Hệ thống ghép tự động · Không cần mã phòng</small>
                </article>

                <article className="online-setup-card room-setup-card">
                  <span className="setup-card-icon"><Icon name="rooms" size={25} /></span>
                  <span className="online-gate-kicker">PHÒNG RIÊNG</span>
                  <h2>Tạo hoặc tìm phòng</h2>
                  <p>Tạo phòng để mời bạn bè, xem danh sách phòng đang mở hoặc tham gia nhanh bằng mã.</p>
                  <button
                    className="button primary full setup-primary-action"
                    disabled={connection !== "online" || matching}
                    onClick={() => enterRoom()}
                  >
                    <Icon name="plus" size={18} />
                    Tạo phòng mới
                    <Icon name="arrow" size={17} />
                  </button>
                  <button className="button secondary full" type="button" onClick={() => setDialog("rooms")}>
                    <Icon name="rooms" size={17} />
                    Xem phòng đang mở{rooms.length ? ` · ${rooms.length}` : ""}
                  </button>
                  <div className="setup-divider"><span />hoặc nhập mã phòng<span /></div>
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
                      onChange={(event) => setCode(event.target.value.toUpperCase().replace(/[^A-F0-9]/g, "").slice(0, 6))}
                      maxLength={6}
                    />
                    <button type="submit" className="button primary" disabled={connection !== "online" || matching || code.length !== 6}>
                      Vào phòng <Icon name="arrow" size={17} />
                    </button>
                  </form>
                </article>
              </section>
            )}

            {playMode === "practice" && (
              <aside className="right-column practice-side">
                <section className="right-tab-card" aria-label="Bảng thông tin ván đấu">
                  <div className="match-move-heading">
                    <h2><Icon name="history" size={18} /> Nước đi</h2>
                    <span>{room.moves.length}</span>
                  </div>
                  <MatchMovePanel
                    moves={room.moves}
                    size={activeSize}
                    reviewStep={reviewStep}
                    reviewPlaying={reviewPlaying}
                    onSelectStep={selectReviewStep}
                    onTogglePlay={toggleReviewPlay}
                  />
                  {room.status === "finished" && (
                    <div className="result-panel" role="status">
                      <span className="result-icon"><Icon name="trophy" size={23} /></span>
                      <div>
                        <strong>{resultText}</strong>
                        <p>{reasonText[room.reason || "five"]}</p>
                      </div>
                    </div>
                  )}
                  <div className="game-actions">
                    {room.status === "finished" ? (
                      <>
                        <button type="button" className="text-button primary-action" onClick={newPractice}>
                          <Icon name="undo" size={17} /> Đấu lại
                        </button>
                      </>
                    ) : (
                      <>
                        <button className="text-button" disabled={isOnline || !room.moves.length} onClick={undo}>
                          <Icon name="undo" size={17} /> Đi lại
                        </button>
                        <button className="text-button resign" disabled={room.status !== "playing" || isSpectator} onClick={() => setDialog("resign")}>
                          <Icon name="flag" size={17} /> Đầu hàng
                        </button>
                      </>
                    )}
                  </div>
                </section>
              </aside>
            )}

            {playMode === "online" && isOnline && <aside className={`right-column online-side ${showOnlinePanels ? "online-live-side" : "online-waiting-side"}`}>
              {showOnlinePanels ? (
                <section className="right-tab-card" aria-label="Bảng thông tin ván đấu">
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
                  {rightTab === "moves" ? (
                    <MatchMovePanel
                      moves={room.moves}
                      size={activeSize}
                      reviewStep={reviewStep}
                      reviewPlaying={reviewPlaying}
                      onSelectStep={selectReviewStep}
                      onTogglePlay={toggleReviewPlay}
                    />
                  ) : (
                    <div className="right-tab-chat">
                      <div
                        className="chat-messages"
                        role="log"
                        aria-label="Tin nhắn trong phòng"
                        aria-live="polite"
                      >
                        {room.messages.length ? (
                          room.messages.map((message) => (
                            <div
                              key={message.id}
                              className={`message ${message.userId === me ? "mine" : ""}`}
                            >
                              <div className="message-meta">
                                <strong>
                                  {message.userId === me ? "Bạn" : message.name}
                                </strong>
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
                      <form className="chat-form" onSubmit={submitChat}>
                        <input
                          aria-label="Nội dung tin nhắn"
                          value={chat}
                          onChange={(e) => setChat(e.target.value)}
                          maxLength={300}
                          placeholder="Gửi một lời chào…"
                          disabled={!isOnline || isSpectator || connection !== "online"}
                        />
                        <button
                          aria-label="Gửi tin nhắn"
                          type="submit"
                          disabled={
                            !isOnline || isSpectator || !chat.trim() || connection !== "online"
                          }
                        >
                          <Icon name="send" size={17} />
                        </button>
                      </form>
                    </div>
                  )}
                  {room.status === "finished" && (
                    <div className="result-panel" role="status">
                      <span className="result-icon"><Icon name="trophy" size={23} /></span>
                      <div>
                        <strong>{resultText}</strong>
                        <p>
                          {opponentRequestedRematch
                            ? `${rematchRequesterName || "Đối thủ"} mời bạn đấu lại.`
                            : rematchRequested
                              ? "Đã gửi lời mời đấu lại. Đang chờ đối thủ xác nhận…"
                              : reasonText[room.reason || "five"]}
                        </p>
                      </div>
                    </div>
                  )}
                  <div className="game-actions">
                    {room.status === "finished" ? (
                      <>
                        {!isSpectator && !opponentRequestedRematch && (
                          <button
                            type="button"
                            className="text-button primary-action"
                            disabled={rematchRequested}
                            onClick={() => send({ type: "rematch" })}
                          >
                            <Icon name="undo" size={17} />
                            {rematchRequested ? "Đang chờ…" : "Đấu lại"}
                          </button>
                        )}
                        {opponentRequestedRematch && (
                          <>
                            <button type="button" className="text-button primary-action" onClick={() => send({ type: "rematch" })}>
                              <Icon name="undo" size={17} /> Đồng ý
                            </button>
                            <button type="button" className="text-button" onClick={() => send({ type: "rematchDecline" })}>
                              Từ chối
                            </button>
                          </>
                        )}
                        <button type="button" className="text-button resign" onClick={() => send({ type: "leave" })}>
                          <Icon name="exit" size={17} /> Thoát
                        </button>
                      </>
                    ) : (
                      <>
                        {!isSpectator && room.status === "playing" && (
                          <button className="text-button" disabled={Boolean(room.drawOfferedBy)} onClick={() => send({ type: "drawOffer" })}>
                            <Icon name="handshake" size={17} /> {room.drawOfferedBy === me
                              ? "Đang chờ hòa…"
                              : room.drawOfferedBy ? "Đối thủ xin hòa…" : "Xin hòa"}
                          </button>
                        )}
                        <button className="text-button resign" disabled={room.status !== "playing" || isSpectator} onClick={() => setDialog("resign")}>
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
                  <div style={{ fontWeight: 600, fontSize: "1.05rem" }}>{account ? `${account.name} (@${account.username})` : name}</div>
                </div>
                {!isSpectator && room.status === "waiting" && room.players[0]?.id === me && (
                  <div className="room-visibility-card">
                    <span className="field-label">Chế độ phòng</span>
                    <div className="room-visibility-switch" role="group" aria-label="Chế độ phòng">
                      <button
                        type="button"
                        className={room.isPrivate !== false ? "active" : ""}
                        onClick={() => send({ type: "roomVisibility", isPrivate: true })}
                      >
                        Riêng tư
                      </button>
                      <button
                        type="button"
                        className={room.isPrivate === false ? "active" : ""}
                        onClick={() => send({ type: "roomVisibility", isPrivate: false })}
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
                {!isSpectator && <InvitePanel roomId={room.id} notify={notify} />}
                {isSpectator && <div className="spectator-card"><Icon name="eye" size={23} /><strong>Chế độ khán giả</strong><span>Bạn đang theo dõi ván cờ trực tiếp. Nước đi và chat chỉ dành cho hai người chơi.</span></div>}
                <button
                  className="leave-button"
                  onClick={() => setDialog("leave")}
                >
                  <Icon name="exit" size={15} />
                  Rời phòng
                </button>
                <div className="connect-footnote">
                  <Icon name="shield" size={13} />
                  {account ? `Tài khoản @${account.username}` : "Đang chơi online"}
                </div>
              </section>
              )}
            </aside>}
          </div>

          <footer>
            <span>
              <span className="footer-brand">caroclub</span> Một chút chiến
              thuật. Một chút kết nối.
            </span>
          </footer>
        </main>
      </div>

            {invitation && (
        <div className="modal-backdrop" style={{ zIndex: 9999 }}>
          <div className="modal" role="dialog" aria-modal="true" style={{ maxWidth: 420 }}>
            <div className="modal-header"><h2>Lời mời thách đấu</h2></div>
            <p style={{ margin: "16px 0", fontSize: 16 }}>
              Kỳ thủ <strong>{invitation.fromName}</strong> muốn thách đấu một ván Caro cùng bạn!
            </p>
            <div className="modal-actions" style={{ display: "flex", gap: 12 }}>
              <button type="button" className="button secondary" style={{ flex: 1 }} onClick={() => { send({ type: "inviteResponse", invitationId: invitation.id, accept: false }); setInvitation(null); }}>Từ chối</button>
              <button type="button" className="button primary" style={{ flex: 1 }} onClick={() => { send({ type: "inviteResponse", invitationId: invitation.id, accept: true }); setInvitation(null); }}>Chấp nhận</button>
            </div>
          </div>
        </div>
      )}
      {drawOfferFrom && (
        <div className="modal-backdrop" style={{ zIndex: 9999 }}>
          <div className="modal" role="dialog" aria-modal="true" style={{ maxWidth: 420 }}>
            <div className="modal-header"><h2>Đề nghị hòa cờ</h2></div>
            <p style={{ margin: "16px 0", fontSize: 16 }}>
              Đối thủ <strong>{drawOfferFrom}</strong> đề nghị hòa ván cờ này. Bạn có đồng ý không?
            </p>
            <div className="modal-actions" style={{ display: "flex", gap: 12 }}>
              <button type="button" className="button secondary" style={{ flex: 1 }} onClick={() => { send({ type: "drawResponse", accept: false }); setDrawOfferFrom(null); }}>Tiếp tục đánh</button>
              <button type="button" className="button primary" style={{ flex: 1 }} onClick={() => { send({ type: "drawResponse", accept: true }); setDrawOfferFrom(null); }}>Đồng ý hòa</button>
            </div>
          </div>
        </div>
      )}
      {toast && (
        <div className="toast" role="status">
          <Icon name="bolt" size={18} />
          {toast}
          <button aria-label="Đóng thông báo" onClick={() => setToast("")}>
            <Icon name="close" size={16} />
          </button>
        </div>
      )}
      {dialog && (
        <div
          className="modal-backdrop"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) setDialog(null);
          }}
        >
          <section
            className="modal"
            role="dialog"
            aria-modal="true"
            aria-labelledby="modal-title"
            style={{
              maxWidth:
                dialog === "auth" || dialog === "rename" || dialog === "resign" || dialog === "practice" || dialog === "leave"
                  ? 420
                  : dialog === "onlinePlayers"
                    ? 500
                    : dialog === "rooms"
                      ? 540
                      : dialog === "leaderboard"
                        ? 720
                        : 600,
              width: "95vw",
            }}
          >
            <div className="modal-heading">
              <h2 id="modal-title">
                {dialog === "auth"
                  ? account ? "Hồ sơ cá nhân" : "Đăng nhập tài khoản"
                  : dialog === "rooms"
                  ? "Tìm bạn cùng chơi"
                  : dialog === "history"
                    ? "Những ván cờ đã qua"
                  : dialog === "leaderboard"
                    ? "Bảng xếp hạng"
                  : dialog === "replay"
                    ? "Xem lại ván đấu"
                    : dialog === "onlinePlayers" ? "Kỳ thủ trực tuyến" : dialog === "rename" ? "Đổi tên hiển thị" : dialog === "rules"
                      ? "Caro, dễ chơi mà khó đoán."
                      : dialog === "resign"
                        ? "Dừng ván cờ tại đây?"
                      : dialog === "practice"
                        ? "Chuyển sang đấu với máy?"
                        : "Bạn muốn rời phòng?"}
              </h2>
              <button
                className="icon-button"
                aria-label="Đóng"
                onClick={() => setDialog(null)}
              >
                <Icon name="close" />
              </button>
            </div>
            {dialog === "auth" && (account ? (
              <div className="auth-profile" style={{ textAlign: "center", padding: "10px 0" }}>
                <div
                  className="auth-profile-avatar"
                  style={{
                    width: 64,
                    height: 64,
                    fontSize: 26,
                    borderRadius: "50%",
                    margin: "0 auto 12px",
                    display: "flex",
                    alignItems: "center",
                    justifyContent: "center",
                    background: "linear-gradient(135deg, #0284c7, #0369a1)",
                    color: "white",
                    fontWeight: 700,
                  }}
                >
                  {account.name.charAt(0).toUpperCase()}
                </div>
                <strong style={{ fontSize: 18, display: "block", color: "#1e293b" }}>{account.name}</strong>
                <span style={{ color: "#64748b", fontSize: 13, display: "block", marginTop: 2 }}>@{account.username}</span>

                <div className="auth-profile-stats">
                  <div className="auth-profile-stat auth-profile-stat-score">
                    <small>Điểm online</small>
                    <strong>
                      {Number(myScore ? (typeof myScore.score === "number" ? myScore.score : (myScore.wins * 1.0 + myScore.draws * 0.5)) : 0).toFixed(1)} đ
                    </strong>
                  </div>
                  <div className="auth-profile-stat">
                    <small>Thành tích</small>
                    <strong>
                      {myScore?.wins ?? 0}T · {myScore?.played ?? 0} ván
                    </strong>
                  </div>
                </div>

                <div style={{ display: "flex", flexDirection: "column", gap: 8, width: "100%", marginTop: 10 }}>
                  <button
                    type="button"
                    className="button primary full"
                    onClick={() => { setRenameInput(name); setDialog("rename"); }}
                  >
                    <Icon name="edit" size={15} /> Đổi tên hiển thị
                  </button>
                  {authError && <p className="auth-error" role="alert">{authError}</p>}
                  <button
                    className="button secondary full"
                    style={{ borderColor: "#fca5a5", color: "#dc2626" }}
                    onClick={logout}
                    disabled={authBusy || (isOnline && room.status === "playing")}
                  >
                    <Icon name="exit" size={15} /> Đăng xuất
                  </button>
                </div>
                {isOnline && room.status === "playing" && <small style={{ color: "#ef4444", marginTop: 8, display: "block" }}>Hãy kết thúc hoặc rời ván hiện tại để đăng xuất.</small>}
              </div>
            ) : (
              <>
                <div className="auth-tabs" role="group" aria-label="Chọn cách vào tài khoản">
                  <button className={authMode === "login" ? "active" : ""} onClick={() => { setAuthMode("login"); setAuthError(""); setAuthPasswordConfirm(""); }} type="button">Đăng nhập</button>
                  <button className={authMode === "register" ? "active" : ""} onClick={() => { setAuthMode("register"); setAuthError(""); setAuthPasswordConfirm(""); }} type="button">Tạo tài khoản</button>
                </div>
                <form className="auth-form" onSubmit={submitAuth} noValidate>
                  <label htmlFor="auth-username">Tên tài khoản</label>
                  <input id="auth-username" value={authUsername} onChange={(event) => editAuthField("username", event.target.value)} aria-invalid={Boolean(authFieldErrors.username)} aria-describedby={authFieldErrors.username ? "auth-form-error" : undefined} autoComplete="username" minLength={3} maxLength={24} pattern="[A-Za-z0-9_]{3,24}" placeholder="Nhập tên tài khoản" required />
                  <label htmlFor="auth-password">Mật khẩu</label>
                  <input id="auth-password" type="password" value={authPassword} onChange={(event) => editAuthField("password", event.target.value)} aria-invalid={Boolean(authFieldErrors.password)} aria-describedby={authFieldErrors.password ? "auth-form-error" : undefined} autoComplete={authMode === "register" ? "new-password" : "current-password"} minLength={authMode === "register" ? 8 : undefined} placeholder="Nhập mật khẩu" required />
                  {authMode === "register" && (
                    <>
                      <label htmlFor="auth-password-confirm">Nhập lại mật khẩu</label>
                      <input
                        id="auth-password-confirm"
                        type="password"
                        value={authPasswordConfirm}
                        onChange={(event) => editAuthField("confirm", event.target.value)}
                        aria-invalid={Boolean(authFieldErrors.confirm)}
                        aria-describedby={authFieldErrors.confirm ? "auth-form-error" : undefined}
                        autoComplete="new-password"
                        minLength={8}
                        placeholder="Nhập lại mật khẩu"
                        required
                      />
                    </>
                  )}
                  {authError && <p id="auth-form-error" className="auth-error" role="alert">{authError}</p>}
                  <button className="button primary full" type="submit" disabled={authBusy || isOnline}>{authBusy ? "Đang xử lý…" : authMode === "login" ? "Đăng nhập" : "Tạo tài khoản"}</button>
                  {isOnline && <small>Rời phòng hiện tại để đổi tài khoản.</small>}
                </form>
              </>
            ))}
            {dialog === "rename" && (
              <form onSubmit={(event) => {
                event.preventDefault();
                const trimmed = renameInput.trim();
                if (!trimmed) return;
                if (!account) {
                  notify("Bạn cần đăng nhập để đổi tên hiển thị.");
                  setDialog("auth");
                  return;
                }
                send({ type: "rename", name: trimmed });
                setName(trimmed);
                try { localStorage.setItem("caro-name", trimmed); } catch {}
                notify("Đã đổi tên thành công: " + trimmed);
                setDialog(null);
              }}>
                <p className="modal-description">Tên mới sẽ hiển thị cho các kỳ thủ khác và trên bảng xếp hạng.</p>
                <div style={{ margin: "16px 0" }}>
                  <input
                    type="text"
                    className="name-input"
                    style={{
                      width: "100%",
                      boxSizing: "border-box",
                      minHeight: 46,
                      padding: "10px 14px",
                      border: "2px solid #0a84ff",
                      borderRadius: 12,
                      background: "#ffffff",
                      color: "#0f172a",
                      fontSize: "1.05rem",
                      fontWeight: 600,
                      outline: "none",
                    }}
                    placeholder="Nhập tên hiển thị mới"
                    maxLength={24}
                    value={renameInput}
                    onChange={(event) => setRenameInput(event.target.value)}
                    autoFocus
                  />
                </div>
                <div className="modal-actions" style={{ display: "flex", gap: 12 }}>
                  <button type="button" className="button secondary" style={{ flex: 1 }} onClick={() => setDialog(null)}>Hủy</button>
                  <button type="submit" className="button primary" style={{ flex: 1 }}>Lưu tên</button>
                </div>
              </form>
            )}
            {dialog === "onlinePlayers" && (
              <OnlinePanel
                users={onlineUsers}
                myUserId={userId}
                isOnline={isOnline}
                matching={matching}
                onInvite={(targetId, targetName) => {
                  if (!account) {
                    requestLogin("Đăng nhập để gửi lời mời thách đấu.");
                    return;
                  }
                  if (send({ type: "invite", targetUserId: targetId, name })) {
                    notify("Đã gửi lời mời thách đấu tới " + targetName + "!");
                  }
                }}
              />
            )}
            {dialog === "rooms" && (
              <>
                <p className="modal-description">
                  {account
                    ? "Chọn phòng để tham gia hoặc theo dõi trực tiếp."
                    : "Danh sách phòng đang hoạt động. Bạn có thể theo dõi; cần đăng nhập để tham gia."}
                </p>
                {rooms.length ? (
                  <div className="room-list">
                    {rooms.map((item) => {
                      const isPrivateRoom = item.isPrivate !== false;
                      return (
                        <div className="room-row" key={item.id}>
                          <span className="room-avatar">
                            {item.host.charAt(0).toUpperCase()}
                          </span>
                          <div>
                            <strong>Phòng của {item.host}</strong>
                            <small>
                              {isPrivateRoom ? "Riêng tư" : `Công khai · #${item.id}`} · {item.status === "waiting" ? "Đang chờ" : "Đang đấu"} · {item.count}/2 người chơi · {item.spectators || 0} đang xem
                            </small>
                          </div>
                          <div className="room-row-actions">
                            {item.status === "waiting" && !isPrivateRoom && (
                              <button className="button primary" disabled={isOnline || matching || connection !== "online"} onClick={() => enterRoom(item.id)}>Tham gia</button>
                            )}
                            <button className="button secondary" disabled={isOnline || matching || connection !== "online"} onClick={() => { if (send({ type: "spectate", roomId: item.id })) roomEntryPending.current = true; }}><Icon name="eye" size={16} /> Xem</button>
                          </div>
                        </div>
                      );
                    })}
                  </div>
                ) : (
                  <div className="modal-empty">
                    <Icon name="rooms" size={36} />
                    <h3>Chưa có phòng đang hoạt động.</h3>
                    <p>Hãy tạo phòng mới để bạn bè cùng tham gia!</p>
                  </div>
                )}
                <button
                  className="button primary full"
                  disabled={isOnline || matching || connection !== "online"}
                  onClick={() => enterRoom()}
                >
                  <Icon name="plus" size={18} />
                  Tạo phòng của bạn
                </button>
              </>
            )}
            {dialog === "history" && (
              !account ? (
                <div className="modal-empty history-login-empty">
                  <Icon name="history" size={36} />
                  <h3>Lịch sử đang trống.</h3>
                  <p>Đăng nhập để lưu lại và xem lịch sử các ván đấu của bạn.</p>
                  <button
                    className="button primary"
                    onClick={() => {
                      setAuthMode("login");
                      setAuthError("");
                      setDialog("auth");
                    }}
                  >
                    <Icon name="user" size={17} /> Đăng nhập
                  </button>
                </div>
              ) : (
              <>
                {serverHistory.length || localOnlyHistory.length ? (
                  <div className="history-list">
                    {serverHistory.map((match) => {
                      const opponent = match.players.find((p) => p.id !== profileId);
                      const result = !match.winner ? "Hòa" : match.winner === profileId ? "Thắng" : "Thua";
                      return <div className="history-row" key={match.id}>
                        <span className={`result-badge ${result === "Thắng" ? "win" : result === "Thua" ? "loss" : ""}`}>{result}</span>
                        <div><strong>vs. {opponent?.name || "Đối thủ"}</strong><small>{serverMatchMode(match)} · {match.moves.length} nước đi</small></div>
                        <time>{new Date(match.at).toLocaleString("vi-VN", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" })}</time>
                        <button className="button secondary" onClick={() => openReplay(match)}>Xem lại</button>
                      </div>;
                    })}
                    {localOnlyHistory.map((item) => (
                      <div className="history-row" key={item.id}>
                        <span
                          className={`result-badge ${item.result === "Thắng" ? "win" : item.result === "Thua" ? "loss" : ""}`}
                        >
                          {item.result}
                        </span>
                        <div>
                          <strong>vs. {item.opponent}</strong>
                          <small>
                            {item.mode} · {item.moves} nước đi
                          </small>
                        </div>
                        <time>
                          {new Date(item.at).toLocaleString("vi-VN", {
                            day: "2-digit",
                            month: "2-digit",
                            hour: "2-digit",
                            minute: "2-digit",
                          })}
                        </time>
                        {item.sequence && <button className="button secondary" onClick={() => openReplay({ id: item.id, players: item.players || [{ name: "Bạn" }, { name: "Caro Bot" }], moves: item.sequence!, reason: null })}>Xem lại</button>}
                      </div>
                    ))}
                  </div>
                ) : (
                  <div className="modal-empty">
                    <Icon name="history" size={36} />
                    <h3>Câu chuyện của bạn bắt đầu từ đây.</h3>
                    <p>Hoàn thành một ván cờ để lưu dấu hành trình.</p>
                  </div>
                )}
              </>
              )
            )}
            {dialog === "leaderboard" && (
              <>
                <p className="modal-description" style={{ fontSize: 13, lineHeight: 1.5, marginBottom: 14 }}>
                  Xếp hạng theo 4 tiêu chí: <strong>1. Tổng điểm (Thắng: 1đ, Hòa: 0.5đ, Thua: 0đ)</strong> ↓ · <strong>2. TB điểm đối thủ</strong> ↓ · <strong>3. TB nước đi thắng</strong> ↑ · <strong>4. TB nước đi thua</strong> ↓.
                </p>
                {leaderboard.length ? (
                  <div style={{ overflowX: "auto", maxHeight: 440, borderRadius: 12, border: "1px solid #e2e8f0" }}>
                    <table style={{ width: "100%", borderCollapse: "collapse", fontSize: 13, textAlign: "left" }}>
                      <thead>
                        <tr style={{ background: "#f8fafc", borderBottom: "1.5px solid #e2e8f0", color: "#475569", position: "sticky", top: 0, zIndex: 2 }}>
                          <th style={{ padding: "10px 12px", width: 50, textAlign: "center", fontWeight: 700 }}>#</th>
                          <th style={{ padding: "10px 12px", fontWeight: 700 }}>Kỳ thủ</th>
                          <th style={{ padding: "10px 12px", textAlign: "center", fontWeight: 700 }}>Tổng điểm</th>
                          <th style={{ padding: "10px 12px", textAlign: "center", fontWeight: 700 }}>Thành tích (T-H-B)</th>
                          <th style={{ padding: "10px 12px", textAlign: "center", fontWeight: 700 }}>TB điểm ĐT</th>
                          <th style={{ padding: "10px 12px", textAlign: "center", fontWeight: 700 }}>TB nước thắng</th>
                          <th style={{ padding: "10px 12px", textAlign: "center", fontWeight: 700 }}>TB nước thua</th>
                        </tr>
                      </thead>
                      <tbody>
                        {leaderboard.map((sc, index) => {
                          const isMe = sc.id === profileId;
                          const totalScore = typeof sc.score === "number" ? sc.score : (sc.wins * 1.0 + sc.draws * 0.5);
                          const losses = sc.losses ?? (sc.played - sc.wins - sc.draws);
                          const rankColor = index === 0 ? "#eab308" : index === 1 ? "#94a3b8" : index === 2 ? "#b45309" : "#64748b";

                          return (
                            <tr
                              key={sc.id}
                              style={{
                                borderBottom: "1px solid #f1f5f9",
                                background: isMe ? "#f0fdf4" : index % 2 === 1 ? "#fafbfd" : "#ffffff",
                                height: 42,
                                transition: "background 0.15s ease",
                              }}
                            >
                              <td style={{ padding: "8px 12px", textAlign: "center", fontWeight: 700, color: rankColor }}>
                                {String(index + 1).padStart(2, "0")}
                              </td>
                              <td style={{ padding: "8px 12px" }}>
                                <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                                  <strong style={{ color: "#1e293b", fontSize: 13.5 }}>{sc.name}</strong>
                                  {isMe && (
                                    <span style={{ fontSize: 10, background: "#dcfce7", color: "#15803d", padding: "1px 6px", borderRadius: 10, fontWeight: 700 }}>
                                      BẠN
                                    </span>
                                  )}
                                </div>
                              </td>
                              <td style={{ padding: "8px 12px", textAlign: "center" }}>
                                <span style={{ background: "#dbeafe", color: "#1d4ed8", padding: "2px 8px", borderRadius: 12, fontWeight: 700, fontSize: 12.5 }}>
                                  {Number(totalScore).toFixed(1)} đ
                                </span>
                              </td>
                              <td style={{ padding: "8px 12px", textAlign: "center", fontSize: 12 }}>
                                <span style={{ color: "#16a34a", fontWeight: 600 }}>{sc.wins}T</span> ·{" "}
                                <span style={{ color: "#d97706", fontWeight: 600 }}>{sc.draws}H</span> ·{" "}
                                <span style={{ color: "#dc2626", fontWeight: 600 }}>{losses}B</span>{" "}
                                <span style={{ color: "#94a3b8" }}>({sc.played})</span>
                              </td>
                              <td style={{ padding: "8px 12px", textAlign: "center", fontWeight: 600, color: "#334155" }}>
                                {Number(sc.avgOpponentScore ?? 0).toFixed(1)} đ
                              </td>
                              <td style={{ padding: "8px 12px", textAlign: "center", color: "#475569" }}>
                                {sc.avgWinMoves ? Number(sc.avgWinMoves).toFixed(1) : "—"}
                              </td>
                              <td style={{ padding: "8px 12px", textAlign: "center", color: "#475569" }}>
                                {sc.avgLossMoves ? Number(sc.avgLossMoves).toFixed(1) : "—"}
                              </td>
                            </tr>
                          );
                        })}
                      </tbody>
                    </table>
                  </div>
                ) : (
                  <div className="modal-empty">
                    <Icon name="trophy" size={36} />
                    <h3>Chưa có kết quả online.</h3>
                    <p>Hoàn thành một trận online để xuất hiện trên bảng xếp hạng.</p>
                  </div>
                )}
              </>
            )}
            {dialog === "replay" && replaySource && <ReplayPanel replay={replaySource} boardSize={boardSize} />}
            {dialog === "rules" && (
              <>
                <p className="modal-description">
                  Hai người, hai ký hiệu, một mục tiêu: nối 5 quân liên tiếp.
                </p>
                <ol className="rules-list">
                  <li>
                    <strong>X đi trước, O đi sau.</strong>
                    <p>
                      Luân phiên đặt một quân vào ô trống trên bàn cờ {boardSize} × {boardSize}.
                    </p>
                  </li>
                  <li>
                    <strong>Nối 5 quân để chiến thắng.</strong>
                    <p>
                      Theo hàng ngang, dọc hoặc chéo. Bản demo tính thắng khi có
                      từ 5 quân liên tiếp, kể cả bị chặn hai đầu.
                    </p>
                  </li>
                  <li>
                    <strong>Mỗi người có 5 phút, mỗi lượt 30 giây.</strong>
                    <p>
                      Mỗi người chơi có tổng cộng 5 phút cho cả ván và tối đa 30 giây cho mỗi lượt.
                      Hết giờ hoặc đầu hàng sẽ thua ván. Mất kết nối được tạm
                      dừng tối đa 30 giây để kết nối lại.
                    </p>
                  </li>
                  <li>
                    <strong>Chơi theo cách của bạn.</strong>
                    <p>
                      Đấu với máy để luyện tập và đi lại. Tạo phòng rồi mở link
                      mời ở trình duyệt khác hoặc tab độc lập để đấu online. Hai
                      người đồng ý để chơi lại và đổi bên.
                    </p>
                  </li>
                </ol>
                <button
                  className="button primary full"
                  onClick={() => setDialog(null)}
                >
                  Mình sẵn sàng rồi
                  <Icon name="arrow" size={18} />
                </button>
              </>
            )}
            {(dialog === "resign" || dialog === "leave" || dialog === "practice") && (
              <>
                <p className="modal-description">
                  {dialog === "practice"
                    ? "Rời ván online đang chơi sẽ tính là thua. Sau đó bạn sẽ bắt đầu một ván mới với Caro Bot."
                    : dialog === "resign"
                    ? "Đầu hàng sẽ tính là thua ván này. Bạn có thể bắt đầu một ván mới sau đó."
                    : room.status === "playing" && !isSpectator
                      ? "Rời phòng trong lúc chơi sẽ tính là thua. Đối thủ vẫn có thể xem kết quả ván đấu."
                      : "Bạn sẽ quay về bàn cờ luyện tập với máy."}
                </p>
                <div className="confirm-actions">
                  <button
                    className="button secondary"
                    onClick={() => setDialog(null)}
                  >
                    Ở lại chơi
                  </button>
                  <button
                    className="button danger"
                    onClick={() => {
                      if (dialog === "practice") { startPractice(); return; }
                      if (dialog === "leave") send({ type: "leave" });
                      else send({ type: "resign" });
                      setDialog(null);
                    }}
                  >
                    {dialog === "practice" ? "Chuyển sang đấu với máy" : dialog === "leave" ? "Rời phòng" : "Đầu hàng"}
                  </button>
                </div>
              </>
            )}
          </section>
        </div>
      )}
    </div>
  );
}
