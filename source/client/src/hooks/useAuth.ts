import { useEffect, useMemo, useState } from "react";
import { authenticate, endSession, getCurrentAccount } from "../services/authApi";
import type { Account } from "../types";
import type { CaroSocket } from "./useCaroSocket";

export function useAuth(socket: CaroSocket) {
  const [current, setCurrent] = useState<Account | null>(null);
  const [accountChecked, setAccountChecked] = useState(false);
  const { playerName, userId, resetServerData, reconnect } = socket;

  useEffect(() => {
    let active = true;
    getCurrentAccount()
      .then((account) => {
        if (active) setCurrent(account);
      })
      .catch(() => {
        if (active) setCurrent(null);
      })
      .finally(() => {
        if (active) setAccountChecked(true);
      });
    return () => {
      active = false;
    };
  }, []);

  // Use the server-confirmed name, including renames from another client.
  const account = useMemo(
    () =>
      current && current.id === userId && playerName && playerName !== current.name
        ? { ...current, name: playerName }
        : current,
    [current, userId, playerName],
  );

  async function login(mode: "login" | "register", username: string, password: string) {
    setCurrent(await authenticate(mode, username, password));
    resetServerData();
    reconnect();
  }

  async function logout() {
    if (socket.onlineRoom) socket.send({ type: "leave" });
    await endSession();
    setCurrent(null);
    resetServerData(true);
    reconnect();
  }

  return { account, accountChecked, login, logout };
}
