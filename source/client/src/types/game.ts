export type Stone = "X" | "O" | null;

export type Player = { id: string; name: string; online: boolean };
export type Move = { step: number; index: number };
export type Message = {
  id: string;
  userId: string;
  name: string;
  text: string;
  at: number;
};

export type Room = {
  id: string;
  round: string;
  size?: number;
  bot?: boolean;
  isPrivate?: boolean;
  board: Stone[];
  status: "waiting" | "playing" | "finished";
  turn: "X" | "O";
  players: Player[];
  moves: Move[];
  winner: string | null;
  line: number[];
  reason: string | null;
  deadline: number | null;
  remaining: number | null;
  turnStartedAt?: number | null;
  totalRemainingX?: number;
  totalRemainingO?: number;
  messages: Message[];
  rematch: string[];
  drawOfferedBy?: string | null;
  spectators?: number;
  serverTime?: number;
};

export type LobbyRoom = {
  id: string;
  host: string;
  count: number;
  status: "waiting" | "playing";
  isPrivate?: boolean;
  spectators: number;
};

export type OnlineUser = {
  id: string;
  name: string;
  status: "idle" | "matching" | "playing" | "waiting";
  profileId?: string;
  score?: number;
};

export type HistoryItem = {
  id: string;
  roundId?: string;
  opponent: string;
  result: string;
  moves: number;
  at: number;
  mode: string;
  sequence?: Move[];
  players?: { name: string }[];
};

export type ServerMatch = {
  id: string;
  players: { id: string | null; name: string; bot?: boolean }[];
  winner: string | null;
  moves: Move[];
  at: number;
  reason: string;
};

export type Score = {
  id: string;
  name: string;
  score: number;
  wins: number;
  draws: number;
  losses: number;
  played: number;
  avgOpponentScore: number;
  avgWinMoves: number;
  avgLossMoves: number;
};
