---
name: requesting-code-review
description: >-
  Chuẩn hóa quy trình yêu cầu và thực hiện Code Review dựa trên git diff, đối chiếu
  với CONTRACTS.md và tiêu chí nghiệm thu của hạng mục.
---

# Requesting & Performing Code Review (`requesting-code-review`)

Sử dụng khi một phiên thực thi bàn giao kết quả hoặc khi phiên `Cố vấn - Test` tiến hành rà soát mã nguồn độc lập.

## 1. Dành cho Phiên Thực thi (Trước khi báo xong)
Cung cấp tóm tắt gọn gồm 4 mục:
1. **Các tệp đã thay đổi** (`git status -s`).
2. **Cách giải quyết yêu cầu & ca biên** (RMI lock, TCP framing, DB transaction, EDT UI, hoặc SPI/Servo).
3. **Lệnh biên dịch & kiểm thử đã chạy** kèm kết quả thực tế.
4. **Rủi ro / lưu ý còn lại** (nếu có).

## 2. Dành cho Phiên `Cố vấn - Test` (Khi Review độc lập)
1. Chạy `git diff` để đọc từng dòng thay đổi thực sự.
2. Kiểm tra chéo với `docs/CONTRACTS.md` (có sửa nhầm cổng, chữ ký RMI, mã phản hồi `DENY_IN`/`DENY_OUT` hay phá hỏng giao diện Swing gốc không?).
3. Phân loại phát hiện theo mức độ:
   - **CRITICAL (Chặn nghiệm thu)**: Race condition, rò rỉ khóa/kết nối, sai dữ liệu DB, phá hợp đồng giao thức, lỗi biên dịch.
   - **IMPORTANT (Cần sửa)**: Thiếu đóng gói lỗi ca biên, cập nhật Swing ngoài EDT, thiếu test bảo vệ.
   - **MINOR (Gợi ý)**: Đặt tên biến, chú thích tiếng Việt rõ hơn.
