# Caro Club — Game Caro đối kháng trực tuyến

**Bài tập lớn môn Lập trình mạng · INT1433-08 · Nhóm 09**

## Thành viên và phân công

| Thành viên | MSSV |
| --- | --- |
| Nguyễn Huy Hoàng | B23DCCN336 |
| Lê Doãn Trung | B23DCCN854 |
| Nguyễn Công Quân | B23DCCN678 |

## Tổng quan

Caro Club cho phép hai người chơi trên cùng bàn cờ 15×15 từ trình duyệt hoặc dòng lệnh. Người chơi có thể tạo phòng bằng mã, ghép trận tự động, chat, xem lại ván đấu và tra cứu bảng xếp hạng. Khách có thể luyện tập với bot.

## Công nghệ sử dụng và giao tiếp

| Thành phần | Công nghệ | Vai trò |
| --- | --- | --- |
| [Client](source/client/) | React, TypeScript, Vite, Node.js | Giao diện web và client TCP |
| [Server](source/server/) | Java 21, Spring Boot, Spring Data MongoDB | Xác thực, quản lý phòng, kiểm tra nước đi và đồng bộ bàn cờ |
| Cơ sở dữ liệu | MongoDB | Lưu tài khoản, phiên đăng nhập và lịch sử đấu |

Web dùng **HTTP** cho tài khoản và **WebSocket** (`/ws`) cho trận đấu trên cổng `8000`. Client dòng lệnh dùng **TCP** cổng `3001`. Mỗi bản tin TCP gồm 4 byte độ dài theo thứ tự big-endian và nội dung JSON UTF-8.

## Cài đặt và chạy

Cài Node.js 22+, JDK 21 và Maven 3.9+. Khởi động MongoDB trên cổng `27017` hoặc chạy `docker compose up -d mongo` tại thư mục gốc. Nếu dùng MongoDB Atlas, đặt biến môi trường `MONGODB_URI`.

```sh
cd source
npm install
npm start
```

`npm start` biên dịch giao diện và khởi động server. Mở [http://localhost:8000](http://localhost:8000). Để kiểm tra bản build và chạy kiểm thử JUnit, dùng `npm run check` trong `source/`.

## Chạy thử hai người

1. Mở `http://localhost:8000` và `http://127.0.0.1:8000` trong hai tab, rồi đăng nhập hai tài khoản khác nhau. Nếu chơi qua LAN, máy thứ hai mở `http://<IP-máy-chủ>:8000`.
2. Chọn **Đấu online**. Người thứ nhất tạo phòng, người thứ hai nhập mã 6 ký tự để tham gia.
3. Luân phiên đi cờ và gửi tin nhắn để kiểm tra đồng bộ giữa hai bên.

Để người thứ hai chơi qua TCP, mở terminal khác trong `source/`, chạy `npm run tcp` rồi nhập `login <tài_khoản> <mật_khẩu>` và `join <mã_phòng>`. Dùng tài khoản đã đăng ký trên web. Gõ `help` để xem các lệnh.
