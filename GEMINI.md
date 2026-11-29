# QUY TẮC WORKSPACE — ĐỒ ÁN LẬP TRÌNH MẠNG (VKU 2026)

Mọi phiên làm việc trong Project **Lập trình mạng** tự động nạp tệp này. Bắt buộc đọc kỹ và tuân thủ tuyệt đối.

---

## 1. Bối cảnh Đề tài & Cấu trúc Thư mục
- **Tên đề tài**: *Áp dụng kỹ thuật RMI xây dựng mô hình bãi đỗ xe phân tán giải quyết bài toán tranh chấp tài nguyên sử dụng giao thức TCP Socket*.
- **Sinh viên thực hiện**: Võ Thành Danh (`24IT037`) & Trần Quang Bình (`24IT027`) — Lớp `24JIT`.
- **Thư mục gốc Workspace**: `D:\Lập trình mạng`
  - **Mã nguồn đồ án**: `D:\Lập trình mạng\TranQuangBinh_24IT027_DAMH\TranQuangBinh_24IT027_Code`
  - **Báo cáo & Slide**: `D:\Lập trình mạng\TranQuangBinh_24IT027_DAMH\` (`TranQuangBinh_24IT027_BaoCao.docx`, `TranQuangBinh_24IT027_Slide.pptx`)
  - **Tài liệu điều phối AI**: `D:\Lập trình mạng\docs\CONTRACTS.md`, `D:\Lập trình mạng\docs\PROJECT_STATE.md`, ảnh sa bàn thật `D:\Lập trình mạng\docs\assets\sa-ban-thuc-te.jpg`.
  - *(Lưu ý: Các tệp `NiX*` và `nix_*` ở gốc `D:\Lập trình mạng` là bài tập môn khác, đã đưa vào `.gitignore` — tuyệt đối KHÔNG chạm vào hoặc xóa).*

---

## 2. Thực tế Sa bàn Phần cứng & Bài toán Tranh chấp (RẤT QUAN TRỌNG)
- **Sa bàn thật chỉ có**:
  - **3 ô đỗ xe** (`CAPACITY = 3`), **3 thẻ RFID vật lý**.
  - **2 cổng vật lý = 1 Cổng VÀO (`Gate IN`) + 1 Cổng RA (`Gate OUT`)** nối chung trên **1 mạch ESP32** (cấp nguồn qua hộp pin + mạch hạ áp `LM2596`).
- **Hệ quả kỹ thuật bắt buộc nhớ**:
  - Trên sa bàn thật chỉ có **1 đầu đọc Cổng VÀO** và **tối đa 3 thẻ vật lý**. Khi 2 thẻ thật đã vào bãi (còn 1 suất cuối), ngoài đời chỉ còn đúng 1 thẻ vật lý thứ 3.
  - Vì vậy, để kiểm thử và trình diễn **Race Condition (nhiều cổng vào cùng tranh 1 suất trống cuối cùng)**, hệ thống sử dụng kiến trúc mở của `TCPGateway:8080`: cho phép **các Cổng Vào mô phỏng bằng phần mềm (Multi-threaded TCP Client dùng `CountDownLatch`)** đóng vai Cổng Vào #2, #3 trên mạng cùng gửi `IN|<UID>\n` đồng thời ở cấp độ mili-giây vào `TCPGateway:8080` -> `ParkingServiceImpl` (`synchronized` trên RMI `:1099`).
  - Lưu ý cảm biến: `ParkingServiceImpl.processEntry()` kiểm tra `activeCards.size() >= 3 || firstEmptySlot() == 0`. Nếu trên sa bàn chưa cắm hoặc nhiễu HC-SR04 báo cả 3 ô `true`, `firstEmptySlot()` trả `0` và sẽ chặn `DENY_FULL` dù chưa có thẻ nào! Luôn đối chiếu `STATUS|s1|s2|s3` khi gỡ lỗi phần cứng.

---

## 3. Môi trường Máy tính Windows Hiện tại (Đã xác minh)
- **Hệ điều hành**: Windows + PowerShell (mỗi lệnh chạy phiên mới, chú ý `Set-Location` hoặc đường dẫn đầy đủ).
- **Java**: `OpenJDK 21.0.8 LTS` (`java` và `javac` có sẵn trong `PATH`; biên dịch với `--release 17 -encoding UTF-8` để tương thích chuẩn JDK 17+ trong README).
- **PostgreSQL**: Dịch vụ `postgresql-x64-18` đang chạy ở cổng `5432`. Công cụ `psql` nằm tại:
  `"C:\Program Files\PostgreSQL\18\bin\psql.exe"` (chưa gắn sẵn vào `PATH`, hãy gọi bằng đường dẫn đầy đủ này).
- **Thư viện JDBC**: Đóng gói sẵn tại `TranQuangBinh_24IT027_DAMH\TranQuangBinh_24IT027_Code\lib\postgresql-42.7.14.jar`.

---

## 4. Phân vai 5 Phiên Làm việc trong Project `Lập trình mạng`

Để tránh xung đột sửa đè tệp (race condition của chính các Agent!), mỗi phiên tuân thủ đúng phạm vi sở hữu:

1. **`Cố vấn - Test`** *(Model: Carbon High)*:
   - Kích hoạt skill `ltm-advisor-qa`, `writing-plans`, `requesting-code-review`, `verification-before-completion`.
   - Chốt Micro-Spec, sinh prompt giao việc khóa phạm vi tệp cho 4 phiên kia, đọc `git diff` và chạy test độc lập để nghiệm thu (`ĐẠT` / `CẦN SỬA` / `BỊ CHẶN`).
2. **`[RMI & Core] Đồng bộ, TCP Gateway & DB`** *(Model: Carbon High)*:
   - Phụ trách: `Server/ParkingService.java`, `Server/ParkingServiceImpl.java`, `Server/TCPGateway.java`, `Server/PostgresManager.java`, `Server/ServerMain.java`, `database/schema.sql`.
3. **`[Edge IoT] Firmware ESP32 & Giao thức TCP`** *(Model: Carbon High / Neon Medium)*:
   - Phụ trách: `tcp_Client/tcp_Client.ino` (SPI multi-reader 2 RC522, PWM 2 Servo SG90, 3 HC-SR04, Wi-Fi/TCP reconnect & timeout 3s).
4. **`[UI & Sim] Swing Monitor & Mô phỏng 3D`** *(Model: Neon Medium / High)*:
   - Phụ trách: `Server/ParkingDashboard.java` (giữ chuẩn EDT `SwingUtilities.invokeLater`) và phần mở rộng sau đề cương (mô hình sa bàn 3D + giao diện giả lập bắn tranh chấp đa cổng kết nối như 1 RMI Client phụ trợ, **không phá hỏng Java Swing gốc**).
5. **`[QA & Docs] Stress Test Tranh chấp & Báo cáo`** *(Model: Hydrogen Medium, tăng Neon/Carbon khi chốt sơ đồ & báo cáo)*:
   - Phụ trách: Xây dựng & chạy bộ test tự động 13+ kịch bản (TCP/RMI/PostgreSQL/Race Condition), cập nhật `README.md`, `docs/PROJECT_STATE.md`, đối soát số liệu với `BaoCao.docx` & `Slide.pptx`.

---

## 5. Quy tắc Kỷ luật Bắt buộc
1. **Đọc trước khi làm**: Luôn đọc `docs/CONTRACTS.md` và `docs/PROJECT_STATE.md` ở đầu phiên.
2. **Không phá hợp đồng**: Không tự ý đổi mã phản hồi `DENY_IN`/`DENY_OUT` trên TCP thành `DENY_FULL`/`DENY_PASSBACK`, không trả phản hồi cho gói `STATUS|...`, không bỏ `synchronized` hoặc gộp sai transaction PostgreSQL.
3. **An toàn môi trường Windows**: Cấm tạo file `.bat`/`.cmd` rác trong mã nguồn nộp; **cấm tự ý `git push`** khi người dùng chưa yêu cầu; không lưu mật khẩu thật của PostgreSQL hay Wi-Fi cá nhân cứng vào commit nếu chưa được yêu cầu.
4. **Đồng bộ liên phiên**: Sau khi hoàn thành hạng mục được giao, cập nhật tóm tắt ngắn gọn vào `docs/PROJECT_STATE.md`.
