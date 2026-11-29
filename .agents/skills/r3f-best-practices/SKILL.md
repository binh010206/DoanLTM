---
name: r3f-best-practices
description: >-
  Chuẩn kiến trúc và tối ưu hiệu năng React Three Fiber v9 (React 19 + Three.js)
  cho giai đoạn mở rộng Mô hình Sa bàn 3D Digital Twin (3 ô đỗ, 2 cổng IN/OUT,
  trình diễn trực quan tranh chấp RMI) sau khi hoàn tất đề cương.
---

# React Three Fiber v9 Best Practices (`r3f-best-practices`)

> **CHỈ KÍCH HOẠT Ở GIAI ĐOẠN MỞ RỘNG SAU KHI CHỐT ĐỀ CƯƠNG**. Không dùng để thay thế `ParkingDashboard.java` (Java Swing gốc bắt buộc giữ nguyên).

## 1. Kiến trúc Tích hợp Đúng Chuẩn Hệ Phân Tán Java RMI
- Giao diện Web 3D phải nhận dữ liệu thông qua một **RMI Client Bridge nhẹ** (kết nối vào `RMI Registry :1099` tra cứu `ParkingService`), chứng minh 1 RMI Server phục vụ đồng thời nhiều nút khách (`TCPGateway`, `Swing Monitor`, và `3D Twin Client`).
- Dựng đúng tỷ lệ sa bàn thật của nhóm: **3 ô đỗ (`Ô 1`, `Ô 2`, `Ô 3`)**, **1 Cổng VÀO (Servo + RFID #1)**, **1 Cổng RA (Servo + RFID #2)**, kèm bảng điều khiển **"Mô phỏng Đa cổng Tranh suất cuối"** (hiển thị trực quan 2 xe cùng tiến vào khi còn 1 chỗ: 1 xe được mở cổng xanh, 1 xe bị chặn đỏ `DENY_IN`).

## 2. Quy tắc Hiệu năng WebGL / React 19 + R3F v9
- **Tương thích phiên bản**: React 19 bắt buộc đi cùng `@react-three/fiber@^9` (không cài bản v8). Khi cần tra cứu API mới của `@react-three/drei`, dùng công cụ MCP `context7`.
- **Cấm `setState` trong `useFrame`**: Mọi chuyển động mượt (nâng hạ thanh chắn barie `0° -> 90°`, xe di chuyển vào ô) phải nội suy trực tiếp trên `ref.current.rotation` / `ref.current.position` theo `delta` bên trong `useFrame`.
- **Cô lập Re-render**: Tách riêng `<Canvas>` khỏi bảng log và các nút bấm điều khiển để mỗi bản tin log mới không làm re-render toàn bộ cảnh 3D.
- **An toàn khi Bảo vệ trên Laptop**: Luôn bọc `<Canvas>` bằng `ErrorBoundary` có chế độ lùi an toàn (Fallback) nếu GPU máy trình chiếu yếu, và dùng hình khối học nhẹ (Low-poly primitives) trước khi gắn mô hình `.glb`.
