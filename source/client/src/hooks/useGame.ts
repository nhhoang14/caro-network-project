import { useEffect, useMemo, useRef, useState } from "react";
import type { Account, Dialog, PlayMode, Room } from "../types";
import type { CaroSocket } from "./useCaroSocket";

export function useGame(
  socket: CaroSocket,
  account: Account | null,
  accountChecked: boolean,
  setDialog: (dialog: Dialog) => void,
  notify: (message: string) => void,
) {
  const { onlineRoom, userId, boardSize, connection, send } = socket;
  const [invitedRoom] = useState(() => new URLSearchParams(location.search).get("room")?.toUpperCase());
  const [playMode, setPlayMode] = useState<PlayMode>(() =>
    invitedRoom === undefined ? "practice" : "online",
  );
  const practiceRequested = useRef(false);
  const name = account?.name || "Khách";
  const isOnline = Boolean(onlineRoom && !onlineRoom.bot);
  const me = userId || "you";
  const room = useMemo<Room>(
    () =>
      onlineRoom ?? {
        id: "practice",
        round: "pending",
        size: boardSize,
        bot: true,
        board: Array(boardSize * boardSize).fill(null),
        status: "playing",
        turn: "X",
        players: [
          { id: me, name, online: connection === "online" },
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
      },
    [onlineRoom, boardSize, me, name, connection],
  );

  useEffect(() => {
    if (onlineRoom) setPlayMode(onlineRoom.bot ? "practice" : "online");
  }, [onlineRoom]);

  useEffect(() => {
    if (isOnline) setDialog(null);
  }, [isOnline, setDialog]);

  // Wait for the restored room and account before starting a new practice round.
  useEffect(() => {
    if (!accountChecked || connection !== "online" || playMode !== "practice" || onlineRoom) {
      practiceRequested.current = false;
    } else if (!practiceRequested.current) {
      practiceRequested.current = send({ type: "practice" });
    }
  }, [accountChecked, connection, playMode, onlineRoom, send]);

  function requestLogin(message: string) {
    notify(message);
    setDialog("auth");
  }

  function chooseOnline() {
    if (!account) return requestLogin("Vui lòng đăng nhập tài khoản để tham gia đấu online.");
    if (onlineRoom?.bot && !send({ type: "leave" })) return;
    setPlayMode("online");
    setDialog(null);
  }

  function startPractice() {
    if (isOnline && !send({ type: "leave" })) return;
    setPlayMode("practice");
    setDialog(null);
  }

  function choosePractice() {
    if (isOnline && room.status === "playing") setDialog("practice");
    else startPractice();
  }

  function invite(targetUserId: string) {
    if (!account) return requestLogin("Đăng nhập để gửi lời mời thách đấu.");
    send({ type: "invite", targetUserId });
  }

  return {
    room,
    me,
    isOnline,
    playMode,
    invitedRoom,
    chooseOnline,
    choosePractice,
    startPractice,
    invite,
    resetMode: () => setPlayMode("practice"),
  };
}
