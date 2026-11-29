---
name: systematic-debugging
description: >-
  Quy trình gỡ lỗi có hệ thống theo gốc rễ qua 4 pha (Tái hiện -> Khoanh vùng tầng
  ESP32/TCP/RMI/DB -> Giả thuyết đơn lẻ -> Khóa lỗi bằng test). Cấm đoán mò hoặc
  sửa thử nhiều chỗ cùng lúc.
---

# Systematic Debugging (`systematic-debugging`)

Khi gặp lỗi (treo đọc thẻ SPI, sụt áp Servo, kẹt Socket, sai lệch số chỗ trống giữa RAM/DB/Cảm biến, hay lỗi kết nối RMI/JDBC), tuyệt đối **không sửa mò**. Thực hiện đúng 4 pha:

## Pha 1: Quan sát Bằng chứng & Tái hiện Lỗi
- Đọc nguyên văn stack trace, Serial Monitor ESP32, log của `TCPGateway` (:8080), log của `ServerMain` (:1099) và dữ liệu thật trong bảng `active_cards` / `parking_logs`.
- Tái hiện lại lỗi một cách nhất quán (bằng lệnh TCP đơn lẻ hoặc test script).

## Pha 2: Khoanh vùng Biên Tầng (3-Tier Isolation)
Xác định chính xác lỗi nằm ở tầng nào trước khi chạm vào code:
1. **Tầng Biên (ESP32)**: Điện áp 5V `LM2596` có sụt khi quay Servo? Chân `RST` của 2 RC522 (`22` và `27`) đã nhả `PCD_StopCrypto1()` chưa? Cảm biến `HC-SR04` đang đo ra bao nhiêu cm (có đang gửi `STATUS|1|1|1` làm `firstEmptySlot() == 0` không)?
2. **Tầng Trung gian (`TCPGateway :8080`)**: Gói tin có kết thúc bằng `\n` không? UID có khớp `[0-9A-Fa-f]{8,20}` không?
3. **Tầng Lõi (`ParkingServiceImpl :1099` & PostgreSQL `:5432`)**: Thứ tự giữ khóa `synchronized`, trạng thái `activeCards` trong RAM so với bảng `active_cards` trong DB.

## Pha 3: Kiểm chứng Từng Giả thuyết Đơn lẻ
- Mỗi lần chỉ thay đổi **1 biến số** để chứng minh giả thuyết đúng hay sai. Nếu sai, hoàn tác ngay trước khi thử giả thuyết khác.

## Pha 4: Sửa Gốc rễ & Chốt Test Chống Tái phát
- Giải quyết nguyên nhân gốc rễ (không che giấu exception rỗng).
- Bổ sung ca kiểm thử xác nhận lỗi đã triệt tiêu hoàn toàn.
