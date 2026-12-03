import type { HistoryItem, ServerMatch } from "../types";

export function localHistoryWithoutServerDuplicates(
  local: HistoryItem[],
  server: ServerMatch[],
): HistoryItem[] {
  return local.filter((item) => item.mode !== "Online" && !server.some((match) =>
    item.roundId === match.id || item.id === match.id || item.id.startsWith(`${match.id}-`),
  ));
}

export function serverMatchMode(match: ServerMatch): string {
  return match.players.some((player) => player.bot || player.id === "bot")
    ? "Đấu với máy"
    : "Online";
}
