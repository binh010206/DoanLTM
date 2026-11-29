---
name: verification-before-completion
description: >-
  Bắt buộc kiểm chứng thực tế bằng lệnh biên dịch, chạy kiểm thử và đối soát cơ sở
  dữ liệu trước khi báo cáo hoàn thành bất kỳ công việc nào. Không bao giờ tuyên bố
  xong chỉ dựa trên suy đoán đọc code.
---

# Verification Before Completion (`verification-before-completion`)

**Quy tắc sắt**: Không bao giờ nói *"đã chạy tốt"*, *"đã sửa xong"* hay *"đạt yêu cầu"* nếu trong lượt làm việc hiện tại bạn chưa trực tiếp chạy lệnh kiểm chứng và đọc đầu ra thành công.

## Các Bước Kiểm chứng Bắt buộc trước khi Bàn giao

1. **Biên dịch sạch sẽ (với mã Java)**:
   - Chạy `javac --release 17 -encoding UTF-8 -cp ".;lib/*" -d build ...` và xác nhận `exit code = 0`, không lỗi cú pháp hay kiểu dữ liệu.
2. **Chạy Kiểm thử Thực tế**:
   - Chạy bộ kiểm thử tự động liên quan (bao gồm kiểm thử luồng đơn và kiểm thử tranh chấp đồng thời nếu sửa vào `Server/`).
3. **Đối soát Dữ liệu Bền vững (khi có liên quan DB)**:
   - Dùng `"C:\Program Files\PostgreSQL\18\bin\psql.exe"` kiểm tra thực tế bảng `active_cards` và `parking_logs` đảm bảo không có bản ghi mồ côi hoặc vi phạm ràng buộc.
4. **Kiểm tra Trạng thái Git & Giải phóng Tiến trình**:
   - Chạy `git status` và `git diff --stat` để chắc chắn không để sót tệp rác hay sửa nhầm tệp ngoài phạm vi.
   - Đóng các tiến trình test tạm thời giữ cổng `8080` / `1099` (trừ khi người dùng yêu cầu bật sẵn để demo).
