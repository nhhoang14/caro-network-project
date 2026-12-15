export type Account = {
  id: string;
  username: string;
  name: string;
  profileId: string;
};

export type Dialog =
  | "auth"
  | "history"
  | "leaderboard"
  | "replay"
  | "rules"
  | "resign"
  | "leave"
  | "practice"
  | "onlinePlayers"
  | "rename"
  | null;
