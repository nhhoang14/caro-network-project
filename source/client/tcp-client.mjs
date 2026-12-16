import net from "node:net";
import readline from "node:readline";
import { encodeFrame, FrameDecoder } from "./tcp-framing.mjs";

const TCP_PORT = Number(process.env.TCP_PORT || 3001);
const TCP_HOST = process.env.TCP_HOST || "127.0.0.1";

console.log("=================================================");
console.log("   CARO CLUB — TCP SOCKET CLIENT (PORT " + TCP_PORT + ")");
console.log("   Chương trình Console dòng lệnh học phần Lập trình mạng");
console.log("=================================================");

const socket = net.createConnection({ port: TCP_PORT, host: TCP_HOST }, () => {
  console.log(`[TCP] Đã kết nối thành công tới Server TCP tại ${TCP_HOST}:${TCP_PORT}`);
  const authToken = process.env.CARO_AUTH_TOKEN;
  send({ type: "hello", ...(authToken ? { authToken } : {}) });
});

let currentRoom = null;
let leftRoomId = null;
let onlineUsers = [];
let leaderboardPending = false;
let seenMessages = new Set();
let myUserId = null;
let myName = "Người chơi";
let boardSize = 15;
let helpShown = false;

function send(payload) {
  try { socket.write(encodeFrame(payload)); }
  catch (error) { console.error("[TCP] Không gửi được frame:", error.message); }
}

const decoder = new FrameDecoder((body) => handleMessage(JSON.parse(body.toString("utf8"))));
socket.on("data", (chunk) => {
  try { decoder.push(chunk); }
  catch (error) {
    console.error("[TCP] Lỗi giao thức:", error.message);
    process.exitCode = 1;
    socket.destroy();
  }
});

socket.on("end", () => {
  try { decoder.end(); }
  catch (error) {
    console.error("[TCP] Lỗi giao thức:", error.message);
    process.exitCode = 1;
  }
});

socket.on("close", () => {
  console.log("\n[TCP] Kết nối tới server đã đóng. Nhấn Ctrl+C để thoát.");
  process.exit(process.exitCode || 0);
});

socket.on("error", (err) => {
  console.error(`\n[TCP Error] ${err.message}`);
});

// Heartbeat ping
setInterval(() => {
  if (!socket.destroyed) send({ type: "ping" });
}, 10_000);

function handleMessage(msg) {
  if (msg.type === "pong") return;

  if (msg.type === "welcome") {
    myUserId = msg.id;
    myName = msg.name || "Người chơi";
    if (typeof msg.boardSize === "number" && msg.boardSize > 0) {
      boardSize = msg.boardSize;
    }
    currentRoom = null;
    leftRoomId = null;
    console.log(`[Chào mừng] ID: ${myUserId} | Tên: ${myName} | Bàn cờ: ${boardSize}x${boardSize}`);
    if (!helpShown) printHelp();
    helpShown = true;
  } else if (msg.type === "loggedIn") {
    console.log(`[Tài khoản] Đăng nhập thành công: ${msg.username}`);
  } else if (msg.type === "loggedOut") {
    console.log("[Tài khoản] Đã đăng xuất.");
  } else if (msg.type === "renamed") {
    myName = msg.name;
    console.log(`[Thông báo] Bạn đã đổi tên thành công thành: ${myName}`);
  } else if (msg.type === "notice") {
    console.log(`\n📢 [Thông báo]: ${msg.message}`);
  } else if (msg.type === "error") {
    console.log(`\n❌ [Lỗi]: ${msg.message}`);
  } else if (msg.type === "lobby") {
    onlineUsers = msg.users || [];
    if (!currentRoom) {
      console.log(`[Sảnh chờ] Đang online: ${msg.online} | Đang tìm trận: ${msg.matching || 0}`);
    }
  } else if (msg.type === "stats") {
    if (leaderboardPending) {
      leaderboardPending = false;
      printLeaderboard(msg.leaderboard || []);
    }
  } else if (msg.type === "invitation") {
    console.log(`\n🔔 [LỜI MỜI THÁCH ĐẤU]`);
    console.log(`   Từ người chơi: ${msg.fromName} (ID: ${msg.fromId})`);
    console.log(`   Nhập: accept ${msg.id}  (để đồng ý) hoặc  decline ${msg.id}  (để từ chối)`);
  } else if (msg.type === "drawOfferReceived") {
    console.log(`\n🤝 [CẦU HÒA] Đối thủ ${msg.fromName} đề nghị HÒA ván cờ.`);
    console.log(`   Nhập: draw-yes (đồng ý hòa) hoặc draw-no (từ chối hòa)`);
  } else if (msg.type === "matchmaking") {
    if (msg.waiting) console.log("⏳ Đang tìm đối thủ trong hàng chờ... (gõ 'cancel' để hủy)");
  } else if (msg.type === "left") {
    const forfeited = currentRoom?.status === "playing" && !currentRoom.bot;
    leftRoomId = currentRoom?.id ?? null;
    currentRoom = null;
    console.log("👋 Bạn đã rời khỏi phòng chơi." + (forfeited ? " Ván đang chơi được tính là thua." : ""));
  } else if (msg.type === "room") {
    // Rời giữa ván: server còn gửi kết quả của phòng cũ sau gói "left".
    if (msg.room.id !== leftRoomId) showRoom(msg.room);
  }
}

function showRoom(room) {
  const sameRoom = currentRoom?.id === room.id;
  if (!sameRoom) seenMessages = new Set();
  const newMessages = (room.messages || []).filter((m) => !seenMessages.has(m.id));
  newMessages.forEach((m) => seenMessages.add(m.id));
  currentRoom = room;

  // Chat cũng được gửi bằng gói "room"; khi đó bàn cờ không đổi nên không cần vẽ lại.
  if (!sameRoom || newMessages.length === 0) renderBoard(room);
  for (const m of newMessages) {
    console.log(`💬 ${m.name}${m.userId === myUserId ? " (bạn)" : ""}: ${m.text}`);
  }
}

const USER_STATUS = { idle: "Rảnh", waiting: "Trong phòng", matching: "Đang tìm trận", playing: "Đang chơi" };

function printOnlineUsers() {
  console.log(`\nNGƯỜI CHƠI ONLINE (${onlineUsers.length}):`);
  for (const user of onlineUsers) {
    const me = user.id === myUserId ? " (bạn)" : "";
    console.log(`  ${user.name}${me} | ${USER_STATUS[user.status] || user.status} | ID: ${user.id}`);
  }
  console.log("Mời thi đấu: invite <id_người>");
}

function printLeaderboard(scores) {
  console.log("\nBẢNG XẾP HẠNG:");
  if (!scores.length) {
    console.log("Chưa có dữ liệu xếp hạng.");
    return;
  }
  scores.forEach((score, index) => {
    console.log(
      `${String(index + 1).padStart(2, "0")}. ${score.name} | ${score.score} điểm | ` +
      `${score.wins}T ${score.draws}H ${score.losses}B | ${score.played} trận`,
    );
  });
}

function renderBoard(room) {
  console.log("\n========================================================");
  const mode = room.bot ? "ĐẤU BOT" : "ĐẤU ONLINE";
  console.log(`PHÒNG: ${room.id} | CHẾ ĐỘ: ${mode} | TRẠNG THÁI: ${room.status.toUpperCase()}`);
  
  const p1 = room.players[0] ? `${room.players[0].name} (X)` : "Chờ...";
  const p2 = room.players[1] ? `${room.players[1].name} (O)` : "Chờ...";
  console.log(`Người chơi: [X] ${p1}  vs  [O] ${p2}`);

  if (room.status === "playing") {
    console.log(`👉 LƯỢT ĐÁNH: Quân ${room.turn}`);
  } else if (room.status === "finished") {
    if (room.winner) {
      const winnerName = room.players.find((p) => p.id === room.winner)?.name || "Người chơi";
      console.log(`🏆 KẾT QUẢ: ${winnerName} CHIẾN THẮNG! (Lý do: ${room.reason || "5 quân"})`);
    } else {
      console.log(`🤝 KẾT QUẢ: HÒA VÁN CỜ! (Lý do: ${room.reason || "Thỏa thuận"})`);
    }
  }

  // Draw dynamic board
  const size = room.size || boardSize || 15;
  let header = "    ";
  for (let c = 1; c <= size; c++) header += String(c).padStart(2, "0") + " ";
  console.log(header);

  for (let r = 0; r < size; r++) {
    let rowStr = String(r + 1).padStart(2, "0") + "  ";
    for (let c = 0; c < size; c++) {
      const idx = r * size + c;
      const cell = room.board[idx];
      rowStr += (cell ? " " + cell : " ·") + " ";
    }
    console.log(rowStr);
  }
  console.log("========================================================");

  if (room.status === "finished" && room.rematch?.length) {
    if (room.rematch.includes(myUserId)) console.log("⏳ Đã đề nghị chơi lại, đang chờ đối thủ đồng ý.");
    else console.log("🔁 Đối thủ đề nghị chơi lại. Nhập: rematch (đồng ý) hoặc leave (rời phòng)");
  }
}

function printHelp() {
  console.log(`
DANH SÁCH LỆNH CONSOLE TCP:
  login <tk> <mk>     : Đăng nhập (cần có để đấu online; đăng ký trên trang web)
  logout              : Đăng xuất
  name <tên>          : Đổi tên hiển thị
  practice            : Đấu luyện tập với Caro Bot
  undo                : Đi lại nước cờ (khi đấu với Bot)
  match               : Tìm trận ngẫu nhiên
  cancel              : Hủy tìm trận
  create              : Tạo phòng mới, người chơi khác vào bằng mã phòng
  join <mã_phòng>     : Vào phòng bằng mã 6 ký tự
  <hàng> <cột>        : Đánh nước cờ (ví dụ: 8 8)
  chat <nội dung>     : Gửi tin nhắn chat trong phòng
  draw                : Đề nghị hòa cờ
  draw-yes / draw-no  : Đồng ý hoặc từ chối đề nghị hòa
  resign              : Đầu hàng
  rematch             : Đề nghị chơi lại
  leave               : Rời phòng
  list                : Xem danh sách người chơi online
  leaderboard         : Xem bảng xếp hạng
  invite <id_người>   : Mời người chơi khác thi đấu
  accept <id_lời_mời> : Đồng ý lời mời thách đấu
  decline <id_lời_mời>: Từ chối lời mời thách đấu
  help                : Xem lại danh sách lệnh
`);
}

const rl = readline.createInterface({
  input: process.stdin,
  output: process.stdout,
  prompt: "Caro> ",
});

rl.prompt();

rl.on("line", (line) => {
  const text = line.trim();
  if (!text) {
    rl.prompt();
    return;
  }

  const parts = text.split(/\s+/);
  const cmd = parts[0].toLowerCase();

  if (cmd === "help") {
    printHelp();
  } else if (cmd === "login") {
    // Giữ nguyên khoảng trắng bên trong mật khẩu.
    const match = text.match(/^\S+\s+(\S+)\s+(.+)$/);
    if (match) send({ type: "login", username: match[1], password: match[2] });
    else console.log("Cú pháp: login <tài_khoản> <mật_khẩu>");
  } else if (cmd === "logout") {
    send({ type: "logout" });
  } else if (cmd === "name") {
    const newName = parts.slice(1).join(" ");
    if (newName) send({ type: "rename", name: newName });
    else console.log("Cú pháp: name <tên>");
  } else if (cmd === "practice") {
    send({ type: "practice", name: myName });
  } else if (cmd === "undo") {
    send({ type: "undo" });
  } else if (cmd === "match") {
    send({ type: "match", name: myName });
  } else if (cmd === "cancel") {
    send({ type: "cancelMatch" });
  } else if (cmd === "create") {
    send({ type: "create", name: myName });
  } else if (cmd === "join") {
    if (parts[1]) send({ type: "join", name: myName, roomId: parts[1].toUpperCase() });
    else console.log("Cú pháp: join <mã_phòng>");
  } else if (cmd === "move") {
    handleMoveCommand(parts[1], parts[2]);
  } else if (!isNaN(Number(parts[0])) && !isNaN(Number(parts[1]))) {
    handleMoveCommand(parts[0], parts[1]);
  } else if (cmd === "chat") {
    const chatText = parts.slice(1).join(" ");
    if (chatText) send({ type: "chat", text: chatText });
    else console.log("Cú pháp: chat <nội dung>");
  } else if (cmd === "draw") {
    send({ type: "drawOffer" });
  } else if (cmd === "draw-yes") {
    send({ type: "drawResponse", accept: true });
  } else if (cmd === "draw-no") {
    send({ type: "drawResponse", accept: false });
  } else if (cmd === "resign") {
    send({ type: "resign" });
  } else if (cmd === "rematch") {
    send({ type: "rematch" });
  } else if (cmd === "leave") {
    send({ type: "leave" });
  } else if (cmd === "list") {
    printOnlineUsers();
  } else if (cmd === "leaderboard") {
    leaderboardPending = true;
    send({ type: "stats" });
  } else if (cmd === "invite") {
    if (parts[1]) send({ type: "invite", targetUserId: parts[1], name: myName });
    else console.log("Cú pháp: invite <user_id>");
  } else if (cmd === "accept") {
    if (parts[1]) send({ type: "inviteResponse", invitationId: parts[1], accept: true });
    else console.log("Cú pháp: accept <invitation_id>");
  } else if (cmd === "decline") {
    if (parts[1]) send({ type: "inviteResponse", invitationId: parts[1], accept: false });
    else console.log("Cú pháp: decline <invitation_id>");
  } else {
    console.log(`Lệnh không nhận diện: '${cmd}'. Gõ 'help' để xem các lệnh.`);
  }

  rl.prompt();
});

function handleMoveCommand(rowStr, colStr) {
  const size = currentRoom?.size || boardSize || 15;
  const row = Number(rowStr);
  const col = Number(colStr);
  if (isNaN(row) || isNaN(col) || row < 1 || row > size || col < 1 || col > size) {
    console.log(`Tọa độ không hợp lệ! Hàng và Cột từ 1 đến ${size} (ví dụ: 8 8).`);
    return;
  }
  const index = (row - 1) * size + (col - 1);
  send({ type: "move", index });
}

