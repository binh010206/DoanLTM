package ClientFX;

import Server.ParkingService;
import Server.ParkingSnapshot;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Tầng điều phối mạng thuần Java cho Trạm Giám sát JavaFX (ClientFX).
 * Tách biệt hoàn toàn giao tiếp mạng khỏi giao diện người dùng:
 *  1. Kết nối trực tiếp Java RMI (:1099) để đọc ParkingSnapshot và đặt lại trạng thái bãi.
 *  2. Kết nối trực tiếp TCP Socket (:8080) để mô phỏng quẹt thẻ, cảm biến HC-SR04,
 *     phân mảnh luồng byte (TC15), chặn khung quá khổ (TC16) và đua đa cổng CountDownLatch (TC09/TC10).
 */
public final class ParkingNetworkController {
    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int RMI_PORT = 1099;
    public static final int TCP_PORT = 8080;
    public static final String RMI_SERVICE_NAME = "ParkingService";

    private static final int TCP_TIMEOUT_MS = 3000;
    private static final int FRAGMENT_DELAY_MS = 25;
    private static final int OVERSIZED_BYTES = 4096;

    private final String host;
    private final Object rmiLock = new Object();
    private ParkingService cachedService;

    public record TcpScanResult(String packet, String tcpReply, boolean fragmented, long latencyMs) {}

    public record OversizedTestResult(int sentBytes, String tcpReply, boolean socketClosedByGateway) {}

    public record GateContenderResult(String gateName, String uid, String tcpReply, long latencyMs) {}

    public record MultiGateRaceReport(
            int gateCount,
            int openCount,
            int denyCount,
            String winnerGate,
            String winnerUid,
            int targetSlotIndex,
            long totalElapsedMs,
            List<GateContenderResult> results
    ) {}

    public record ConnectionHealth(boolean rmiUp, boolean tcpUp, ParkingSnapshot snapshot) {}

    public ParkingNetworkController() {
        this(DEFAULT_HOST);
    }

    public ParkingNetworkController(String host) {
        this.host = host;
    }

    // ==================== 1. GIAO TIẾP TỪ XA JAVA RMI (:1099) ====================

    public ConnectionHealth pollHealthAndSnapshot() {
        boolean tcpUp = probeTcpPort(180);
        try {
            ParkingSnapshot snap = callRmi(ParkingService::getSnapshot);
            return new ConnectionHealth(true, tcpUp, snap);
        } catch (Exception rmiDown) {
            ParkingSnapshot empty = new ParkingSnapshot(
                    0L, 3, new boolean[]{false, false, false}, 0, 0, 0L, 0L, List.of(), List.of());
            return new ConnectionHealth(false, tcpUp, empty);
        }
    }

    public void resetParkingViaRmi(boolean resetUltrasonicSensors) throws Exception {
        callRmi(service -> {
            service.resetParkingState();
            return null;
        });
        if (resetUltrasonicSensors) {
            sendSensorStatus(false, false, false);
        }
    }

    @FunctionalInterface
    private interface RmiAction<T> {
        T run(ParkingService service) throws RemoteException;
    }

    private <T> T callRmi(RmiAction<T> action) throws RemoteException, NotBoundException {
        ParkingService service = lookupService(false);
        try {
            return action.run(service);
        } catch (RemoteException staleRef) {
            invalidateService(service);
            ParkingService fresh = lookupService(true);
            return action.run(fresh);
        }
    }

    private ParkingService lookupService(boolean forceRefresh) throws RemoteException, NotBoundException {
        synchronized (rmiLock) {
            if (!forceRefresh && cachedService != null) {
                return cachedService;
            }
            var registry = LocateRegistry.getRegistry(host, RMI_PORT);
            cachedService = (ParkingService) registry.lookup(RMI_SERVICE_NAME);
            return cachedService;
        }
    }

    private void invalidateService(ParkingService failed) {
        synchronized (rmiLock) {
            if (cachedService == failed) {
                cachedService = null;
            }
        }
    }

    private boolean probeTcpPort(int timeoutMs) {
        try (Socket probe = new Socket()) {
            probe.connect(new InetSocketAddress(host, TCP_PORT), timeoutMs);
            return true;
        } catch (IOException offline) {
            return false;
        }
    }

    // ==================== 2. GIAO TIẾP TCP SOCKET (:8080) ====================

    public TcpScanResult sendScan(String action, String uid, boolean fragmented) throws IOException {
        String packet = action + "|" + uid;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, TCP_PORT), TCP_TIMEOUT_MS);
            socket.setSoTimeout(TCP_TIMEOUT_MS);
            socket.setTcpNoDelay(true);

            OutputStream out = socket.getOutputStream();
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

            byte[] payload = (packet + "\n").getBytes(StandardCharsets.UTF_8);
            long startNs = System.nanoTime();

            if (fragmented && payload.length >= 3) {
                int cut1 = payload.length / 3;
                int cut2 = (payload.length * 2) / 3;
                out.write(payload, 0, cut1);
                out.flush();
                sleepQuietly(FRAGMENT_DELAY_MS);
                out.write(payload, cut1, cut2 - cut1);
                out.flush();
                sleepQuietly(FRAGMENT_DELAY_MS);
                out.write(payload, cut2, payload.length - cut2);
                out.flush();
            } else {
                out.write(payload);
                out.flush();
            }

            String reply = in.readLine();
            long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
            return new TcpScanResult(packet, reply == null ? "CLOSED" : reply, fragmented, latencyMs);
        }
    }

    /**
     * Gửi bản tin cảm biến siêu âm STATUS|s1|s2|s3\n một chiều (không đọc phản hồi TCP để khớp hợp đồng ESP32).
     */
    public void sendSensorStatus(boolean slot1, boolean slot2, boolean slot3) throws IOException {
        String packet = String.format("STATUS|%d|%d|%d\n", slot1 ? 1 : 0, slot2 ? 1 : 0, slot3 ? 1 : 0);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, TCP_PORT), TCP_TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            OutputStream out = socket.getOutputStream();
            out.write(packet.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
    }

    /**
     * Kiểm chứng cơ chế bảo vệ chống tràn bộ nhớ MAX_LINE_LENGTH = 128 trên TCPGateway (TC16).
     */
    public OversizedTestResult sendOversizedFrame() throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, TCP_PORT), TCP_TIMEOUT_MS);
            socket.setSoTimeout(TCP_TIMEOUT_MS);

            OutputStream out = socket.getOutputStream();
            BufferedReader in = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

            byte[] garbage = new byte[OVERSIZED_BYTES];
            Arrays.fill(garbage, (byte) 'A');
            try {
                out.write(garbage);
                out.flush();
            } catch (IOException earlyClose) {
                // Hợp lệ: Gateway chủ động cắt ngay tại ký tự thứ 129.
            }

            String reply = in.readLine();
            boolean closed;
            try {
                closed = (in.readLine() == null);
            } catch (IOException resetByPeer) {
                closed = true;
            }
            return new OversizedTestResult(OVERSIZED_BYTES, reply == null ? "CLOSED" : reply, closed);
        }
    }

    // ==================== 3. ĐUA TRANH CHẤP ĐA CỔNG (COUNTDOWNLATCH) ====================

    public MultiGateRaceReport runMultiGateRace(int gateCount, boolean autoPrepareLastSlot) throws Exception {
        int clampedGates = Math.max(2, Math.min(10, gateCount));
        int targetSlotIndex = 2; // Mặc định Ô A-03 là suất trống cuối cùng

        if (autoPrepareLastSlot) {
            resetParkingViaRmi(false);
            sendSensorStatus(true, true, false);
            waitForPhysicalSlots(true, true, false, 600);
            sendScan("IN", "E280689C", false);
            sendScan("IN", "F31245AA", false);
            targetSlotIndex = 2;
        } else {
            ParkingSnapshot snap = callRmi(ParkingService::getSnapshot);
            boolean[] slots = snap.physicalSlots();
            for (int i = 0; i < slots.length; i++) {
                if (!slots[i]) {
                    targetSlotIndex = i;
                    break;
                }
            }
        }

        CountDownLatch readyLatch = new CountDownLatch(clampedGates);
        CountDownLatch startGun = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(clampedGates);
        GateContenderResult[] ordered = new GateContenderResult[clampedGates];

        for (int i = 0; i < clampedGates; i++) {
            final int idx = i;
            final String gateName = String.format("Gate-%02d", i + 1);
            final String uid = String.format("C00000%02d", i + 1);

            Thread thread = new Thread(() -> {
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(host, TCP_PORT), TCP_TIMEOUT_MS);
                    socket.setSoTimeout(TCP_TIMEOUT_MS);
                    socket.setTcpNoDelay(true);

                    OutputStream out = socket.getOutputStream();
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

                    readyLatch.countDown();
                    if (!startGun.await(5, TimeUnit.SECONDS)) {
                        ordered[idx] = new GateContenderResult(gateName, uid, "TIMEOUT", 0L);
                        return;
                    }

                    long t0 = System.nanoTime();
                    out.write(("IN|" + uid + "\n").getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    String reply = in.readLine();
                    long costMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
                    ordered[idx] = new GateContenderResult(
                            gateName, uid, reply == null ? "CLOSED" : reply, costMs);
                } catch (Exception err) {
                    readyLatch.countDown();
                    ordered[idx] = new GateContenderResult(gateName, uid, "ERROR", 0L);
                } finally {
                    doneLatch.countDown();
                }
            }, "fx-race-" + gateName);
            thread.setDaemon(true);
            thread.start();
        }

        readyLatch.await(5, TimeUnit.SECONDS);
        long batchStart = System.nanoTime();
        startGun.countDown(); // Mở chốt cho tất cả cổng bắn gói IN|UID cùng một mili-giây
        doneLatch.await(8, TimeUnit.SECONDS);
        long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - batchStart);

        int openCount = 0;
        int denyCount = 0;
        String winnerGate = null;
        String winnerUid = null;
        List<GateContenderResult> list = new ArrayList<>(clampedGates);

        for (int i = 0; i < clampedGates; i++) {
            GateContenderResult item = ordered[i];
            if (item == null) {
                item = new GateContenderResult(
                        String.format("Gate-%02d", i + 1),
                        String.format("C00000%02d", i + 1),
                        "TIMEOUT",
                        totalMs);
            }
            list.add(item);
            if ("OPEN_IN".equals(item.tcpReply())) {
                openCount++;
                if (winnerUid == null) {
                    winnerGate = item.gateName();
                    winnerUid = item.uid();
                }
            } else if ("DENY_IN".equals(item.tcpReply())) {
                denyCount++;
            }
        }

        return new MultiGateRaceReport(
                clampedGates, openCount, denyCount, winnerGate, winnerUid, targetSlotIndex, totalMs, list);
    }

    private void waitForPhysicalSlots(boolean s1, boolean s2, boolean s3, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            try {
                boolean[] cur = callRmi(ParkingService::getSnapshot).physicalSlots();
                if (cur.length >= 3 && cur[0] == s1 && cur[1] == s2 && cur[2] == s3) {
                    return;
                }
                Thread.sleep(20);
            } catch (Exception ignored) {
                return;
            }
        }
    }

    private static void sleepQuietly(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
