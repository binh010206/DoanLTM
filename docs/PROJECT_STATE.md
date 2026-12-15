# TRẠNG THÁI DỰ ÁN — ĐỒ ÁN LẬP TRÌNH MẠNG (PROJECT STATE)

> Cập nhật lần cuối: `04/12/2026` (nghiệm thu lại trước báo cáo, xem mục 0).
> Quy tắc: Sau khi hoàn tất một hạng mục ở bất kỳ phiên nào, cập nhật ngắn gọn kết quả và việc tồn đọng vào tệp này để các phiên khác nắm bắt tức thì.

---

## 0. Kiểm tra trước báo cáo ngày 04/12/2026

- **ĐẠT phần mềm**: Java biên dịch theo `--release 17`. Chạy `TC01`–`TC16` với PostgreSQL tạm, kết quả **16/16 PASS**. TC09 trả `1 OPEN_IN` và `1 DENY_IN`, TC10 trả `1 OPEN_IN` và `9 DENY_IN`. Cả hai ca giữ đúng 3 UID trong `active_cards`. Swing mở được và các cổng `8080`/`1099` đã được giải phóng sau kiểm tra. PostgreSQL demo được đối soát chỉ đọc.
- **ĐẠT biên dịch firmware**: `esp32:esp32:esp32` dùng 987.579 byte Flash và 50.564 byte RAM. `--warnings all` ghi 4 cảnh báo biến không dùng trong thư viện ESP32Servo.
- **CẦN SỬA trước khi chốt tài liệu**: Office mở và phân trang được DOCX 67 trang, PPTX 16 slide. Thu hẹp các khẳng định về bảo đảm giao nhận TCP và tính nhất quán với barie vật lý. Sửa hướng dẫn chạy bộ test để dùng DB riêng vì quá trình khôi phục cấp lại ID nhật ký.
- **BỊ CHẶN nghiệm thu sa bàn**: Chưa xác nhận trên ESP32 thật. Điền Wi-Fi và IPv4 LAN, nạp chương trình, chạy thử lượt vào/ra qua hai đầu đọc, rồi đối chiếu barie, ba cảm biến và Swing. Khi trình diễn tranh suất cuối, dùng các cổng vào ảo qua TCP.

---

## 1. Thông tin chung
- **Đề tài**: Áp dụng kỹ thuật RMI xây dựng mô hình bãi đỗ xe phân tán giải quyết bài toán tranh chấp tài nguyên sử dụng giao thức TCP Socket.
- **Nhóm thực hiện**: Võ Thành Danh (`24IT037`) & Trần Quang Bình (`24IT027`) — Lớp `24JIT` (VKU).
- **Giảng viên hướng dẫn**: ThS. Nguyễn Thanh Cẩm — Học phần: Lập trình mạng (`tháng 11 năm 2026`).
- **Thư mục mã nguồn chính**: `D:\Lập trình mạng\TranQuangBinh_24IT027_DAMH\TranQuangBinh_24IT027_Code`
- **Tài liệu báo cáo & slide**:
  - `D:\Lập trình mạng\TranQuangBinh_24IT027_DAMH\TranQuangBinh_24IT027_BaoCao.docx`
  - `D:\Lập trình mạng\TranQuangBinh_24IT027_DAMH\TranQuangBinh_24IT027_Slide.pptx`
- **Ảnh chụp sa bàn & minh chứng runtime**: `D:\Lập trình mạng\docs\assets\sa-ban-thuc-te.jpg`, `D:\Lập trình mạng\docs\assets\runtime\*.png`

---

## 2. Hiện trạng các hạng mục (Mốc Nghiệm thu 30/11/2026)

| Hạng mục | Trạng thái | Ghi chú chi tiết |
| :--- | :---: | :--- |
| **Lõi Java RMI & TCP Gateway (`Server/`)** | **ĐẠT (Đã nghiệm thu)** | `ServerMain` (:1099), `TCPGateway` (:8080 đa luồng, `MAX_LINE_LENGTH = 128`, `TCP KeepAlive`, chống tràn RAM & tái ghép phân mảnh TCP), `ParkingServiceImpl` (`synchronized`), `PostgresManager` (JDBC Transaction `pgJDBC 42.7.14`). Biên dịch `--release 17 -Xlint:all` 0 lỗi. |
| **Giao diện Java Swing (`ParkingDashboard.java`)** | **ĐẠT (Đã hoàn thiện 2D)** | Dark Mode 1120x720, 4 thẻ KPI, sơ đồ 3 ô Graphics2D, 2 cổng IN/OUT mở 3s, bảng UID đang gửi, Real-time Log phân màu, an toàn EDT `SwingUtilities.invokeLater`. |
| **Firmware ESP32 (`tcp_Client/tcp_Client.ino`)** | **ĐẠT (`arduino-cli` 0 lỗi)** | 2 RC522 chung SPI (tách RST 22 & 27, chẩn đoán `VersionReg` & tự hồi phục `TxControlReg`), 2 Servo SG90 (25 & 26), 3 HC-SR04 (`ENABLE_ULTRASONIC`, `medianOf3`, lọc vùng mù `< 2 cm`), `setNoDelay(true)`, timeout 3s hủy socket. Biên dịch `esp32:esp32` đạt `987,579 B` Flash / `50,564 B` RAM, `0` warning. |
| **Sa bàn phần cứng thực tế** | Sẵn sàng cắm chạy thực địa | Đã lên khung 3 ô đỗ, hộp pin + mạch hạ áp `LM2596`, breadboard ESP32, 2 trụ RFID RC522 (1 IN, 1 OUT), 2 barie Servo SG90, **3 thẻ vật lý**. Khi demo thật chỉ cần điền SSID/Password Wi-Fi & IP LAN vào `tcp_Client.ino` rồi nạp. |
| **Cơ sở dữ liệu PostgreSQL 18 (`ltm_parking`)** | **ĐẠT (Đã nghiệm thu)** | Đã khởi tạo tách biệt role & DB `ltm_parking` trên PostgreSQL 18.6 (`127.0.0.1:5432`, cô lập 100% với `dacs4`), nạp chuẩn `database/schema.sql` (`active_cards`, `parking_logs` + `CHECK` constraint), cấu hình biến User `LTM_DB_PASSWORD`. |
| **Bộ kiểm thử tự động 16 ca & Stress Test Race Condition** | **ĐẠT (`16/16 PASS`)** | Đóng gói tại `test/ParkingIntegrationTest.java` (`TC01`–`TC16`): giao thức, anti-passback, `STATUS` chống lệch luồng, cảm biến đầy `1\|1\|1`, tranh suất cuối 2 cổng & burst 10 cổng bằng `CountDownLatch`, crash recovery, ACID rollback `ERROR_DB`, phân mảnh luồng byte TCP (`TC15`) & chặn khung quá khổ 4096 byte (`TC16`). |
| **Báo cáo `.docx` (67 trang) & Slide `.pptx` (16 slide)** | **ĐẠT (Chuẩn ĐAMH `24JIT`)** | Đã chuẩn hóa bìa (GVHD ThS. Nguyễn Thanh Cẩm, tháng 11/2026, `0` lỗi dính chữ), mục tiêu `M1`–`M6`, Danh mục Bảng + 12 bảng kỹ thuật, chiều sâu OSI/TCP Byte-stream/Timeout/ACID, Phụ lục A & B nhúng ảnh Runtime thật (`docs/assets/runtime/*.png` + sa bàn thật), Slide chuẩn hóa đủ 16 trang. |
| **Trạm Giám sát & Mô phỏng Desktop JavaFX 21 3D (`ClientFX/`)** | **ĐẠT (Thuần JavaFX 21 3D)** | Đã đóng gói OpenJFX `21.0.2` trong `lib/javafx/` và xây dựng `ClientFX/` (`ParkingNetworkController`, `ParkingCampus3DView`, `ParkingFXApp`, `parking-fx.css`): giao diện Enterprise (Sidebar Navy + ☀️ Sáng / 🌙 Tối + Sa bàn JavaFX Native 3D xoay 360° + Đua `CountDownLatch` đa cổng trực quan), kết nối thuần RMI `:1099` & TCP `:8080`, giữ nguyên 100% Java Swing gốc và `16/16 PASS`. |

---

## 3. Lộ trình tiếp theo
1. **Ưu tiên 1 (Cốt lõi Đề cương ĐAMH — ĐÃ HOÀN TẤT 100% PHẦN MỀM, CSDL, BÁO CÁO & SLIDE)**:
   - [x] Khởi tạo & đối soát PostgreSQL 18 `ltm_parking` cô lập an toàn.
   - [x] Gia cố `TCPGateway.java` (`MAX_LINE_LENGTH = 128`, `KeepAlive`) & `tcp_Client.ino` (`arduino-cli` clean 100%).
   - [x] Nghiệm thu độc lập bộ kiểm thử **`16/16 PASS`** (`TC01`–`TC16`).
   - [x] Chuẩn hóa toàn diện `TranQuangBinh_24IT027_BaoCao.docx` & `TranQuangBinh_24IT027_Slide.pptx` theo chuẩn lớp `24JIT`.
2. **Ưu tiên 2 (Khi cắm Sa bàn ESP32 thật để chạy demo bảo vệ)**:
   - Điền SSID/Password Wi-Fi (hoặc Hotspot điện thoại) và IPv4 LAN của Laptop chạy `TCPGateway` vào `tcp_Client.ino` rồi nạp lên ESP32 (nhớ kiểm tra log `[RFID IN]` / `[RFID OUT]` `VersionReg = 0x91/0x92` trên Serial `115200`).
   - Nếu lúc thử bàn chưa cắm đủ 3 cảm biến HC-SR04, đổi `#define ENABLE_ULTRASONIC 0` để báo `0|0|0` không bị chặn nhầm `DENY_FULL`.
3. **Ưu tiên 3 (Tùy chọn nâng cao nếu người dùng muốn làm thêm)**:
   - Mô hình **3D Digital Twin & Multi-Gate Race Simulator** kết nối như một nút RMI Client phụ trợ.
