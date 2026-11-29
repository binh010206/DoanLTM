---
name: test-driven-development
description: >-
  Phát triển hướng kiểm thử (TDD: Red -> Green -> Refactor). Áp dụng bắt buộc khi
  viết thuật toán đồng bộ RMI, xử lý tranh chấp đa luồng TCP Socket, ràng buộc
  giao dịch PostgreSQL hoặc ca biên giao thức.
---

# Test-Driven Development (`test-driven-development`)

Luôn viết ca kiểm thử tự động chứng minh hành vi mong đợi **trước** hoặc song hành ngay khi sửa logic cốt lõi.

## Chu trình Bắt buộc: RED -> GREEN -> REFACTOR

1. **RED (Viết Test tái hiện yêu cầu / ca biên trước)**:
   - Với bài toán **Tranh chấp tài nguyên (Race Condition)**: Dùng `ExecutorService` kết hợp `CountDownLatch(1)` (cò súng xuất phát đồng loạt) để ép 2..N luồng TCP/RMI chạm vào `processRequest("IN", uid)` tại cùng một thời điểm khi bãi chỉ còn 1 chỗ trống.
   - Với bài toán **ACID Rollback**: Tái hiện lỗi ghi `parking_logs` (hoặc truyền mock/fault injection) và khẳng định kết quả trả về là `ERROR_DB`, bảng `active_cards` không phát sinh bản ghi mồ côi.
   - Chạy test để xác nhận test thực sự kiểm tra đúng điều kiện (không viết test luôn pass giả tạo).

2. **GREEN (Viết code tối giản, chuẩn xác để vượt qua Test)**:
   - Giữ miền găng (`synchronized`) gọn, rõ ràng, chỉ cập nhật trạng thái bộ nhớ RAM sau khi `db.recordScan(...)` đã `commit()` thành công.

3. **REFACTOR (Làm sạch nhưng giữ nguyên 100% Test xanh)**:
   - Đóng sạch tài nguyên (`try-with-resources` cho `Socket`, `Connection`, `PreparedStatement`, `ResultSet`).
   - Chạy lại toàn bộ bộ test tích hợp để chắc chắn không gây hồi quy.
