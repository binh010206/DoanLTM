---
name: writing-plans
description: >-
  Lập kế hoạch triển khai kỹ thuật rõ ràng theo từng bước nhỏ, khóa phạm vi tệp,
  liệt kê ca biên và lệnh kiểm chứng trước khi chạm vào mã nguồn. Sử dụng khi bắt
  đầu một tính năng mới, tái cấu trúc hoặc thiết kế bộ kiểm thử.
---

# Writing Technical Plans (`writing-plans`)

Trước khi viết hoặc sửa mã nguồn cho hạng mục có từ 2 bước trở lên, hãy lập kế hoạch ngắn gọn, chính xác theo cấu trúc sau:

## 1. Đối chiếu Hợp đồng & Hiện trạng
- Đọc `docs/CONTRACTS.md` và `docs/PROJECT_STATE.md`.
- Xác nhận các ràng buộc bất biến không được phép phá vỡ (cổng `8080`/`1099`, chữ ký `ParkingService`, mã phản hồi TCP, schema PostgreSQL `ltm_parking`, giới hạn sa bàn 3 ô - 3 thẻ - 1 IN - 1 OUT).

## 2. Khóa Phạm vi Tệp (File Ownership Boundary)
- **Tệp tạo mới / chỉnh sửa**: Liệt kê đường dẫn chính xác.
- **Tệp cấm chạm vào**: Nêu rõ các tệp thuộc phiên khác để tránh xung đột sửa đè.

## 3. Chia Bước Thực thi Nhỏ & Có thể Kiểm chứng
Mỗi bước trong kế hoạch phải gồm:
1. **Hành động cụ thể**: Thay đổi lớp/hàm nào, cấu trúc dữ liệu nào.
2. **Ca biên cần xử lý**: Ví dụ 2 luồng tới cùng mili-giây, mất kết nối TCP giữa chừng, DB rollback, dòng rỗng hoặc UID sai định dạng.
3. **Lệnh xác minh**: Lệnh biên dịch `javac`, lệnh chạy test Java hoặc câu truy vấn `psql` kèm kết quả kỳ vọng rõ ràng.
