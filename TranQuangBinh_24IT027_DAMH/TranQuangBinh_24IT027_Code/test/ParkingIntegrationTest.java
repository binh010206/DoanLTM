import Server.ParkingService;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.rmi.NotBoundException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Bộ Kiểm thử Tích hợp & Tranh chấp Đa luồng Tự động (TC01 - TC16).
 * Đối chiếu các kịch bản mục 3.3.2 của Báo cáo và docs/CONTRACTS.md:
 * - Kịch bản 1 (TC01-TC05): Giao thức TCP, vào/ra hợp lệ, Anti-passback, ra khi chưa vào.
 * - Kịch bản 2 (TC06-TC07): Đồng bộ cảm biến STATUS không lệch luồng & chặn đầy vật lý.
 * - Kịch bản 3 (TC08-TC10): Đưa bãi lên 2/3 & tranh chấp đa luồng (2 cổng, Burst 10 cổng) bằng CountDownLatch.
 * - Kịch bản 4 (TC11-TC12): Crash Recovery sau khi dừng/khởi động lại ServerMain & TCPGateway.
 * - Kịch bản 5 (TC13-TC14): Giao dịch ACID Rollback ERROR_DB & tự phục hồi bảo toàn RAM.
 * - Kịch bản 6 (TC15-TC16): Đóng khung bản tin trên luồng byte TCP (phân mảnh & khung quá khổ 128 ký tự).
 */
public final class ParkingIntegrationTest {
    private static final String HOST = "127.0.0.1";
    private static final int RMI_PORT = 1099;
    private static final int TCP_PORT = 8080;
    private static final int STARTUP_TIMEOUT_MS = 15_000;
    private static final int SOCKET_TIMEOUT_MS = 5_000;
    private static final int TOTAL_CASES = 16;
    private static final int FRAGMENT_GAP_MS = 25;
    private static final int OVERSIZED_FRAME_LENGTH = 4096;

    private static final String DB_URL = System.getenv().getOrDefault(
            "LTM_DB_URL", "jdbc:postgresql://127.0.0.1:5432/ltm_parking");
    private static final String DB_USER = System.getenv().getOrDefault(
            "LTM_DB_USER", "ltm_parking");
    private static final String DB_PASSWORD = System.getenv().getOrDefault(
            "LTM_DB_PASSWORD", "");

    private static volatile Process serverProcess;
    private static volatile Process gatewayProcess;
    private static final Deque<String> serverProcessLogs = new ArrayDeque<>();
    private static final Deque<String> gatewayProcessLogs = new ArrayDeque<>();

    private record ActiveCardBackup(String cardUid, OffsetDateTime enteredAt) {}

    private record ParkingLogBackup(String cardUid, String action, String result, OffsetDateTime recordedAt) {}

    private record LogEntry(long id, String cardUid, String action, String result) {}

    private record RaceShotResult(String uid, String tcpReply) {}

    @FunctionalInterface
    private interface TestStep {
        String execute() throws Exception;
    }

    private static int passedCount = 0;
    private static int failedCount = 0;

    // Biến chia sẻ giữa các bước kiểm thử tuần tự
    private static String tc09WinnerUid;

    public static void main(String[] args) throws Exception {
        System.setOut(new PrintStream(System.out, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(System.err, true, StandardCharsets.UTF_8));

        System.out.println("================================================================================");
        System.out.println(" BỘ KIỂM THỬ TÍCH HỢP & TRANH CHẤP ĐA LUỒNG — BÃI ĐỖ XE PHÂN TÁN (TC01 - TC16)");
        System.out.println("================================================================================");
        System.out.println(" - Bắt đầu  : " + OffsetDateTime.now().withNano(0));
        System.out.println(" - JDBC URL : " + DB_URL);
        System.out.println(" - DB User  : " + DB_USER);
        System.out.println(" - RMI / TCP: " + HOST + ":" + RMI_PORT + " / " + HOST + ":" + TCP_PORT);
        System.out.println("--------------------------------------------------------------------------------");

        if (DB_PASSWORD.isEmpty()) {
            System.err.println("[LỖI CẤU HÌNH] Biến môi trường LTM_DB_PASSWORD đang trống.");
            System.err.println("Hãy gán $env:LTM_DB_PASSWORD trước khi chạy ParkingIntegrationTest.");
            System.exit(1);
        }

        Runtime.getRuntime().addShutdownHook(new Thread(
                ParkingIntegrationTest::stopAllProcessesQuietly, "ltm-test-shutdown-hook"));

        ensurePortFreeBeforeStart(RMI_PORT, "RMI Registry (ServerMain)");
        ensurePortFreeBeforeStart(TCP_PORT, "TCP Gateway (TCPGateway)");

        List<ActiveCardBackup> backupCards = new ArrayList<>();
        List<ParkingLogBackup> backupLogs = new ArrayList<>();
        boolean snapshotTaken = false;
        long suiteStartMs = System.currentTimeMillis();

        try {
            // 1. Đảm bảo tên bảng chuẩn, sao lưu trạng thái hiện có và dọn sạch trước khi test
            restoreParkingLogsTableNameIfNeeded();
            backupDatabaseState(backupCards, backupLogs);
            snapshotTaken = true;
            clearDatabaseTables();

            // 2. Khởi chạy ServerMain (headless) và TCPGateway
            startCluster();

            // -----------------------------------------------------------------
            // KỊCH BẢN 1: GIAO THỨC TCP, VÀO/RA CƠ BẢN & ANTI-PASSBACK (TC01-TC05)
            // -----------------------------------------------------------------
            runCase("TC01", "Lọc dòng rỗng & bắt lỗi sai cú pháp trên cùng Socket", () -> {
                try (Socket socket = openSocket()) {
                    var out = new PrintWriter(
                            new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                    var in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                    out.print("\nHELLO\nIN|XYZ\nPING|A1000001\n");
                    out.flush();
                    socket.shutdownOutput();

                    List<String> replies = new ArrayList<>();
                    for (String line; (line = in.readLine()) != null; ) {
                        replies.add(line);
                    }
                    assertEquals(List.of("INVALID_FORMAT", "INVALID_FORMAT", "INVALID_FORMAT"), replies,
                            "Dòng rỗng không được trả lời, 3 gói sai cú pháp phải trả đúng 3 dòng INVALID_FORMAT");
                }
                assertEquals(0, countActiveCards(), "active_cards phải bằng 0 sau TC01");
                assertEquals(0, countParkingLogs(), "parking_logs phải bằng 0 sau TC01");
                return "4 dòng gửi (1 rỗng + 3 lỗi) -> nhận đúng 3 dòng INVALID_FORMAT, DB = 0 bản ghi";
            });

            runCase("TC02", "Xe vào hợp lệ & chuẩn hóa UID chữ hoa (IN|a1000001)", () -> {
                String reply = sendCommand("IN|a1000001");
                assertEquals("OPEN_IN", reply, "Phản hồi TCP cho IN|a1000001");
                Set<String> active = fetchActiveCardUids();
                assertEquals(Set.of("A1000001"), active, "active_cards phải lưu UID chữ hoa A1000001");
                LogEntry latest = fetchLatestLog();
                assertLogMatches(latest, "A1000001", "IN", "OPEN_IN");
                return "TCP=OPEN_IN, active_cards=[A1000001], parking_logs=(A1000001, IN, OPEN_IN)";
            });

            runCase("TC03", "Chống quay vòng thẻ Anti-passback (gửi lặp IN|A1000001)", () -> {
                String reply = sendCommand("IN|A1000001");
                assertEquals("DENY_IN", reply, "Phản hồi TCP khi thẻ đang ở trong bãi");
                assertEquals(1, countActiveCards(), "active_cards phải giữ nguyên bằng 1");
                LogEntry latest = fetchLatestLog();
                assertLogMatches(latest, "A1000001", "IN", "DENY_PASSBACK");
                return "TCP=DENY_IN, active_cards=1, parking_logs ghi DENY_PASSBACK";
            });

            runCase("TC04", "Chặn xe ra khi chưa vào bãi (OUT|B2000002)", () -> {
                String reply = sendCommand("OUT|B2000002");
                assertEquals("DENY_OUT", reply, "Phản hồi TCP khi thẻ chưa từng vào bãi");
                assertEquals(1, countActiveCards(), "active_cards vẫn bằng 1");
                LogEntry latest = fetchLatestLog();
                assertLogMatches(latest, "B2000002", "OUT", "DENY_NOT_IN");
                return "TCP=DENY_OUT, active_cards=1, parking_logs ghi DENY_NOT_IN";
            });

            runCase("TC05", "Xe ra hợp lệ & giải phóng thẻ (OUT|A1000001)", () -> {
                String reply = sendCommand("OUT|A1000001");
                assertEquals("OPEN_OUT", reply, "Phản hồi TCP khi xe hợp lệ ra bãi");
                assertEquals(0, countActiveCards(), "active_cards phải giảm về 0");
                LogEntry latest = fetchLatestLog();
                assertLogMatches(latest, "A1000001", "OUT", "OPEN_OUT");
                return "TCP=OPEN_OUT, active_cards=0, parking_logs ghi OPEN_OUT";
            });

            // -----------------------------------------------------------------
            // KỊCH BẢN 2: ĐỒNG BỘ CẢM BIẾN STATUS & CHẶN ĐẦY VẬT LÝ (TC06-TC07)
            // -----------------------------------------------------------------
            runCase("TC06", "Gói STATUS không sinh phản hồi làm lệch luồng đọc Socket", () -> {
                try (Socket socket = openSocket()) {
                    var out = new PrintWriter(
                            new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                    var in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                    out.print("STATUS|1|0|0\n");
                    out.print("STATUS|0,1,0\n");
                    out.print("IN|A1000001\n");
                    out.flush();
                    socket.shutdownOutput();

                    String firstReply = in.readLine();
                    String extraReply = in.readLine();
                    assertEquals("OPEN_IN", firstReply,
                            "Dòng phản hồi đầu tiên ngay sau 2 gói STATUS phải là OPEN_IN");
                    assertTrue(extraReply == null,
                            "Không được có dòng phản hồi dư thừa nào khác trên Socket, nhưng nhận: " + extraReply);
                }
                assertEquals(Set.of("A1000001"), fetchActiveCardUids(), "active_cards phải có A1000001");
                return "Gửi STATUS|1|0|0 + STATUS|0,1,0 + IN|A1000001 -> dòng đọc đầu tiên là OPEN_IN";
            });

            runCase("TC07", "Cảm biến siêu âm báo đầy vật lý 3/3 ô chặn xe mới (DENY_FULL)", () -> {
                assertEquals(1, countActiveCards(), "Điều kiện đầu TC07: đang có đúng 1 thẻ logic");
                String reply;
                try (Socket socket = openSocket()) {
                    var out = new PrintWriter(
                            new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
                    var in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                    out.print("STATUS|1|1|1\n");
                    out.print("IN|A1000002\n");
                    out.flush();
                    reply = in.readLine();

                    // Khôi phục lại cảm biến còn chỗ trống ngay trên cùng kết nối tuần tự và chờ EOF
                    out.print("STATUS|1|0|0\n");
                    out.flush();
                    socket.shutdownOutput();
                    String trailing = in.readLine();
                    assertTrue(trailing == null, "STATUS|1|0|0 không được trả phản hồi: " + trailing);
                }
                assertEquals("DENY_IN", reply, "Cảm biến báo 1|1|1 phải từ chối lượt vào bằng DENY_IN");
                assertEquals(1, countActiveCards(), "active_cards vẫn chỉ có 1 thẻ");
                LogEntry latest = fetchLatestLog();
                assertLogMatches(latest, "A1000002", "IN", "DENY_FULL");
                return "STATUS|1|1|1 chặn IN|A1000002 -> TCP=DENY_IN, DB=DENY_FULL; đã trả lại STATUS|1|0|0";
            });

            // -----------------------------------------------------------------
            // KỊCH BẢN 3: TRANH CHẤP ĐA LUỒNG CẬN BIÊN BẰNG COUNTDOWNLATCH (TC08-TC10)
            // -----------------------------------------------------------------
            runCase("TC08", "Đưa bãi lên trạng thái cận biên 2/3 xe (IN|A1000002)", () -> {
                String reply = sendCommand("IN|A1000002");
                assertEquals("OPEN_IN", reply, "Khi cảm biến 1|0|0, IN|A1000002 phải được phép OPEN_IN");
                Set<String> active = fetchActiveCardUids();
                assertEquals(Set.of("A1000001", "A1000002"), active, "active_cards phải có đúng 2 thẻ");
                return "TCP=OPEN_IN, active_cards=2/3 [A1000001, A1000002] (còn đúng 1 suất cuối)";
            });

            runCase("TC09", "Race Condition: 2 cổng TCP tranh đồng thời suất thứ 3 (CountDownLatch)", () -> {
                long logIdBefore = fetchMaxLogId();
                List<RaceShotResult> results = fireConcurrentEntries(List.of("A1000003", "A1000004"));

                long openCount = results.stream().filter(r -> "OPEN_IN".equals(r.tcpReply())).count();
                long denyCount = results.stream().filter(r -> "DENY_IN".equals(r.tcpReply())).count();
                assertEquals(1L, openCount, "Phải có đúng 1 cổng nhận OPEN_IN, thực tế: " + results);
                assertEquals(1L, denyCount, "Phải có đúng 1 cổng nhận DENY_IN, thực tế: " + results);

                String winner = results.stream()
                        .filter(r -> "OPEN_IN".equals(r.tcpReply()))
                        .findFirst().orElseThrow().uid();
                String loser = results.stream()
                        .filter(r -> "DENY_IN".equals(r.tcpReply()))
                        .findFirst().orElseThrow().uid();
                tc09WinnerUid = winner;

                Set<String> active = fetchActiveCardUids();
                assertEquals(3, active.size(), "active_cards phải dừng đúng ở sức chứa tối đa 3");
                assertTrue(active.contains(winner), "active_cards phải chứa thẻ thắng cuộc " + winner);
                assertTrue(!active.contains(loser), "active_cards không được chứa thẻ thua cuộc " + loser);

                List<LogEntry> newLogs = fetchLogsAfterId(logIdBefore);
                assertEquals(2, newLogs.size(), "parking_logs phải ghi thêm đúng 2 bản ghi");
                long dbOpen = newLogs.stream()
                        .filter(l -> l.cardUid().equals(winner) && "IN".equals(l.action()) && "OPEN_IN".equals(l.result()))
                        .count();
                long dbDenyFull = newLogs.stream()
                        .filter(l -> l.cardUid().equals(loser) && "IN".equals(l.action()) && "DENY_FULL".equals(l.result()))
                        .count();
                assertEquals(1L, dbOpen, "parking_logs phải có đúng 1 dòng OPEN_IN cho " + winner);
                assertEquals(1L, dbDenyFull, "parking_logs phải có đúng 1 dòng DENY_FULL cho " + loser);

                return "Thắng=" + winner + " (OPEN_IN), Thua=" + loser
                        + " (DENY_IN/DENY_FULL), active_cards=3/3";
            });

            runCase("TC10", "Burst Stress: 10 cổng TCP bắn đồng thời tranh 1 suất cuối (CountDownLatch)", () -> {
                assertTrue(tc09WinnerUid != null, "Cần xác định thẻ thắng từ TC09 để giải phóng 1 chỗ trống");
                String outReply = sendCommand("OUT|" + tc09WinnerUid);
                assertEquals("OPEN_OUT", outReply, "Cho thẻ thắng TC09 ra bãi để đưa bãi về 2/3");
                assertEquals(2, countActiveCards(), "Trước khi bắn Burst 10 luồng, active_cards phải bằng 2");

                long logIdBefore = fetchMaxLogId();
                List<String> burstUids = new ArrayList<>();
                for (int i = 1; i <= 10; i++) {
                    burstUids.add(String.format("C00000%02d", i));
                }

                List<RaceShotResult> results = fireConcurrentEntries(burstUids);
                long openCount = results.stream().filter(r -> "OPEN_IN".equals(r.tcpReply())).count();
                long denyCount = results.stream().filter(r -> "DENY_IN".equals(r.tcpReply())).count();
                assertEquals(1L, openCount, "Trong 10 cổng đồng thời chỉ đúng 1 cổng được nhận OPEN_IN: " + results);
                assertEquals(9L, denyCount, "Đúng 9 cổng còn lại phải nhận DENY_IN: " + results);

                String burstWinner = results.stream()
                        .filter(r -> "OPEN_IN".equals(r.tcpReply()))
                        .findFirst().orElseThrow().uid();

                Set<String> active = fetchActiveCardUids();
                assertEquals(3, active.size(), "Sau Burst 10 luồng, active_cards phải bằng đúng 3");
                assertTrue(active.contains(burstWinner), "active_cards phải chứa thẻ thắng " + burstWinner);

                List<LogEntry> newLogs = fetchLogsAfterId(logIdBefore);
                assertEquals(10, newLogs.size(), "parking_logs phải ghi đủ cả 10 giao dịch tranh chấp");
                long dbOpen = newLogs.stream().filter(l -> "OPEN_IN".equals(l.result())).count();
                long dbDenyFull = newLogs.stream().filter(l -> "DENY_FULL".equals(l.result())).count();
                assertEquals(1L, dbOpen, "parking_logs thêm đúng 1 OPEN_IN");
                assertEquals(9L, dbDenyFull, "parking_logs thêm đúng 9 DENY_FULL");

                return "10 luồng đồng thời -> 1 OPEN_IN (" + burstWinner + "), 9 DENY_IN, active_cards=3/3";
            });

            // -----------------------------------------------------------------
            // KỊCH BẢN 4: CRASH RECOVERY TỪ POSTGRESQL (TC11-TC12)
            // -----------------------------------------------------------------
            runCase("TC11", "Crash Recovery (Anti-passback): Khởi động lại cả ServerMain & TCPGateway", () -> {
                int logsBeforeRestart = countParkingLogs();
                Set<String> activeBeforeRestart = fetchActiveCardUids();
                assertEquals(3, activeBeforeRestart.size(), "Trước khi dừng cụm tiến trình, bãi đang đầy 3/3");

                stopCluster();
                startCluster();

                String reply = sendCommand("IN|A1000001");
                assertEquals("DENY_IN", reply,
                        "Sau khi khởi động lại, ServerMain phải nhớ A1000001 đang trong bãi (Anti-passback)");
                assertEquals(3, countActiveCards(), "active_cards vẫn bảo toàn 3 thẻ");
                assertEquals(logsBeforeRestart + 1, countParkingLogs(), "Tổng parking_logs tăng đúng 1 bản ghi");
                LogEntry latest = fetchLatestLog();
                assertLogMatches(latest, "A1000001", "IN", "DENY_PASSBACK");
                return "Restart xong cả 2 tiến trình -> IN|A1000001 nhận DENY_IN, DB ghi DENY_PASSBACK";
            });

            runCase("TC12", "Crash Recovery (Lượt ra & bảo toàn lịch sử): OUT|A1000001 sau khởi động lại", () -> {
                int logsBefore = countParkingLogs();
                assertEquals(3, countActiveCards(), "Trước khi ra bãi ở TC12, active_cards phải bằng 3");

                String reply = sendCommand("OUT|A1000001");
                assertEquals("OPEN_OUT", reply, "Thẻ A1000001 đã phục hồi từ DB phải ra bãi hợp lệ OPEN_OUT");
                Set<String> activeAfter = fetchActiveCardUids();
                assertEquals(2, activeAfter.size(), "active_cards phải giảm từ 3 xuống 2");
                assertTrue(!activeAfter.contains("A1000001"), "A1000001 phải được xóa khỏi active_cards");

                int logsAfter = countParkingLogs();
                assertEquals(logsBefore + 1, logsAfter, "Tổng bản ghi parking_logs phải bảo toàn liên tục");
                LogEntry latest = fetchLatestLog();
                assertLogMatches(latest, "A1000001", "OUT", "OPEN_OUT");
                return "TCP=OPEN_OUT, active_cards giảm 3 -> 2, tổng parking_logs bảo toàn = " + logsAfter;
            });

            // -----------------------------------------------------------------
            // KỊCH BẢN 5: GIAO DỊCH NGUYÊN TỬ ACID ROLLBACK & BẢO TOÀN RAM (TC13-TC14)
            // -----------------------------------------------------------------
            try {
                runCase("TC13", "ACID Rollback ERROR_DB khi lỗi ghi bảng parking_logs", () -> {
                    assertEquals(2, countActiveCards(), "Đầu TC13 bãi đang ở mức 2/3");
                    executeSql("ALTER TABLE parking_logs RENAME TO parking_logs_fault_tmp");

                    String reply = sendCommand("IN|D4000099");
                    assertEquals("ERROR_DB", reply,
                            "Khi INSERT parking_logs lỗi, giao dịch phải rollback và trả ERROR_DB");

                    Set<String> active = fetchActiveCardUids();
                    assertEquals(2, active.size(),
                            "Bước INSERT active_cards phải bị rollback(), giữ nguyên 2 thẻ");
                    assertTrue(!active.contains("D4000099"),
                            "Bảng active_cards tuyệt đối không được chứa bản ghi mồ côi D4000099");
                    return "TCP=ERROR_DB, INSERT active_cards đã rollback(), không có D4000099 mồ côi";
                });

                runCase("TC14", "Tự phục hồi không cần restart & chứng minh RAM không bị ghi bẩn", () -> {
                    restoreParkingLogsTableNameIfNeeded();

                    String reply = sendCommand("IN|D4000099");
                    assertEquals("OPEN_IN", reply,
                            "Sau khi khôi phục bảng parking_logs (không restart), IN|D4000099 phải nhận OPEN_IN");

                    Set<String> active = fetchActiveCardUids();
                    assertEquals(3, active.size(), "active_cards tăng lên 3/3");
                    assertTrue(active.contains("D4000099"), "active_cards phải lưu D4000099");
                    LogEntry latest = fetchLatestLog();
                    assertLogMatches(latest, "D4000099", "IN", "OPEN_IN");
                    return "Khôi phục bảng (không restart ServerMain) -> IN|D4000099 nhận OPEN_IN, active_cards=3/3";
                });
            } finally {
                // Bắt buộc khôi phục tên bảng parking_logs ngay cả khi có ngoại lệ giữa chừng
                restoreParkingLogsTableNameIfNeeded();
            }

            // -----------------------------------------------------------------
            // KỊCH BẢN 6: ĐÓNG KHUNG BẢN TIN TRÊN LUỒNG BYTE TCP (TC15-TC16)
            // -----------------------------------------------------------------
            runCase("TC15", "Phân mảnh luồng byte TCP: tái ghép \"IN|\" + \"E500\" + \"0001\\n\"", () -> {
                String outReply = sendCommand("OUT|D4000099");
                assertEquals("OPEN_OUT", outReply, "Cho D4000099 ra trước để bãi về 2/3");
                assertEquals(2, countActiveCards(), "Trước khi gửi phân mảnh, active_cards phải bằng 2");

                String reply;
                try (Socket socket = openSocket()) {
                    var raw = socket.getOutputStream();
                    var in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    String[] fragments = {"IN|", "E500", "0001\n"};
                    for (String fragment : fragments) {
                        raw.write(fragment.getBytes(StandardCharsets.UTF_8));
                        raw.flush();
                        Thread.sleep(FRAGMENT_GAP_MS);
                    }
                    reply = in.readLine();
                }
                assertEquals("OPEN_IN", reply, "Gateway phải tái ghép 3 mảnh thành 1 bản tin IN|E5000001");
                Set<String> active = fetchActiveCardUids();
                assertEquals(3, active.size(), "active_cards phải trở lại 3/3");
                assertTrue(active.contains("E5000001"), "active_cards phải lưu đúng UID tái ghép E5000001");
                assertLogMatches(fetchLatestLog(), "E5000001", "IN", "OPEN_IN");
                return "3 mảnh cách nhau " + FRAGMENT_GAP_MS + " ms -> TCP=OPEN_IN, DB lưu E5000001 (3/3)";
            });

            runCase("TC16", "Chặn khung dữ liệu quá khổ 4096 ký tự không có \\n (MAX_LINE_LENGTH = 128)", () -> {
                int logsBefore = countParkingLogs();
                String firstReply;
                String afterReply;
                String closeMode;
                try (Socket socket = openSocket()) {
                    var raw = socket.getOutputStream();
                    var in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    raw.write("A".repeat(OVERSIZED_FRAME_LENGTH).getBytes(StandardCharsets.UTF_8));
                    raw.flush();
                    firstReply = in.readLine();
                    try {
                        afterReply = in.readLine();
                        closeMode = "EOF";
                    } catch (java.net.SocketException resetAfterClose) {
                        // Gateway đã đóng Socket khi còn byte chưa đọc -> hệ điều hành có thể gửi RST
                        afterReply = null;
                        closeMode = "RST";
                    }
                }
                assertEquals("INVALID_FORMAT", firstReply, "Khung quá khổ phải nhận ngay INVALID_FORMAT");
                assertTrue(afterReply == null,
                        "Gateway phải đóng kết nối sau INVALID_FORMAT (readLine() kế tiếp = null), nhận: " + afterReply);
                assertEquals(logsBefore, countParkingLogs(), "Khung quá khổ không được tạo bản ghi parking_logs");

                String outReply = sendCommand("OUT|E5000001");
                assertEquals("OPEN_OUT", outReply, "Gateway vẫn phục vụ kết nối mới bình thường sau khi chặn khung quá khổ");
                assertEquals(2, countActiveCards(), "active_cards giảm về 2 sau OUT|E5000001");
                assertLogMatches(fetchLatestLog(), "E5000001", "OUT", "OPEN_OUT");
                return OVERSIZED_FRAME_LENGTH + " ký tự 'A' -> INVALID_FORMAT + đóng Socket (" + closeMode
                        + "); kết nối mới OUT|E5000001 -> OPEN_OUT";
            });

        } finally {
            stopAllProcessesQuietly();
            try {
                restoreParkingLogsTableNameIfNeeded();
                if (snapshotTaken) {
                    restoreDatabaseState(backupCards, backupLogs);
                }
            } catch (Exception cleanupError) {
                failedCount++;
                System.err.println("[LỖI KHÔI PHỤC DB TRONG FINALLY] " + cleanupError.getMessage());
            }
        }

        long elapsedMs = System.currentTimeMillis() - suiteStartMs;
        System.out.println("================================================================================");
        System.out.printf(" TỔNG KẾT KIỂM THỬ: %d/%d PASS | %d FAIL | Tổng thời gian: %d ms%n",
                passedCount, TOTAL_CASES, failedCount, elapsedMs);
        System.out.println(" Hoàn tất lúc: " + OffsetDateTime.now().withNano(0));
        System.out.println(" Đã dừng sạch ServerMain/TCPGateway và khôi phục trạng thái PostgreSQL ban đầu.");
        System.out.println("================================================================================");

        if (failedCount > 0 || passedCount != TOTAL_CASES) {
            System.exit(1);
        }
    }

    // =========================================================================
    // ĐIỀU PHỐI CA KIỂM THỬ & KHẲNG ĐỊNH (ASSERTIONS)
    // =========================================================================

    private static void runCase(String code, String title, TestStep step) {
        long start = System.currentTimeMillis();
        try {
            String evidence = step.execute();
            long costMs = System.currentTimeMillis() - start;
            passedCount++;
            System.out.printf("[PASS] %s (%4d ms) - %s%n       -> %s%n", code, costMs, title, evidence);
        } catch (Throwable failure) {
            long costMs = System.currentTimeMillis() - start;
            failedCount++;
            System.out.printf("[FAIL] %s (%4d ms) - %s%n       -> LỖI: %s%n",
                    code, costMs, title, failure.getMessage());
            dumpRecentProcessLogs();
        }
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertEquals(Object expected, Object actual, String message) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(message + " [Mong đợi: " + expected + ", Thực tế: " + actual + "]");
        }
    }

    private static void assertLogMatches(LogEntry entry, String expectedUid, String expectedAction, String expectedResult) {
        assertTrue(entry != null, "Không tìm thấy bản ghi nào trong bảng parking_logs");
        assertEquals(expectedUid, entry.cardUid(), "Sai card_uid trong parking_logs");
        assertEquals(expectedAction, entry.action(), "Sai action trong parking_logs");
        assertEquals(expectedResult, entry.result(), "Sai result trong parking_logs");
    }

    // =========================================================================
    // GIAO TIẾP TCP SOCKET & BẮN ĐỒNG THỜI COUNTDOWNLATCH
    // =========================================================================

    private static Socket openSocket() throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(HOST, TCP_PORT), SOCKET_TIMEOUT_MS);
        socket.setSoTimeout(SOCKET_TIMEOUT_MS);
        socket.setTcpNoDelay(true);
        return socket;
    }

    private static String sendCommand(String line) throws IOException {
        try (Socket socket = openSocket();
             var out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
             var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            out.print(line + "\n");
            out.flush();
            return in.readLine();
        }
    }

    private static List<RaceShotResult> fireConcurrentEntries(List<String> uids) throws Exception {
        int threads = uids.size();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);

        try {
            List<Callable<RaceShotResult>> tasks = new ArrayList<>(threads);
            for (String uid : uids) {
                tasks.add(() -> {
                    try (Socket socket = openSocket();
                         var out = new PrintWriter(
                                 new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), false);
                         var in = new BufferedReader(
                                 new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
                        readyLatch.countDown();
                        if (!startLatch.await(SOCKET_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                            throw new IllegalStateException("Quá thời gian chờ chốt xuất phát CountDownLatch");
                        }
                        out.print("IN|" + uid + "\n");
                        out.flush();
                        String reply = in.readLine();
                        return new RaceShotResult(uid, reply);
                    }
                });
            }

            List<Future<RaceShotResult>> futures = new ArrayList<>(threads);
            for (Callable<RaceShotResult> task : tasks) {
                futures.add(pool.submit(task));
            }

            assertTrue(readyLatch.await(SOCKET_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    "Không phải tất cả các cổng TCP đều kết nối sẵn sàng đúng hạn");
            // Nổ súng cho toàn bộ các luồng gửi gói tin đồng thời ở cấp độ mili-giây
            startLatch.countDown();

            List<RaceShotResult> results = new ArrayList<>(threads);
            for (Future<RaceShotResult> future : futures) {
                results.add(future.get(SOCKET_TIMEOUT_MS, TimeUnit.MILLISECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    // =========================================================================
    // QUẢN LÝ TIẾN TRÌNH CON SERVERMAIN (:1099) & TCPGATEWAY (:8080)
    // =========================================================================

    private static void startCluster() throws Exception {
        String javaBin = resolveJavaBinary();
        String classPath = System.getProperty("java.class.path");

        synchronized (serverProcessLogs) {
            serverProcessLogs.clear();
        }
        synchronized (gatewayProcessLogs) {
            gatewayProcessLogs.clear();
        }

        ProcessBuilder serverBuilder = new ProcessBuilder(
                javaBin,
                "-Djava.awt.headless=true",
                "-Dfile.encoding=UTF-8",
                "-cp", classPath,
                "Server.ServerMain"
        );
        configureEnvironment(serverBuilder);
        serverBuilder.redirectErrorStream(true);
        serverProcess = serverBuilder.start();
        drainProcessOutput(serverProcess, serverProcessLogs, "ServerMain");
        waitForRmiReady(serverProcess, STARTUP_TIMEOUT_MS);

        ProcessBuilder gatewayBuilder = new ProcessBuilder(
                javaBin,
                "-Dfile.encoding=UTF-8",
                "-cp", classPath,
                "Server.TCPGateway"
        );
        configureEnvironment(gatewayBuilder);
        gatewayBuilder.redirectErrorStream(true);
        gatewayProcess = gatewayBuilder.start();
        drainProcessOutput(gatewayProcess, gatewayProcessLogs, "TCPGateway");
        waitForTcpPortReady(gatewayProcess, TCP_PORT, STARTUP_TIMEOUT_MS);
    }

    private static void stopCluster() throws InterruptedException {
        stopAllProcessesQuietly();
        waitForPortClosed(TCP_PORT, 5_000);
        waitForPortClosed(RMI_PORT, 5_000);
    }

    private static void stopAllProcessesQuietly() {
        destroyProcessTree(gatewayProcess);
        gatewayProcess = null;
        destroyProcessTree(serverProcess);
        serverProcess = null;
    }

    private static void destroyProcessTree(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.descendants().forEach(handle -> {
                try {
                    handle.destroyForcibly();
                } catch (Exception ignored) {
                }
            });
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
    }

    private static void configureEnvironment(ProcessBuilder builder) {
        Map<String, String> env = builder.environment();
        env.put("LTM_DB_URL", DB_URL);
        env.put("LTM_DB_USER", DB_USER);
        env.put("LTM_DB_PASSWORD", DB_PASSWORD);
    }

    private static String resolveJavaBinary() {
        String javaHome = System.getProperty("java.home");
        Path windowsJava = Path.of(javaHome, "bin", "java.exe");
        if (Files.exists(windowsJava)) {
            return windowsJava.toString();
        }
        Path unixJava = Path.of(javaHome, "bin", "java");
        if (Files.exists(unixJava)) {
            return unixJava.toString();
        }
        return "java" + (File.separatorChar == '\\' ? ".exe" : "");
    }

    private static void drainProcessOutput(Process process, Deque<String> buffer, String tag) {
        Thread reader = new Thread(() -> {
            try (var in = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = in.readLine()) != null; ) {
                    synchronized (buffer) {
                        if (buffer.size() >= 60) {
                            buffer.removeFirst();
                        }
                        buffer.addLast("[" + tag + "] " + line);
                    }
                }
            } catch (IOException ignored) {
            }
        }, tag + "-log-drain");
        reader.setDaemon(true);
        reader.start();
    }

    private static void dumpRecentProcessLogs() {
        synchronized (serverProcessLogs) {
            if (!serverProcessLogs.isEmpty()) {
                System.out.println("       --- Log gần nhất của ServerMain ---");
                serverProcessLogs.forEach(line -> System.out.println("       " + line));
            }
        }
        synchronized (gatewayProcessLogs) {
            if (!gatewayProcessLogs.isEmpty()) {
                System.out.println("       --- Log gần nhất của TCPGateway ---");
                gatewayProcessLogs.forEach(line -> System.out.println("       " + line));
            }
        }
    }

    private static void waitForRmiReady(Process proc, int timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        Exception lastError = null;
        while (System.currentTimeMillis() < deadline) {
            if (!proc.isAlive()) {
                dumpRecentProcessLogs();
                throw new IllegalStateException("ServerMain kết thúc sớm với mã thoát: " + proc.exitValue());
            }
            try (Socket probe = new Socket()) {
                probe.connect(new InetSocketAddress(HOST, RMI_PORT), 300);
                Registry registry = LocateRegistry.getRegistry(HOST, RMI_PORT);
                ParkingService service = (ParkingService) registry.lookup("ParkingService");
                if (service != null) {
                    return;
                }
            } catch (IOException | NotBoundException error) {
                lastError = error;
            }
            Thread.sleep(100);
        }
        dumpRecentProcessLogs();
        throw new IllegalStateException("Quá thời gian chờ RMI ParkingService tại cổng " + RMI_PORT, lastError);
    }

    private static void waitForTcpPortReady(Process proc, int port, int timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        IOException lastError = null;
        while (System.currentTimeMillis() < deadline) {
            if (!proc.isAlive()) {
                dumpRecentProcessLogs();
                throw new IllegalStateException("TCPGateway kết thúc sớm với mã thoát: " + proc.exitValue());
            }
            try (Socket probe = new Socket()) {
                probe.connect(new InetSocketAddress(HOST, port), 300);
                return;
            } catch (IOException error) {
                lastError = error;
            }
            Thread.sleep(100);
        }
        dumpRecentProcessLogs();
        throw new IllegalStateException("Quá thời gian chờ cổng TCP " + port + " sẵn sàng", lastError);
    }

    private static void waitForPortClosed(int port, int timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try (Socket probe = new Socket()) {
                probe.connect(new InetSocketAddress(HOST, port), 200);
            } catch (IOException closed) {
                return;
            }
            Thread.sleep(100);
        }
    }

    private static void ensurePortFreeBeforeStart(int port, String ownerHint) {
        try (Socket probe = new Socket()) {
            probe.connect(new InetSocketAddress(HOST, port), 250);
            System.err.printf("[LỖI MÔI TRƯỜNG] Cổng %d đang bị chiếm bởi một tiến trình %s đang chạy sẵn.%n",
                    port, ownerHint);
            System.err.println("Hãy dừng tiến trình đang giữ cổng trước khi chạy bộ kiểm thử tự động.");
            System.exit(1);
        } catch (IOException expectedClosed) {
            // Cổng đang trống, an toàn để khởi chạy tiến trình test.
        }
    }

    // =========================================================================
    // ĐỐI SOÁT, SAO LƯU & KHÔI PHỤC DỮ LIỆU POSTGRESQL
    // =========================================================================

    private static Connection connectDb() throws SQLException {
        return DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
    }

    private static void executeSql(String sql) throws SQLException {
        try (Connection conn = connectDb();
             Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
        }
    }

    private static void restoreParkingLogsTableNameIfNeeded() throws SQLException {
        try (Connection conn = connectDb()) {
            boolean mainExists = tableExists(conn, "parking_logs");
            boolean tempExists = tableExists(conn, "parking_logs_fault_tmp");
            if (!mainExists && tempExists) {
                try (Statement stmt = conn.createStatement()) {
                    stmt.execute("ALTER TABLE parking_logs_fault_tmp RENAME TO parking_logs");
                }
            }
        }
    }

    private static boolean tableExists(Connection conn, String tableName) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT to_regclass(?)")) {
            ps.setString(1, "public." + tableName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getString(1) != null;
            }
        }
    }

    private static void backupDatabaseState(
            List<ActiveCardBackup> cardsOut, List<ParkingLogBackup> logsOut) throws SQLException {
        cardsOut.clear();
        logsOut.clear();
        try (Connection conn = connectDb()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT card_uid, entered_at FROM active_cards ORDER BY entered_at, card_uid");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    cardsOut.add(new ActiveCardBackup(
                            rs.getString(1), rs.getObject(2, OffsetDateTime.class)));
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT card_uid, action, result, recorded_at FROM parking_logs ORDER BY id ASC");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    logsOut.add(new ParkingLogBackup(
                            rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getObject(4, OffsetDateTime.class)));
                }
            }
        }
    }

    private static void clearDatabaseTables() throws SQLException {
        try (Connection conn = connectDb();
             Statement stmt = conn.createStatement()) {
            stmt.execute("TRUNCATE TABLE active_cards, parking_logs RESTART IDENTITY");
        }
    }

    private static void restoreDatabaseState(
            List<ActiveCardBackup> cards, List<ParkingLogBackup> logs) throws SQLException {
        try (Connection conn = connectDb()) {
            conn.setAutoCommit(false);
            try (Statement stmt = conn.createStatement()) {
                stmt.execute("TRUNCATE TABLE active_cards, parking_logs RESTART IDENTITY");
                try (PreparedStatement psCard = conn.prepareStatement(
                        "INSERT INTO active_cards (card_uid, entered_at) VALUES (?, ?)")) {
                    for (ActiveCardBackup card : cards) {
                        psCard.setString(1, card.cardUid());
                        psCard.setObject(2, card.enteredAt());
                        psCard.addBatch();
                    }
                    psCard.executeBatch();
                }
                try (PreparedStatement psLog = conn.prepareStatement(
                        "INSERT INTO parking_logs (card_uid, action, result, recorded_at) VALUES (?, ?, ?, ?)")) {
                    for (ParkingLogBackup log : logs) {
                        psLog.setString(1, log.cardUid());
                        psLog.setString(2, log.action());
                        psLog.setString(3, log.result());
                        psLog.setObject(4, log.recordedAt());
                        psLog.addBatch();
                    }
                    psLog.executeBatch();
                }
                conn.commit();
            } catch (SQLException failure) {
                conn.rollback();
                throw failure;
            }
        }
    }

    private static int countActiveCards() throws SQLException {
        try (Connection conn = connectDb();
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM active_cards");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static int countParkingLogs() throws SQLException {
        try (Connection conn = connectDb();
             PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM parking_logs");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static Set<String> fetchActiveCardUids() throws SQLException {
        Set<String> uids = new LinkedHashSet<>();
        try (Connection conn = connectDb();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT card_uid FROM active_cards ORDER BY entered_at, card_uid");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                uids.add(rs.getString(1));
            }
        }
        return uids;
    }

    private static long fetchMaxLogId() throws SQLException {
        try (Connection conn = connectDb();
             PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(MAX(id), 0) FROM parking_logs");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static LogEntry fetchLatestLog() throws SQLException {
        try (Connection conn = connectDb();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT id, card_uid, action, result FROM parking_logs ORDER BY id DESC LIMIT 1");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                return null;
            }
            return new LogEntry(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4));
        }
    }

    private static List<LogEntry> fetchLogsAfterId(long afterId) throws SQLException {
        List<LogEntry> list = new ArrayList<>();
        try (Connection conn = connectDb();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT id, card_uid, action, result FROM parking_logs WHERE id > ? ORDER BY id ASC")) {
            ps.setLong(1, afterId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new LogEntry(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)));
                }
            }
        }
        return list;
    }
}
