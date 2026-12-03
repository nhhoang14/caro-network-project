import type {
  LobbyRoom,
  OnlineUser,
  Room,
  Score,
  ServerMatch,
} from "./game";

export type ConnectionStatus =
  | "connecting"
  | "online"
  | "offline"
  | "replaced";

export type ClientCommand =
  | { type: "practice"; name?: string }
  | { type: "create"; name: string; roomId?: string; isPrivate?: boolean }
  | { type: "join"; name: string; roomId: string }
  | { type: "roomVisibility"; isPrivate: boolean }
  | { type: "match"; name: string }
  | { type: "cancelMatch" }
  | { type: "spectate"; roomId: string }
  | { type: "move"; index: number }
  | { type: "undo" }
  | { type: "chat"; text: string }
  | { type: "rename"; name: string }
  | { type: "invite"; targetUserId: string; name?: string }
  | { type: "inviteResponse"; invitationId: string; accept: boolean }
  | { type: "drawOffer" }
  | { type: "drawResponse"; accept: boolean }
  | { type: "resign" | "rematch" | "rematchDecline" | "leave" | "stats" };

export type Invitation = {
  id: string;
  fromId: string;
  fromName: string;
  expiresAt: number;
};

export type ServerEvent =
  | {
      type: "welcome";
      id: string;
      name?: string;
      token: string;
      profileId?: string;
      profileToken?: string;
      boardSize?: number;
      serverTime: number;
    }
  | {
      type: "lobby";
      rooms: LobbyRoom[];
      online: number;
      matching?: number;
      users?: OnlineUser[];
    }
  | { type: "room"; room: Room }
  | { type: "left" }
  | { type: "matchmaking"; waiting: boolean }
  | { type: "stats"; history?: ServerMatch[]; leaderboard?: Score[] }
  | { type: "renamed"; name: string }
  | {
      type: "invitation";
      id: string;
      fromId: string;
      fromName: string;
      expiresAt: number;
    }
  | { type: "drawOfferReceived"; fromName: string }
  | { type: "notice"; message: string }
  | { type: "error"; message: string };
