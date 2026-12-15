const materialSymbols: Record<string, string> = {
  grid: "grid_view",
  rooms: "meeting_room",
  history: "history",
  book: "menu_book",
  arrow: "arrow_forward",
  chevron: "chevron_right",
  plus: "add",
  copy: "content_copy",
  send: "send",
  chat: "chat_bubble",
  undo: "undo",
  flag: "flag",
  clock: "schedule",
  volume: "volume_up",
  mute: "volume_off",
  close: "close",
  bolt: "bolt",
  shield: "verified_user",
  trophy: "emoji_events",
  link: "link",
  exit: "logout",
  bot: "smart_toy",
  eye: "visibility",
  shuffle: "shuffle",
  users: "groups",
  handshake: "handshake",
  edit: "edit",
  first: "first_page",
  prev: "chevron_left",
  play: "play_arrow",
  pause: "pause",
  next: "chevron_right",
  last: "last_page",
};

export function Icon({ name, size = 20 }: { name: string; size?: number }) {
  return (
    <span
      className="material-symbols-outlined"
      style={{ fontSize: size }}
      aria-hidden="true"
    >
      {materialSymbols[name] || materialSymbols.grid}
    </span>
  );
}

export function Mark({ symbol, small = false }: { symbol: "X" | "O"; small?: boolean }) {
  return <span aria-hidden="true" className={`mark mark-${symbol.toLowerCase()} ${small ? "small" : ""}`} />;
}
