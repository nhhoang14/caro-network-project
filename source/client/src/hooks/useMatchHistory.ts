import { useEffect, useRef, useState } from "react";
import { loadStored, saveStored } from "../lib/storage";
import type { HistoryItem, Room } from "../types";

export function useMatchHistory(accountId: string | undefined, room: Room, me: string) {
  const [history, setHistory] = useState<HistoryItem[]>([]);
  const stored = useRef<HistoryItem[]>([]);
  useEffect(() => {
    const saved = accountId ? loadStored<HistoryItem[]>("caro-history-" + accountId, []) : [];
    stored.current = Array.isArray(saved) ? saved : [];
    setHistory(stored.current);
  }, [accountId]);

  useEffect(() => {
    if (!accountId || accountId !== me || room.status !== "finished") return;
    const key = "caro-history-" + accountId;
    const id = `${room.round}-${me}`;
    const current = stored.current;
    if (current.some((match) => match.id === id)) return;
    const opponent = room.players.find((player) => player.id !== me);
    const isOnline = !room.bot;
    const isZeroMoveTimeout = room.reason === "timeout" && !room.moves.length;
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

    const next = [item, ...current].slice(0, 30);
    stored.current = next;
    saveStored(key, next);
    setHistory(next);
  }, [accountId, me, room]);
  return history;
}
