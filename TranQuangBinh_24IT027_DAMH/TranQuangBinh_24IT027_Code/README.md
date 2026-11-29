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
$env:LTM_DB_PASSWORD = Read-Host -MaskInput 'Mật khẩu ltm_parking'
java -cp 'build;lib/*' Server.ServerMain
```

Ở cửa sổ PowerShell thứ hai, chạy Gateway.

```powershell
java -cp 'build;lib/*' Server.TCPGateway
```

Bản nộp kèm pgJDBC 42.7.14 trong `lib/`. Trình điều khiển và giấy phép nằm trong JAR. Khi dùng ESP32 thật, nhập thông tin Wi-Fi và IP LAN của máy Gateway vào `tcp_Client/tcp_Client.ino` trước khi nạp.

## Giao thức và đối chiếu

- Mỗi bản tin kết thúc bằng LF. Gateway nghe cổng `8080`, tra dịch vụ qua Registry `1099`.
- `IN|A1000001` và `OUT|A1000001` trả `OPEN_IN` hoặc `OPEN_OUT` khi được cho phép.
- `STATUS|1|0|0` báo ô thứ nhất đang có xe. Gateway nhận thêm dạng tương thích `STATUS|1,0,0`. Bản tin trạng thái không có phản hồi TCP.
- `ERROR_DB` báo lỗi lưu. Firmware chỉ kích hoạt servo với `OPEN_IN` hoặc `OPEN_OUT`.
- Sau khi kết nối lại, ESP32 đo và báo đủ ba ô trước khi xử lý thẻ. Nếu không nhận được một dòng phản hồi đầy đủ trong 3 giây, ESP32 bỏ kết nối cũ để tránh dùng phản hồi đến muộn cho lần quẹt tiếp theo.

```sql
SELECT card_uid, entered_at FROM active_cards ORDER BY entered_at;
SELECT card_uid, action, result, recorded_at FROM parking_logs ORDER BY id DESC LIMIT 20;
```

Phiên bản này dùng schema mới cho môn Lập trình mạng. Nếu cần giữ lịch sử từ lần chạy MongoDB trước đây, cần thực hiện một đợt xuất và nhập dữ liệu riêng có đối soát.
