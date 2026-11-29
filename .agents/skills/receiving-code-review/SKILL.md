---
name: receiving-code-review
description: >-
  Tiếp nhận phản hồi Code Review một cách khách quan dựa trên bằng chứng kỹ thuật:
  kiểm chứng lại trên mã nguồn và CONTRACTS.md trước khi sửa, không gật đầu sửa mù quáng.
---

# Receiving Code Review (`receiving-code-review`)

Khi nhận được yêu cầu chỉnh sửa từ phiên `Cố vấn - Test` hoặc người dùng:

1. **Đọc kỹ & Đối chiếu Bằng chứng**:
   - Đọc dòng code được chỉ ra và đối chiếu trực tiếp với `docs/CONTRACTS.md`.
   - Nếu góp ý phát hiện lỗi thật: sửa triệt để ngay tại gốc và bổ sung test kiểm chứng.
   - Nếu góp ý mâu thuẫn với Hợp đồng bất biến (ví dụ yêu cầu đổi `DENY_IN` trên TCP thành `DENY_FULL` sẽ làm hỏng firmware/báo cáo): nêu rõ bằng chứng trong `docs/CONTRACTS.md` để xác nhận lại thay vì sửa mù quáng.
2. **Sửa Tuần tự & Chạy lại Toàn bộ Kiểm thử**:
   - Sau khi sửa xong tất cả mục `CRITICAL` và `IMPORTANT`, chạy lại lệnh `javac` và bộ kiểm thử để đảm bảo không sinh lỗi mới.
