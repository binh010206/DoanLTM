# Final Project Lập trình mạng với PostgreSQL

ESP32 gửi thông điệp bằng TCP đến Gateway. Gateway gọi dịch vụ Java RMI. Tiến trình RMI lưu trạng thái và nhật ký vào PostgreSQL rồi cập nhật Swing Dashboard.

## Khởi chạy trên Windows

Yêu cầu JDK 17 trở lên, PostgreSQL đang chạy và `psql` truy cập được. Nếu `psql` chưa nằm trong `PATH`, dùng đường dẫn `bin\psql.exe` trong thư mục cài PostgreSQL.

Mở `psql` bằng tài khoản quản trị PostgreSQL. Tạo tài khoản và cơ sở dữ liệu riêng một lần. Lệnh `\password` yêu cầu nhập mật khẩu hai lần.

```sql
CREATE ROLE ltm_parking LOGIN;
\password ltm_parking
CREATE DATABASE ltm_parking OWNER ltm_parking;
```

Mở PowerShell tại thư mục dự án. Nhập cùng mật khẩu khi các lệnh yêu cầu.

```powershell
psql -h 127.0.0.1 -U ltm_parking -d ltm_parking -v ON_ERROR_STOP=1 -f database/schema.sql
javac --release 17 -encoding UTF-8 -d build (Get-ChildItem -LiteralPath Server -Filter '*.java').FullName
$env:LTM_DB_URL = 'jdbc:postgresql://127.0.0.1:5432/ltm_parking'
$env:LTM_DB_USER = 'ltm_parking'
$env:LTM_DB_PASSWORD = (New-Object System.Net.NetworkCredential('', (Read-Host -AsSecureString 'Mật khẩu ltm_parking'))).Password
java -cp 'build;lib/*' Server.ServerMain
```

Ở cửa sổ PowerShell thứ hai, chạy Gateway.

```powershell
java -cp 'build;lib/*' Server.TCPGateway
```

Bản nộp kèm pgJDBC 42.7.14 trong `lib/`. Trình điều khiển và giấy phép nằm trong JAR. Khi dùng ESP32 thật, nhập thông tin Wi-Fi và IP LAN của máy Gateway vào `tcp_Client/tcp_Client.ino` trước khi nạp.

## Giao thức và đối chiếu

- Mỗi bản tin kết thúc bằng LF. Gateway nghe cổng `8080`, tra dịch vụ qua Registry `1099`. Gateway tự tái ghép bản tin bị chia nhiều mảnh TCP; nếu một dòng vượt quá `128` ký tự trước khi gặp LF, Gateway trả `INVALID_FORMAT` và đóng kết nối đó.
- `IN|A1000001` và `OUT|A1000001` trả `OPEN_IN` hoặc `OPEN_OUT` khi được cho phép.
- `STATUS|1|0|0` báo ô thứ nhất đang có xe. Gateway nhận thêm dạng tương thích `STATUS|1,0,0`. Bản tin trạng thái không có phản hồi TCP.
- `ERROR_DB` báo lỗi lưu. Firmware chỉ kích hoạt servo với `OPEN_IN` hoặc `OPEN_OUT`.
- Sau khi kết nối lại, ESP32 đo và báo đủ ba ô trước khi xử lý thẻ. Nếu không nhận được một dòng phản hồi đầy đủ trong 3 giây, ESP32 bỏ kết nối cũ để tránh dùng phản hồi đến muộn cho lần quẹt tiếp theo.

```sql
SELECT card_uid, entered_at FROM active_cards ORDER BY entered_at;
SELECT card_uid, action, result, recorded_at FROM parking_logs ORDER BY id DESC LIMIT 20;
```

## Kiểm thử tích hợp và tranh chấp đa luồng (`TC01`–`TC16`)

Đảm bảo hai cổng `1099` và `8080` đang trống trước khi chạy. Bộ kiểm thử `test/ParkingIntegrationTest.java` tự động khởi chạy `Server.ServerMain` (chế độ headless) và `Server.TCPGateway`, thực thi tuần tự 16 phép kiểm tra, sau đó tự động dừng tiến trình và khôi phục trạng thái bảng PostgreSQL ban đầu. Mã thoát khác `0` nếu có bất kỳ ca nào thất bại.

| Nhóm | Ca kiểm thử | Nội dung |
| :--- | :--- | :--- |
| Giao thức, vào/ra | `TC01`–`TC05` | Dòng rỗng và `INVALID_FORMAT`, `OPEN_IN` với UID chữ thường, anti-passback `DENY_PASSBACK`, ra khi chưa vào `DENY_NOT_IN`, `OPEN_OUT` |
| Cảm biến `STATUS` | `TC06`–`TC07` | `STATUS` không sinh phản hồi làm lệch luồng đọc, cảm biến báo đầy `1\|1\|1` chặn bằng `DENY_FULL` |
| Tranh chấp đa luồng | `TC08`–`TC10` | Đưa bãi lên 2/3, 2 cổng tranh suất thứ 3 và 10 cổng bắn đồng thời bằng `CountDownLatch` |
| Crash Recovery | `TC11`–`TC12` | Khởi động lại `ServerMain` và `TCPGateway`, trạng thái nạp lại từ PostgreSQL |
| ACID Rollback | `TC13`–`TC14` | Lỗi ghi `parking_logs` trả `ERROR_DB`, `active_cards` được rollback, RAM không bị ghi bẩn |
| Đóng khung luồng byte | `TC15`–`TC16` | Tái ghép bản tin bị chia 3 mảnh TCP, khung 4096 ký tự không có `\n` bị chặn bởi `MAX_LINE_LENGTH = 128` |

```powershell
$env:LTM_DB_URL = 'jdbc:postgresql://127.0.0.1:5432/ltm_parking'
$env:LTM_DB_USER = 'ltm_parking'
if (-not $env:LTM_DB_PASSWORD) {
    $env:LTM_DB_PASSWORD = [Environment]::GetEnvironmentVariable('LTM_DB_PASSWORD', 'User')
}
if (-not $env:LTM_DB_PASSWORD) {
    $env:LTM_DB_PASSWORD = (New-Object System.Net.NetworkCredential('', (Read-Host -AsSecureString 'Mật khẩu ltm_parking'))).Password
}
javac --release 17 -encoding UTF-8 -cp "lib/*" -d build (Get-ChildItem -LiteralPath Server, test -Filter '*.java').FullName
java -cp "build;lib/*" ParkingIntegrationTest
```

## Trạm giám sát & mô phỏng 3D bằng JavaFX 21 (`ClientFX`)

Ngoài giao diện Java Swing nhúng sẵn trong `ServerMain`, dự án đóng gói kèm OpenJFX 21 trong `lib/javafx/` và ứng dụng Desktop thuần JavaFX 3D `ClientFX.ParkingFXApp` (kết nối như một nút `RMI Client` độc lập vào `:1099` và bắn mô phỏng đa cổng `CountDownLatch` qua `TCPGateway:8080`, hỗ trợ xoay 360°, chuyển giao diện Sáng/Tối):

```powershell
javac --release 17 -encoding UTF-8 --module-path "lib/javafx" --add-modules javafx.controls,javafx.graphics,javafx.fxml -cp "lib/*" -d build (Get-ChildItem -LiteralPath Server, ClientFX, test -Filter '*.java').FullName
Copy-Item "ClientFX\parking-fx.css" "build\ClientFX\parking-fx.css" -Force

# Khởi chạy RMI Server (chế độ headless nếu chỉ muốn hiển thị cửa sổ JavaFX 3D), TCPGateway và JavaFX 3D Client:
java "-Djava.awt.headless=true" -cp "build;lib/*" Server.ServerMain
java -cp "build;lib/*" Server.TCPGateway
java --module-path "lib/javafx" --add-modules javafx.controls,javafx.graphics,javafx.fxml -cp "build;lib/*" ClientFX.ParkingFXApp
```

Phiên bản này dùng schema mới cho môn Lập trình mạng. Nếu cần giữ lịch sử từ lần chạy MongoDB trước đây, cần thực hiện một đợt xuất và nhập dữ liệu riêng có đối soát.
