import { useCallback, useEffect, useRef, useState } from "react";
import type {
  ClientCommand,
  ConnectionStatus,
  Invitation,
  LobbyRoom,
  OnlineUser,
  Room,
  Score,
  ServerEvent,
  ServerMatch,
} from "../types";

export function useCaroSocket(onError: (message: string) => void) {
  const [onlineRoom, setOnlineRoom] = useState<Room | null>(null);
  const [userId, setUserId] = useState("");
  const [connection, setConnection] = useState<ConnectionStatus>("connecting");
  const [rooms, setRooms] = useState<LobbyRoom[]>([]);
  const [onlineUsers, setOnlineUsers] = useState<OnlineUser[]>([]);
  const [onlineCount, setOnlineCount] = useState(0);
  const [matchingCount, setMatchingCount] = useState(0);
  const [matching, setMatching] = useState(false);
  const [serverHistory, setServerHistory] = useState<ServerMatch[]>([]);
  const [leaderboard, setLeaderboard] = useState<Score[]>([]);
  const [profileId, setProfileId] = useState("");
  const [boardSize, setBoardSize] = useState(15);
  const [clockOffset, setClockOffset] = useState(0);
  const [invitation, setInvitation] = useState<Invitation | null>(null);
  const [drawOfferFrom, setDrawOfferFrom] = useState<string | null>(null);
  const socket = useRef<WebSocket | null>(null);
  const userIdRef = useRef("");
  const errorHandler = useRef(onError);

  useEffect(() => {
    errorHandler.current = onError;
  }, [onError]);

  const send = useCallback((command: ClientCommand) => {
    if (socket.current?.readyState !== WebSocket.OPEN) {
      errorHandler.current("Đang mất kết nối tới server. Vui lòng thử lại sau ít giây.");
      return false;
    }
    socket.current.send(JSON.stringify(command));
    return true;
  }, []);

  const reconnect = useCallback(() => socket.current?.close(), []);

  const resetServerData = useCallback((clearProfile = false) => {
    setServerHistory([]);
    setLeaderboard([]);
    if (clearProfile) {
      setProfileId("");
      setOnlineRoom(null);
      setMatching(false);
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
      const ws = new WebSocket(
        `${location.protocol === "https:" ? "wss" : "ws"}://${location.host}/ws`,
      );
      socket.current = ws;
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
          userIdRef.current = data.id;
          setUserId(data.id);
          setProfileId(data.profileId || "");
          if (typeof data.boardSize === "number" && data.boardSize > 0) {
            setBoardSize(data.boardSize);
          }
          setConnection("online");
          setClockOffset(data.serverTime - Date.now());
          setOnlineRoom(null);
        } else if (data.type === "lobby") {
          setRooms(data.rooms);
          setOnlineCount(data.online);
          setMatchingCount(data.matching || 0);
          if (data.users) setOnlineUsers(data.users);
        } else if (data.type === "room") {
          if (typeof data.room.serverTime === "number") {
            setClockOffset(data.room.serverTime - Date.now());
          }
          setOnlineRoom(data.room);
          const offererId = data.room.drawOfferedBy;
          if (offererId && offererId !== userIdRef.current) {
            const offerer = data.room.players.find((player) => player.id === offererId);
            setDrawOfferFrom(offerer?.name || "Đối thủ");
          } else {
            setDrawOfferFrom(null);
          }
        } else if (data.type === "left") {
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
          errorHandler.current(data.message);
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
  };
}
