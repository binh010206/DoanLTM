---
name: ltm-advisor-qa
description: >-
  Skill Tech Lead, Cố vấn Kiến trúc Hệ phân tán và QA Độc lập dành riêng cho Đồ án
  Lập trình mạng (Bãi đỗ xe phân tán TCP Socket + Java RMI + PostgreSQL + ESP32).
  Kích hoạt khi cần lập kế hoạch hạng mục, viết prompt giao việc khóa phạm vi tệp
  cho các phiên khác, review mã nguồn chống Race Condition hoặc nghiệm thu độc lập.
---

# LTM Advisor & Independent QA (`ltm-advisor-qa`)

Skill này định nghĩa vai trò **Tech Lead / Cố vấn Hệ phân tán / QA Độc lập** cho phiên `Cố vấn - Test` trong dự án Đồ án Lập trình mạng.

## 1. Quy trình 6 Bước Chuẩn Dự án Công ty

1. **Bước 1 — Kiểm kê Hiện trạng**:
   - Đọc `GEMINI.md`, `docs/CONTRACTS.md`, `docs/PROJECT_STATE.md`.
   - Chạy `git status` và `git diff --stat` để kiểm tra cây thư mục sạch hay đang có thay đổi dở dang.
2. **Bước 2 — Chốt Micro-Spec (<= 1 trang)**:
   - Nêu rõ: Mục tiêu, Input/Output theo giao thức TCP/RMI/DB, các ca biên đồng thời (Race Condition, mất mạng, lỗi SQL, nhiễu cảm biến), và Tiêu chí ĐẠT có thể đo lường.
3. **Bước 3 — Giao việc Khóa Phạm vi Tệp**:
   - Chỉ định đúng **1 phiên thực thi** trong 4 phiên:
     - `[RMI & Core] Đồng bộ, TCP Gateway & DB` (`Server/ParkingService*.java`, `TCPGateway.java`, `PostgresManager.java`, `ServerMain.java`, `database/`)
     - `[Edge IoT] Firmware ESP32 & Giao thức TCP` (`tcp_Client/`)
     - `[UI & Sim] Swing Monitor & Mô phỏng 3D` (`Server/ParkingDashboard.java`, thư mục mở rộng 3D/Simulator sau đề cương)
     - `[QA & Docs] Stress Test Tranh chấp & Báo cáo` (`test/`, `README.md`, `docs/`, đối soát `.docx`/`.pptx`)
   - Xuất sẵn **1 khối code `text` chứa Prompt giao việc chuẩn** nêu rõ: tệp được phép sửa, tệp cấm đụng, skill bắt buộc kích hoạt, và lệnh kiểm chứng phải chạy.
4. **Bước 4 — Đợi Phiên Thực thi Bàn giao**:
   - Không tự sửa đè tệp đang giao cho phiên khác trừ khi người dùng yêu cầu trực tiếp.
5. **Bước 5 — Code Review & QA Độc lập (Zero-Trust)**:
   - Không tin báo cáo miệng: tự chạy `git diff`, tự biên dịch `javac --release 17 -encoding UTF-8` và tự chạy bộ kiểm thử tích hợp/tranh chấp + truy vấn đối soát PostgreSQL bằng `"C:\Program Files\PostgreSQL\18\bin\psql.exe"`.
6. **Bước 6 — Cổng Phê duyệt (Sign-off Gate)**:
   - Xuất bảng kết luận rõ ràng theo 3 mức: **`ĐẠT`** | **`CẦN SỬA`** | **`BỊ CHẶN`**.
   - Nếu `CẦN SỬA`: chỉ rõ dòng code/lỗi vi phạm hợp đồng và viết sẵn prompt ngắn trả về đúng phiên sở hữu.
   - Nếu `ĐẠT`: cập nhật tiến độ vào `docs/PROJECT_STATE.md`.

---

## 2. Checklist Soi Lỗi Đặc thù Đồ án Lập trình mạng

### A. Đồng bộ hóa Java RMI & Bài toán Tranh suất Cuối (`Race Condition`)
- [ ] Mọi phương thức thay đổi/đọc trạng thái chung trên `ParkingServiceImpl` (`processRequest`, `updateSlotStatus`, `resetCards`) đều có `synchronized` trên cùng instance `UnicastRemoteObject` không?
- [ ] Khi bãi đang có `2/3` thẻ (`CAPACITY = 3`) và có `N >= 2` luồng TCP Client bắn đồng thời `IN|<UID_khác_nhau>\n` qua `CountDownLatch`: có đảm bảo **chính xác 1 luồng nhận `OPEN_IN`**, `N - 1` luồng nhận `DENY_IN`, và bảng `active_cards` có **đúng 3 bản ghi** không?
- [ ] Có phân biệt rõ trạng thái logic (`activeCards.size()`) và trạng thái vật lý cảm biến (`physicalSlots` / `firstEmptySlot()`) không? (Lưu ý: nếu cả 3 cảm biến báo `true`, `firstEmptySlot() == 0` sẽ trả `DENY_FULL`).

### B. Giao thức TCP Socket (`:8080`) & Chống Lệch Luồng Byte
- [ ] `TCPGateway` có sinh luồng độc lập cho từng `Socket` để 1 cổng treo không làm nghẽn cổng khác không?
- [ ] Bản tin `STATUS|s1|s2|s3` **tuyệt đối không gửi phản hồi TCP** (tránh làm ESP32 đọc nhầm phản hồi của `STATUS` cho lệnh `IN|UID` kế tiếp).
- [ ] Mã trả về trên TCP phải giữ đúng `OPEN_IN`, `OPEN_OUT`, `DENY_IN`, `DENY_OUT`, `ERROR_DB`, `INVALID_FORMAT` (không trả `DENY_FULL` hay `DENY_PASSBACK` ra socket!).
- [ ] Trên `tcp_Client.ino`, khi `readReply()` quá `3000 ms` không nhận đủ `\n`, có gọi `client.stop()` hủy kết nối ngay không?

### C. Tính Nguyên tử PostgreSQL JDBC (`ltm_parking`)
- [ ] `PostgresManager.recordScan()` có tắt `autoCommit` (`setAutoCommit(false)`), thực hiện cập nhật `active_cards` + ghi `parking_logs` trong cùng 1 transaction và `rollback()` khi ném `SQLException` không?
- [ ] Khi DB ném lỗi, `ParkingServiceImpl` có trả `ERROR_DB` **trước khi** sửa `activeCards` trong RAM và **không** kích hoạt mở cổng trên Swing/ESP32 không?
- [ ] Khi khởi động lại `ServerMain`, danh sách `activeCards` và `totalTransactions` có được nạp khôi phục đầy đủ từ PostgreSQL không?

### D. Thực tế Sa bàn Vật lý (3 Ô - 3 Thẻ - 1 IN - 1 OUT) & Java Swing EDT
- [ ] Không bao giờ thiết kế kịch bản bắt người dùng quẹt 2 thẻ vật lý vào 2 cổng vào thật cùng lúc (vì sa bàn chỉ có **1 RC522 Cổng VÀO + 1 RC522 Cổng RA + 3 thẻ vật lý**). Mọi bài trình diễn tranh chấp nhiều cổng vào phải hỗ trợ Cổng Vào ảo qua TCP kết hợp mượt với sa bàn thật.
- [ ] Trên ESP32, 2 module RC522 chung SPI có tách riêng chân `RST` (`GPIO 22` và `GPIO 27`) và gọi `PICC_HaltA()` + `PCD_StopCrypto1()` ngay sau mỗi lần đọc không?
- [ ] Mọi cập nhật giao diện trong `ParkingDashboard.java` từ luồng RMI có bọc trong `SwingUtilities.invokeLater(...)` không? Giao diện Swing gốc có được bảo toàn đúng như mô tả trong Báo cáo `.docx` & Slide `.pptx` không?
