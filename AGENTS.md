# AGENTS.md — Hướng dẫn Điều phối Agent cho Đồ án Lập trình mạng

Tệp này liên kết đồng bộ với `GEMINI.md`, `docs/CONTRACTS.md` và `docs/PROJECT_STATE.md`.

## Quy trình làm việc chuẩn dự án công ty (6 bước)
1. **Kiểm kê hiện trạng (`Cố vấn - Test`)**: Đọc `GEMINI.md`, `docs/PROJECT_STATE.md`, `docs/CONTRACTS.md` và chạy `git status`.
2. **Chốt Micro-Spec (`Cố vấn - Test`)**: Xác định rõ đầu vào/đầu ra, luồng đồng thời RMI/TCP, ca biên và tiêu chí ĐẠT.
3. **Giao việc khóa phạm vi tệp (`Cố vấn - Test` -> Phiên thực thi)**: Chỉ định đúng 1 phiên sở hữu (`[RMI & Core]`, `[Edge IoT]`, `[UI & Sim]`, hoặc `[QA & Docs]`), liệt kê rõ tệp được sửa và tệp cấm đụng.
4. **Thực thi & Tự kiểm chứng (Phiên thực thi)**: Áp dụng `test-driven-development` / `systematic-debugging`, tự biên dịch `javac --release 17 -encoding UTF-8` và chạy kiểm thử trước khi báo xong.
5. **Code Review & QA Độc lập (`Cố vấn - Test`)**: Đọc `git diff`, đối chiếu `docs/CONTRACTS.md`, tự chạy lại bộ test tích hợp & tranh chấp đa luồng.
6. **Sign-off & Cập nhật Trạng thái**: Xuất bảng `ĐẠT / CẦN SỬA / BỊ CHẶN`. Khi `ĐẠT`, cập nhật vào `docs/PROJECT_STATE.md`.

## Tài liệu bắt buộc tham chiếu
- Quy tắc tổng thể & Môi trường máy: `./GEMINI.md`
- Hợp đồng giao thức TCP / RMI / PostgreSQL / Phần cứng 3 ô - 3 thẻ - 2 cổng: `./docs/CONTRACTS.md`
- Tiến độ hiện tại giữa các phiên: `./docs/PROJECT_STATE.md`
- Kỹ năng chuyên biệt trong `.agents/skills/`: `ltm-advisor-qa`, `writing-plans`, `test-driven-development`, `systematic-debugging`, `requesting-code-review`, `receiving-code-review`, `verification-before-completion`, `r3f-best-practices`, `frontend-design`.
