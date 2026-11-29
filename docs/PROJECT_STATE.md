# TRẠNG THÁI DỰ ÁN — ĐỒ ÁN LẬP TRÌNH MẠNG (PROJECT STATE)

> Cập nhật lần cuối: `29/11/2026` (Khởi tạo hệ thống 5 phiên chuyên trách & đối chiếu sa bàn thực tế).
> Quy tắc: Sau khi hoàn tất một hạng mục ở bất kỳ phiên nào, cập nhật ngắn gọn kết quả và việc tồn đọng vào tệp này để các phiên khác nắm bắt tức thì.

---

## 1. Thông tin chung
- **Đề tài**: Áp dụng kỹ thuật RMI xây dựng mô hình bãi đỗ xe phân tán giải quyết bài toán tranh chấp tài nguyên sử dụng giao thức TCP Socket.
- **Nhóm thực hiện**: Võ Thành Danh (`24IT037`) & Trần Quang Bình (`24IT027`) — Lớp `24JIT` (VKU).
- **Thư mục mã nguồn chính**: `D:\Lập trình mạng\TranQuangBinh_24IT027_DAMH\TranQuangBinh_24IT027_Code`
- **Tài liệu báo cáo & slide**:
  - `D:\Lập trình mạng\TranQuangBinh_24IT027_DAMH\TranQuangBinh_24IT027_BaoCao.docx`
  - `D:\Lập trình mạng\TranQuangBinh_24IT027_DAMH\TranQuangBinh_24IT027_Slide.pptx`
- **Ảnh chụp sa bàn phần cứng thật**: `D:\Lập trình mạng\docs\assets\sa-ban-thuc-te.jpg`

---

## 2. Hiện trạng các hạng mục (Baseline 29/11/2026)

| Hạng mục | Trạng thái | Ghi chú chi tiết |
| :--- | :---: | :--- |
| **Lõi Java RMI & PostgreSQL (`Server/`)** | Đã có code nền | `ServerMain` (:1099), `TCPGateway` (:8080 đa luồng), `ParkingServiceImpl` (`synchronized`), `PostgresManager` (JDBC Transaction `pgJDBC 42.7.14`). |
| **Giao diện Java Swing (`ParkingDashboard.java`)** | Đã hoàn thiện 2D | Dark Mode 1120x720, 4 thẻ KPI, sơ đồ 3 ô Graphics2D, 2 cổng IN/OUT mở 3s, bảng UID đang gửi, Real-time Log phân màu. |
| **Firmware ESP32 (`tcp_Client/tcp_Client.ino`)** | Đã có code nền | Đọc 2 RC522 chung SPI (tách RST 22 & 27), 2 Servo SG90 (25 & 26), 3 HC-SR04, gửi `IN\|UID`, `OUT\|UID`, `STATUS\|s1\|s2\|s3` qua TCP. |
| **Sa bàn phần cứng thực tế** | Đang lắp ráp / Kiểm chứng | Đã lên khung bìa cứng 3 ô đỗ, hộp pin + mạch hạ áp `LM2596`, breadboard ESP32, 2 trụ RFID RC522 (1 IN, 1 OUT) và 2 barie Servo SG90; có **3 thẻ vật lý**. Cần kiểm chứng đầy đủ với 3 cảm biến HC-SR04 và khớp Wi-Fi/IP LAN thật. |
| **Bộ kiểm thử tự động 13 ca & Stress Test Race Condition** | **Chưa đóng gói trong repo** | Báo cáo & Slide nêu 13 phép kiểm tra (vào/ra, anti-passback, 2 client tranh suất cuối, crash recovery, lỗi DB rollback `ERROR_DB`), nhưng thư mục code hiện chưa có file test tự động để chạy lại 1 lệnh khi demo/nghiệm thu. |
| **Báo cáo `.docx` & Slide `.pptx`** | Đã có bản thảo đầy đủ | Đã có 3 chương báo cáo và 16 slide thuyết trình; cần rà soát lần cuối sau khi chốt test phần cứng thật. |
| **Giai đoạn mở rộng (Sa bàn 3D + Simulator Tranh chấp)** | Chờ sau đề cương | Chỉ triển khai **sau khi** nghiệm thu xong 100% phần cứng thật + 13 bài test cốt lõi. Kiến trúc dự kiến: RMI Client thứ hai đọc trạng thái từ `:1099` đẩy ra Web 3D (React + R3F), giữ nguyên Java Swing gốc. |

---

## 3. Lộ trình ưu tiên sắp tới
1. **Ưu tiên 1 (Cốt lõi đề cương)**:
   - Xác minh cơ sở dữ liệu `ltm_parking` trên PostgreSQL 18 của máy hiện tại và biên dịch chạy thử `ServerMain` + `TCPGateway`.
   - Xây dựng lại bộ **Automated Integration & Concurrency Test Suite (13+ phép kiểm tra)** bằng Java thuần (dùng `CountDownLatch` để tái hiện chính xác 100% kịch bản 2 cổng TCP tranh suất thứ 3 cuối cùng và kịch bản rollback `ERROR_DB`).
2. **Ưu tiên 2 (Ghép nối & Nghiệm thu Sa bàn thật)**:
   - Cấu hình SSID/Password Wi-Fi và IP LAN máy chạy `TCPGateway` vào `tcp_Client.ino`.
   - Kiểm tra thực địa 2 RC522 (không treo SPI), 2 Servo SG90 (nguồn LM2596 ổn định không reset ESP32), 3 HC-SR04 (hoặc xử lý an toàn nếu chưa cắm đủ cảm biến để `firstEmptySlot()` không chặn nhầm!).
3. **Ưu tiên 3 (Mở rộng sau khi chốt đề cương)**:
   - Xây dựng mô hình **3D Digital Twin & Multi-Gate Race Simulator** kết nối như một nút RMI Client độc lập để trình diễn trực quan pha tranh chấp 2 xe lao vào 2 cổng trước hội đồng.
