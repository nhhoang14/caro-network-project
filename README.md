# Caro Club — Game Caro online

Bản demo bài tập lớn **Lập trình mạng · Nhóm 09**. Chơi Caro 15×15 với máy hoặc đấu hai người qua trình duyệt hoặc console TCP, có tạo phòng, chat, đếm giờ, kết nối lại và ghép trận tự động.

Giao diện responsive lấy cảm hứng từ iOS, có thanh tab ở cạnh dưới trên điện thoại và các hộp thoại dạng bottom sheet.

| Thành viên | MSSV |
| --- | --- |
| Nguyễn Huy Hoàng | B23DCCN336 |
| Lê Doãn Trung | B23DCCN854 |
| Nguyễn Công Quân | B23DCCN678 |

## Chạy nhanh

Cần Node.js 22+, Java 21, Maven 3.9+ và MongoDB. Khởi động MongoDB trước server. Nếu dùng Docker, chạy `docker compose up -d mongo` ở thư mục gốc. Mặc định ứng dụng kết nối `mongodb://localhost:27017/caro_network`.

```sh
cd source
npm install
npm start
```

Mở **http://localhost:8000**. Lệnh `npm start` kiểm tra TypeScript, build React và khởi động Spring Boot. Nhấn `Ctrl+C` để dừng.

| Lệnh trong `source/` | Công dụng |
| --- | --- |
| `npm run dev` | Chạy Spring Boot cổng 8000 và Vite cổng 3000; Vite chuyển tiếp `/ws` và `/api` |
| `npm run dev:server` | Chạy riêng Spring Boot với HTTP, WebSocket và TCP |
| `npm run dev:client` | Chạy riêng Vite để phát triển giao diện |
| `npm run tcp` | Mở console TCP, mặc định kết nối tới `127.0.0.1:3001` |
| `npm test` | Chạy JUnit bằng Maven, gồm test WebSocket và TCP trên các cổng tạm với MongoDB mô phỏng |
| `npm run check` | Kiểm tra TypeScript, build React rồi chạy test server |

Đặt biến môi trường `MONGODB_URI` để dùng MongoDB khác, hoặc khai báo `spring.data.mongodb.uri` trong `source/server/atlas.properties`. Giữ thông tin đăng nhập ngoài Git. Có thể đổi cổng HTTP bằng `PORT`, cổng TCP bằng `TCP_PORT` và máy chủ của console bằng `TCP_HOST`. Hai cổng server phải khác nhau.

## Demo web và TCP cùng chơi

1. Tạo hai tài khoản trên web, dùng hai trình duyệt hoặc cửa sổ thường và cửa sổ riêng tư. Đăng nhập tài khoản thứ nhất rồi chọn **Tạo phòng mới**.
2. Từ cửa sổ dòng lệnh khác, chạy `npm run tcp` trong `source/`. Gõ `login <tài_khoản_thứ_hai> <mật_khẩu>` rồi `join <mã_phòng>`. Dùng tài khoản thử nghiệm trên máy cá nhân vì console hiển thị lệnh đã nhập và kết nối TCP truyền trực tiếp.
3. Đánh X trên web rồi gõ `8 8` trong console để đánh O ở hàng 8 cột 8 nếu ô còn trống. Thử `chat Xin chào`, `draw`, `resign`, `rematch` và `leave`. Lệnh `help` liệt kê các thao tác.
4. Thử `match` ở console và **Bắt đầu ghép đấu** trên web. Có thể thách đấu qua danh sách người chơi online. Muốn vào phòng riêng, nhập mã sáu ký tự của phòng.
5. Tải lại trang trong lúc đấu để kiểm tra kết nối lại. Khi một người mất kết nối, đồng hồ tạm dừng tối đa 30 giây. Hết thời gian chờ, người đó rời ván và bị xử thua.
6. Xem **Lịch sử đấu** và **Bảng xếp hạng**. Đổi tên bằng `name <tên_mới>` rồi mở lại ván cũ để kiểm tra tên hiển thị.

Bàn 15×15 tính thắng khi có từ năm quân liên tiếp trên hàng, cột hoặc đường chéo, kể cả khi bị chặn hai đầu. Hết ô hoặc hai bên đồng ý thì hòa. Mỗi người có năm phút, tối đa 30 giây mỗi lượt. Hết giờ khi chưa có nước đi nào thì hòa. Hai người đồng ý chơi lại sẽ đổi bên X/O. Khách có thể luyện tập với bot và đi lại, không giới hạn giờ.

### Vào phòng bằng mã trên điện thoại

Chạy `npm start`, cho điện thoại và máy tính vào cùng Wi-Fi. Tạo phòng trên máy tính rồi gửi mã sáu ký tự cho người chơi kia. Trên điện thoại, mở `http://<IPv4-máy-chủ>:8000`, đăng nhập tài khoản thứ hai, chọn đấu online và nhập mã phòng. Nếu không mở được trang, kiểm tra tường lửa hoặc chế độ cô lập thiết bị Wi-Fi.

Để thử từ mạng khác, dùng tên miền HTTPS hoặc tunnel hỗ trợ WebSocket trỏ đến cổng HTTP của server. Ví dụ khi đã cài cloudflared, chạy `cloudflared tunnel --url http://localhost:8000`, sau đó đặt `PUBLIC_URL` bằng địa chỉ HTTPS được cấp trước khi chạy `npm start`. Cổng TCP dành cho console thử nghiệm trên máy hoặc mạng riêng.

## Kiến trúc server

```text
React ── HTTP ───────── AuthController
      └─ WebSocket ─── CaroSocketHandler ─┐
Console ── TCP ─────── TcpServer ─────────┴─ RoomService ── CommandRouter
                                              ├─ MatchmakingService
                                              ├─ GameService ── GameRules
                                              └─ StatsService ── MongoHistoryStore
```

Hai kết nối nhận lệnh độc lập và cùng sử dụng trạng thái phòng. Khi console đi cờ, server kiểm tra nước đi rồi chủ động gửi trạng thái mới cho hai người. Trình duyệt nhận sự kiện qua WebSocket.

Mã Java nằm trong `source/server/src/main/java/com/caroclub/`. Client React và console nằm trong `source/client/`.

| Thư mục | Trách nhiệm |
| --- | --- |
| `network/` | Nhận khung TCP hoặc WebSocket và xác thực kết nối |
| `controller/` | HTTP cho tài khoản |
| `service/RoomService`, `CommandRouter` | Quản lý kết nối, phòng và chuyển lệnh đến nơi xử lý |
| `service/GameService`, `GameRules` | Lượt đi, đồng hồ, bot, kết quả và chơi lại |
| `service/MatchmakingService` | Hàng đợi theo thứ tự tham gia và lời mời thách đấu |
| `service/AuthService`, `StatsService` | Phiên đăng nhập, điểm, BXH và lịch sử cá nhân |
| `repository/`, `model/` | Truy cập MongoDB, chuyển dữ liệu cũ và định nghĩa dữ liệu |

Server chốt trạng thái phòng trong vùng khóa, mã hóa một lần cho mỗi bản tin chung và gửi theo hàng đợi riêng của từng kết nối. Các thao tác mạng và ghi MongoDB chạy sau khi nhả khóa.

## HTTP, WebSocket và TCP

| Endpoint | Giao thức | Mô tả |
| --- | --- | --- |
| GET / | HTTP | Phục vụ giao diện React đã build |
| GET /api/auth/me | HTTP/JSON | Trả tài khoản đang đăng nhập hoặc `null` |
| POST /api/auth/register | HTTP/JSON | Tạo tài khoản và đăng nhập |
| POST /api/auth/login | HTTP/JSON | Đăng nhập |
| POST /api/auth/logout | HTTP | Đăng xuất, thu hồi phiên |
| /ws | WebSocket | Kết nối hai chiều, gói tin JSON |

Các lệnh HTTP thay đổi tài khoản dùng header `X-Caro-Request: 1`. Đăng ký và đăng nhập nhận JSON gồm `username` và `password`. Trình duyệt gửi cookie HttpOnly `caro_auth` khi mở WebSocket. Tài khoản dùng tên 3–24 ký tự gồm chữ thường, số và dấu gạch dưới. Mật khẩu dài ít nhất 8 ký tự và tối đa 72 byte, lưu dưới dạng băm BCrypt.

WebSocket gửi từng bản tin JSON dạng văn bản. TCP đặt trước mỗi bản tin JSON UTF-8 một số nguyên big-endian 4 byte chứa độ dài nội dung theo byte. Console gửi `ping` mỗi 10 giây. Sau khi gửi `hello`, console có thể gửi `login` hoặc `logout`. TCP cũng hỗ trợ dùng phiên có sẵn qua `authToken` trong `hello`.

| Thao tác | JSON chung cho cả hai kết nối |
| --- | --- |
| Bắt đầu | `{"type":"hello","token":null}` |
| Tạo phòng | `{"type":"create"}` |
| Vào phòng | `{"type":"join","roomId":"A1B2C3"}` |
| Ghép trận hoặc hủy | `{"type":"match"}` / `{"type":"cancelMatch"}` |
| Đánh ô giữa | `{"type":"move","index":112}` |
| Chat | `{"type":"chat","text":"Xin chào"}` |
| Đổi tên | `{"type":"rename","name":"An"}` |
| Xem bảng xếp hạng | `{"type":"stats"}` |
| Kết thúc hoặc chơi lại | `{"type":"resign"}` / `{"type":"rematch"}` / `{"type":"leave"}` |

Server gửi `welcome`, trạng thái `room` nếu nối lại ván, sau đó gửi `lobby` và `stats`. Nhiều kết nối cùng một tài khoản dùng chung chỗ trong phòng. Chỉ lệnh `rename` thay đổi tên tài khoản.

## Dữ liệu và giới hạn

| Collection MongoDB | Dữ liệu |
| --- | --- |
| `users` | Tài khoản và tên hiển thị mới nhất |
| `auth_sessions` | Mã băm phiên và thời hạn 30 ngày |
| `userdetails` | Bộ đếm tích lũy số trận, thắng, thua và hòa |
| `matches` | Mã ván, người chơi, kết quả và các nước đi theo thứ tự |
| `schema_migrations` | Mốc chuyển đổi cấu trúc dữ liệu cũ |

Khi khởi động, server nạp tối đa **5.000 ván gần nhất** và đọc tên theo nhóm ID người chơi. Khi ván kết thúc, server ghi ván một lần, cập nhật bộ đếm theo lô rồi làm mới điểm, BXH và lịch sử trong RAM. Đổi tên làm mới tên ở các ván liên quan. Mỗi tài khoản nhận tối đa **30 ván** gần nhất trong tập này, gồm cả các ván đấu bot đã đăng nhập. Có thể dùng `LEGACY_HISTORY_FILE` trỏ đến tệp JSON cũ để nhập khi khởi động.

BXH lấy 20 người đứng đầu. Thắng được 1 điểm, hòa 0,5 điểm. Khi bằng điểm, ưu tiên điểm trung bình của đối thủ cao hơn, số nước trung bình khi thắng ít hơn, số nước trung bình khi thua nhiều hơn rồi số ván nhiều hơn. Sảnh và BXH dùng chung cách tính điểm. Server tính BXH từ kết quả ván và giữ trong RAM.

Server giữ phiên đã xác thực trong bộ nhớ đệm tối đa 30 giây và luôn kiểm tra hạn phiên. Đăng xuất qua HTTP thu hồi phiên và đóng các kết nối đang dùng phiên đó.

Bản demo chạy một tiến trình server, tối đa 100 phòng và 1.000 phiên chơi trong RAM. Phòng, hàng đợi, lời mời và chat mất khi khởi động lại. Mỗi phòng giữ 60 tin gần nhất, tối đa 300 ký tự mỗi tin. Trình duyệt lưu thêm lịch sử luyện tập cục bộ. Nếu MongoDB lỗi khi ghi, xem nhật ký server để xác định ván hoặc bộ đếm bị ảnh hưởng.
