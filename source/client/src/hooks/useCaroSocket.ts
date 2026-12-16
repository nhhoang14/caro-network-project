import { useCallback, useEffect, useRef, useState } from "react";
import { reuseBoard } from "../lib/board";
import type {
  ClientCommand,
  ConnectionStatus,
  Invitation,
  OnlineUser,
  Room,
  Score,
  ServerEvent,
  ServerMatch,
} from "../types";

export function useCaroSocket(notify: (message: string) => void) {
  const [onlineRoom, setOnlineRoom] = useState<Room | null>(null);
  const [userId, setUserId] = useState("");
  const [connection, setConnection] = useState<ConnectionStatus>("connecting");
  const [onlineUsers, setOnlineUsers] = useState<OnlineUser[]>([]);
  const [onlineCount, setOnlineCount] = useState(0);
  const [matchingCount, setMatchingCount] = useState(0);
  const [matching, setMatching] = useState(false);
  const [serverHistory, setServerHistory] = useState<ServerMatch[]>([]);
  const [leaderboard, setLeaderboard] = useState<Score[]>([]);
  const [playerName, setPlayerName] = useState("");
  const [profileId, setProfileId] = useState("");
  const [boardSize, setBoardSize] = useState(15);
  const [clockOffset, setClockOffset] = useState(0);
  const [invitation, setInvitation] = useState<Invitation | null>(null);
  const [drawOfferFrom, setDrawOfferFrom] = useState<string | null>(null);
  const socket = useRef<WebSocket | null>(null);
  const notifyRef = useRef(notify);

  useEffect(() => {
    notifyRef.current = notify;
  }, [notify]);

  const send = useCallback((command: ClientCommand) => {
    if (socket.current?.readyState !== WebSocket.OPEN) {
      notifyRef.current("Đang mất kết nối tới server. Vui lòng thử lại sau ít giây.");
      return false;
    }
    socket.current.send(JSON.stringify(command));
    return true;
  }, []);

  const reconnect = useCallback(() => {
    setConnection("connecting");
    socket.current?.close();
  }, []);

  const resetServerData = useCallback((clearProfile = false) => {
    setInvitation(null);
    setDrawOfferFrom(null);
    setMatching(false);
    setOnlineRoom(null);
    setPlayerName("");
    setServerHistory([]);
    setLeaderboard([]);
    if (clearProfile) {
      setProfileId("");

      try {
        sessionStorage.removeItem("caro-session");
        sessionStorage.removeItem("caro-profile");
      } catch {
        // Storage can be unavailable in hardened browsers.
      }
    }
  }, []);

  useEffect(() => {
    let disposed = false;
    let retry: ReturnType<typeof setTimeout>;

    function connect() {
      if (disposed) return;
      setConnection("connecting");
      const ws = new WebSocket(`${location.protocol === "https:" ? "wss" : "ws"}://${location.host}/ws`);
      socket.current = ws;
      let connectedId = "";
      let welcomed = false;
      let currentRound: string | undefined;
      let leftRound: string | undefined;
      ws.onopen = () => {
        let token = null;
        let profileToken = null;
        try {
          token = sessionStorage.getItem("caro-session");
          profileToken = sessionStorage.getItem("caro-profile");
        } catch {
          // Storage can be unavailable in hardened browsers.
        }
        ws.send(JSON.stringify({ type: "hello", token, profileToken }));
      };
      ws.onmessage = (event) => {
        if (disposed) return;
        const data = JSON.parse(event.data) as ServerEvent;
        if (data.type === "welcome") {
          try {
            sessionStorage.setItem("caro-session", data.token);
            if (data.profileToken) sessionStorage.setItem("caro-profile", data.profileToken);
          } catch {
            // Storage can be unavailable in hardened browsers.
          }
          connectedId = data.id;
          setUserId(data.id);
          setProfileId(data.profileId || "");
          if (typeof data.boardSize === "number" && data.boardSize > 0) {
            setBoardSize(data.boardSize);
          }
          setPlayerName(data.name ?? "");
          setInvitation(null);
          welcomed = true;
          setClockOffset(data.serverTime - Date.now());
          setOnlineRoom(null);
          setDrawOfferFrom(null);
        } else if (data.type === "lobby") {
          // Server sends welcome, any restored room, then lobby, in that order.
          if (welcomed) {
            setConnection("online");
            welcomed = false;
          }
          setOnlineCount(data.online);
          setMatchingCount(data.matching || 0);
          if (data.users) setOnlineUsers(data.users);
        } else if (data.type === "room") {
          // A forfeit can deliver the final snapshot of the round we just left.
          if (leftRound && data.room.round === leftRound) return;
          currentRound = data.room.round;
          setMatching(false);
          if (typeof data.room.serverTime === "number") {
            setClockOffset(data.room.serverTime - Date.now());
          }
          setOnlineRoom((previous) => reuseBoard(previous, data.room));
          const offererId = data.room.drawOfferedBy;
          if (offererId && offererId !== connectedId) {
            const offerer = data.room.players.find((player) => player.id === offererId);
            setDrawOfferFrom(offerer?.name || "Đối thủ");
          } else {
            setDrawOfferFrom(null);
          }
        } else if (data.type === "renamed") {
          setPlayerName(data.name);
          notifyRef.current("Đã đổi tên thành công: " + data.name);
        } else if (data.type === "left") {
          leftRound = currentRound;
          currentRound = undefined;
          setOnlineRoom(null);
          setDrawOfferFrom(null);
        } else if (data.type === "matchmaking") {
          setMatching(Boolean(data.waiting));
        } else if (data.type === "stats") {
          setServerHistory(data.history || []);
          setLeaderboard(data.leaderboard || []);
        } else if (data.type === "invitation") {
          setInvitation({
            id: data.id,
            fromId: data.fromId,
            fromName: data.fromName,
            expiresAt: data.expiresAt,
          });
        } else if (data.type === "drawOfferReceived") {
          setDrawOfferFrom(data.fromName);
        } else if (data.type === "notice" || data.type === "error") {
          notifyRef.current(data.message);
        }
      };
      ws.onclose = (event) => {
        if (disposed) return;
        if (event.code === 4001) {
          setConnection("replaced");
          return;
        }
        setConnection("offline");
        setMatching(false);
        retry = setTimeout(connect, 1800);
      };
      ws.onerror = () => ws.close();
    }

    connect();
    return () => {
      disposed = true;
      clearTimeout(retry);
      socket.current?.close();
    };
  }, []);

  return {
    playerName,
    onlineRoom,
    userId,
    connection,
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
  };
}

export type CaroSocket = ReturnType<typeof useCaroSocket>;
