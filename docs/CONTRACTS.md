# HỢP ĐỒNG KỸ THUẬT BẤT BIẾN — ĐỒ ÁN LẬP TRÌNH MẠNG (LTM)

> **CẢNH BÁO**: Mọi phiên làm việc KHÔNG ĐƯỢC tự ý thay đổi tên hàm RMI, cổng mạng, khuôn dạng gói tin TCP, tên bảng/ràng buộc PostgreSQL hoặc mã phản hồi dưới đây nếu chưa được người dùng và phiên `Cố vấn - Test` phê duyệt, vì toàn bộ Báo cáo (`.docx`) và Slide (`.pptx`) đã viết khớp với hợp đồng này.

---

## 1. Giới hạn Vật lý của Sa bàn Thật (Hardware Reality Contract)

Đối chiếu ảnh thực tế tại `docs/assets/sa-ban-thuc-te.jpg` và mã nguồn `tcp_Client/tcp_Client.ino`:

- **Số ô đỗ vật lý (`CAPACITY`)**: **Đúng 3 ô** (`Ô 1`, `Ô 2`, `Ô 3`).
- **Số thẻ RFID vật lý hiện có**: **Đúng 3 thẻ MIFARE 13.56 MHz**.
- **Số cổng vật lý trên sa bàn**: **2 cổng = 1 Cổng VÀO (`Gate IN`) + 1 Cổng RA (`Gate OUT`)** gắn chung trên **1 vi điều khiển ESP32-WROOM-32** (nuôi qua bộ pin + mạch hạ áp Buck `LM2596` chống sụt áp khi kéo Servo).
- **Sơ đồ chân ESP32 cố định**:
  - Bus SPI dùng chung: `SCK = GPIO 18`, `MISO = GPIO 19`, `MOSI = GPIO 23`.
  - `RFID Cổng VÀO (mfrc522_IN)`: `SS/SDA = GPIO 5`, `RST = GPIO 22` (tách chân RST độc lập + gọi `PICC_HaltA()` & `PCD_StopCrypto1()` ngay sau khi đọc).
  - `RFID Cổng RA (mfrc522_OUT)`: `SS/SDA = GPIO 4`, `RST = GPIO 27`.
  - `Servo SG90`: Cổng VÀO = `GPIO 25`, Cổng RA = `GPIO 26` (`0°` = đóng, `90°` = mở trong `3000 ms` rồi đóng).
  - `3 Cảm biến siêu âm HC-SR04` (ngưỡng `< 10 cm` = có xe):
    - Ô 1: `TRIG = GPIO 32`, `ECHO = GPIO 35`
    - Ô 2: `TRIG = GPIO 33`, `ECHO = GPIO 34`
    - Ô 3: `TRIG = GPIO 13`, `ECHO = GPIO 14`

### Hệ quả bắt buộc cho bài toán Tranh chấp Tài nguyên (Race Condition):
1. Với **1 đầu đọc Cổng VÀO vật lý** trên 1 vòng lặp `loop()` ESP32 và **tối đa 3 thẻ vật lý**, sa bàn phần cứng tự thân chỉ có 1 làn vào; khi 2 thẻ đã gửi trong bãi (còn 1 ô trống cuối cùng), ngoài đời chỉ còn đúng **1 thẻ vật lý thứ 3**.
2. Do đó, kịch bản **Tranh suất cuối (Race Condition)** bắt buộc được thiết kế theo mô hình **Hybrid / Multi-Gate qua `TCPGateway:8080`**:
   - **Cách A (Tự động hóa 100% khi chấm thuật toán)**: Giả lập 2 (hoặc N) Cổng Vào phân tán bằng `CountDownLatch` trong Java TCP Client gửi đồng thời `IN|<UID_A>\n` và `IN|<UID_B>\n` tới `127.0.0.1:8080` khi bãi đang có 2 thẻ.
   - **Cách B (Kết hợp Sa bàn thật + Cổng Vào ảo trên Laptop)**: Cho 2 thẻ vật lý quẹt vào sa bàn thật trước (bãi có 2/3 xe), sau đó kích hoạt Cổng Vào ảo số 2 trên máy tính đua đồng thời (hoặc kiểm chứng khóa đồng bộ) cùng thẻ vật lý thứ 3.

---

## 2. Hợp đồng Giao thức Tầng Ứng dụng qua TCP Socket (`:8080`)

- **Transport**: TCP hướng kết nối, mã hóa `UTF-8`, mỗi bản tin kết thúc bằng ký tự xuống dòng `\n` (`LF`).
- **Cổng lắng nghe của `TCPGateway`**: `8080` (mô hình Blocking I/O, **1 `Thread` độc lập cho mỗi kết nối `Socket`**, bật `TCP KeepAlive`).
- **Giới hạn khung dòng an toàn (`MAX_LINE_LENGTH = 128` ký tự)**: Để chống tấn công làm tràn bộ nhớ đệm khi luồng byte không có ký tự ngắt dòng `\n`, nếu một dòng vượt quá `128` ký tự trước khi gặp `\n`, `TCPGateway` trả `INVALID_FORMAT\n` và đóng ngay kết nối `Socket` đó.
- **Định dạng UID hợp lệ tại Gateway**: chuỗi Hex khớp biểu thức chính quy `[0-9A-Fa-f]{8,20}`, được chuẩn hóa `toUpperCase(Locale.ROOT)` trước khi gọi RMI.

| Chiều | Cú pháp gói tin | Phản hồi TCP từ `TCPGateway` | Quy tắc bắt buộc |
| :--- | :--- | :--- | :--- |
| `Client -> Gateway` | `IN\|<UID>\n` | `OPEN_IN\n` \| `DENY_IN\n` \| `ERROR_DB\n` | Chỉ mở Servo Vào khi nhận đúng `OPEN_IN`. |
| `Client -> Gateway` | `OUT\|<UID>\n` | `OPEN_OUT\n` \| `DENY_OUT\n` \| `ERROR_DB\n` | Chỉ mở Servo Ra khi nhận đúng `OPEN_OUT`. |
| `Client -> Gateway` | `STATUS\|s1\|s2\|s3\n` *(hoặc `s1,s2,s3`)* | *(Không gửi phản hồi TCP)* | `s1,s2,s3` thuộc `{0, 1}`. **Tuyệt đối không trả dòng phản hồi** để không làm lệch luồng đọc `readReply()` của lần quẹt thẻ kế tiếp trên ESP32. |
| `Client -> Gateway` | Sai cú pháp (không rỗng) | `INVALID_FORMAT\n` | Dòng rỗng `""` thì bỏ qua không trả lời. |

- **Quy tắc Timeout phía ESP32 (`REPLY_TIMEOUT_MS = 3000`)**: Nếu sau 3 giây gửi `IN|UID` / `OUT|UID` mà chưa đọc được ký tự `\n` hoàn chỉnh (hoặc quá 32 ký tự), ESP32 **phải `client.stop()` hủy Socket ngay** để gói phản hồi trễ không bị đọc nhầm cho lần quẹt thẻ tiếp theo.

---

## 3. Hợp đồng Giao diện Từ xa Java RMI (`:1099`)

- **RMI Registry Port**: `1099`
- **Tên đăng ký dịch vụ (`rebind` / `lookup`)**: `"ParkingService"`
- **Remote Interface (`Server.ParkingService`)**:
  ```java
  public interface ParkingService extends Remote {
      String processRequest(String action, String cardID) throws RemoteException;
      void updateSlotStatus(boolean slot1, boolean slot2, boolean slot3) throws RemoteException;
      // Mở rộng tương thích ngược cho RMI Client thứ 2 (Trạm Giám sát Desktop JavaFX 21 3D - ClientFX):
      ParkingSnapshot getSnapshot() throws RemoteException;
      void resetParkingState() throws RemoteException;
  }
  ```
  *(Bắt buộc giữ nguyên chữ ký 2 phương thức gốc `processRequest` và `updateSlotStatus`; `ParkingDashboard.java` Java Swing gốc giữ nguyên 100% để khớp Báo cáo `.docx` & Slide `.pptx`, còn `ClientFX.ParkingFXApp` kết nối độc lập như một RMI Client từ xa qua `:1099` và TCP Simulator qua `:8080`).*
- **Cơ chế Đồng bộ Miền găng (`Server.ParkingServiceImpl`)**:
  - `processRequest`, `updateSlotStatus`, `resetCards` đều phải giữ khóa đồng bộ (`synchronized`) trên cùng instance `ParkingServiceImpl` để tuần tự hóa kiểm tra và cập nhật giữa các luồng `RMI TCP Connection`.
  - Điều kiện từ chối vào bãi:
    1. `activeCards.containsKey(uid)` -> Ghi DB `DENY_PASSBACK`, trả TCP `DENY_IN`.
    2. `activeCards.size() >= 3 || firstEmptySlot() == 0` -> Ghi DB `DENY_FULL`, trả TCP `DENY_IN`.
  - Điều kiện từ chối ra bãi:
    1. `!activeCards.containsKey(uid)` -> Ghi DB `DENY_NOT_IN`, trả TCP `DENY_OUT`.
  - **CHÚ Ý BẤT ĐỐI XỨNG CÓ CHỦ ĐÍCH**: Cột `result` trong DB lưu lý do chi tiết (`DENY_PASSBACK`, `DENY_FULL`, `DENY_NOT_IN`), còn chuỗi trả qua RMI/TCP về thiết bị luôn là `DENY_IN` hoặc `DENY_OUT`!

---

## 4. Hợp đồng Cơ sở dữ liệu PostgreSQL (`ltm_parking`)

- **Biến môi trường kết nối**:
  - `LTM_DB_URL` (mặc định: `jdbc:postgresql://127.0.0.1:5432/ltm_parking`)
  - `LTM_DB_USER` (mặc định: `ltm_parking`)
  - `LTM_DB_PASSWORD`
- **Schema 2 bảng (`database/schema.sql`)**:
  1. `active_cards(card_uid text PRIMARY KEY, entered_at timestamptz NOT NULL)`
  2. `parking_logs(id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, card_uid text NOT NULL, action text NOT NULL, result text NOT NULL, recorded_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP)`
     - Ràng buộc `CHECK`: `(action = 'IN' AND result IN ('OPEN_IN', 'DENY_PASSBACK', 'DENY_FULL')) OR (action = 'OUT' AND result IN ('OPEN_OUT', 'DENY_NOT_IN'))`.
- **Quy tắc ACID Transaction (`PostgresManager.recordScan`)**:
  - Thao tác cập nhật `active_cards` (`INSERT` hoặc `DELETE`) và ghi `parking_logs` (`INSERT`) **bắt buộc nằm chung 1 JDBC Transaction (`setAutoCommit(false)` -> `commit()`, lỗi -> `rollback()`)**.
  - RAM (`activeCards` trên `ParkingServiceImpl`) và hiệu ứng mở cổng trên Swing **chỉ được cập nhật SAU KHI `recordScan()` trả về `true`**. Nếu lỗi SQL, trả `ERROR_DB` và giữ nguyên RAM + barie đóng.

---

## 5. Hợp đồng Giao diện Giám sát Trung tâm (`ParkingDashboard.java`)

- Giữ nguyên ứng dụng **Java Swing Dark Mode** nhúng trong `ServerMain` vì Chương 3 Báo cáo và Slide 12–13 đã mô tả chi tiết 5 thành phần của màn hình này.
- Mọi lời gọi cập nhật giao diện từ luồng RMI (`updateUIState`, `triggerGateAnimation`, `addLog`) **bắt buộc bọc trong `SwingUtilities.invokeLater(...)`** để bảo vệ Event Dispatch Thread (EDT).
