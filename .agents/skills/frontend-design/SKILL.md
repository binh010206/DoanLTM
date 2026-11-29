---
name: frontend-design
description: >-
  Nguyên tắc thiết kế giao diện giám sát trực quan, phân cấp thị giác rõ ràng và
  dễ trình diễn trước hội đồng (áp dụng cho cả cải tiến hiển thị Swing/Simulator
  lẫn giao diện Web 3D Digital Twin ở giai đoạn mở rộng).
---

# Frontend & Visualization Design (`frontend-design`)

Khi thiết kế hoặc tinh chỉnh giao diện giám sát và công cụ mô phỏng trình diễn cho hội đồng:

1. **Ưu tiên Độ rõ ràng khi Thuyết trình (Presentation Clarity)**:
   - Bố cục gọn trong một khung nhìn màn hình Laptop (`1366x768` đến `1920x1080`) không phải cuộn dọc để tìm trạng thái cổng hay số chỗ trống.
   - Tương phản màu sắc ngữ nghĩa nhất quán với `ParkingDashboard.java`:
     - **Xanh lục (`#10B981`)**: Ô trống / Lệnh `OPEN_IN`.
     - **Xanh dương (`#38BDF8`)**: Thẻ đang gửi logic / Lệnh `OPEN_OUT`.
     - **Đỏ (`#EF4444`)**: Ô đã có xe vật lý / Lệnh từ chối `DENY_IN`, `DENY_OUT`, `ERROR_DB`.
     - **Vàng hổ phách (`#F59E0B`)**: Sự kiện hệ thống / Cảnh báo tranh chấp đồng thời.
2. **Hiển thị Rõ 2 Trạng thái Song hành của Hệ phân tán**:
   - Luôn cho người xem phân biệt tức thì **Trạng thái Logic trên RMI (`activeCards`: 0..3)** và **Trạng thái Vật lý từ Cảm biến (`physicalSlots`: 0..3)** — đây là điểm mấu chốt giải thích vì sao xe vừa qua cổng chưa kịp vào ô mà cổng khác xin vào vẫn bị chặn chính xác.
3. **Bảo toàn Giao diện Gốc trong Báo cáo**:
   - Với `Server/ParkingDashboard.java`, giữ nguyên cấu trúc 5 khu vực đã mô tả trong Báo cáo `.docx` Chương 3 và Slide 12–13, trừ khi người dùng chủ động yêu cầu nâng cấp.
