package Server;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

public class ParkingServiceImpl extends UnicastRemoteObject implements ParkingService {
    private static final int CAPACITY = 3;
    private static final ZoneId LOCAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Map<String, OffsetDateTime> activeCards;
    private final boolean[] physicalSlots = new boolean[CAPACITY];
    private final ParkingDashboard dashboard;
    private final PostgresManager db;
    private int totalTransactions;

    ParkingServiceImpl(ParkingDashboard dashboard, PostgresManager db,
                       Map<String, OffsetDateTime> activeCards, int totalTransactions) throws RemoteException {
        this.dashboard = dashboard;
        this.db = db;
        this.activeCards = activeCards;
        this.totalTransactions = totalTransactions;
        refreshDashboard();
        log("[PostgreSQL] Đã phục hồi " + activeCards.size() + " thẻ đang trong bãi.");
    }

    public synchronized void resetCards() {
        try {
            db.clearActiveCards();
            activeCards.clear();
            refreshDashboard();
            log("[Hệ thống] Đã xóa danh sách thẻ đang trong bãi. Nhật ký được giữ lại.");
        } catch (SQLException failure) {
            log("[PostgreSQL] Lỗi đặt lại danh sách thẻ: " + failure.getMessage());
        }
    }

    @Override
    public synchronized void updateSlotStatus(boolean s1, boolean s2, boolean s3) {
        physicalSlots[0] = s1;
        physicalSlots[1] = s2;
        physicalSlots[2] = s3;
        refreshDashboard();
        log(String.format("[Cảm biến] Ô 1: %s | Ô 2: %s | Ô 3: %s",
                s1 ? "có xe" : "trống", s2 ? "có xe" : "trống", s3 ? "có xe" : "trống"));
    }

    @Override
    public synchronized String processRequest(String action, String uid) {
        if ("IN".equals(action)) {
            return processEntry(uid);
        }
        if ("OUT".equals(action)) {
            return processExit(uid);
        }
        return "INVALID_FORMAT";
    }

    private String processEntry(String uid) {
        if (activeCards.containsKey(uid)) {
            return deny(uid, "IN", "DENY_PASSBACK");
        }
        int suggestedSlot = firstEmptySlot();
        if (activeCards.size() >= CAPACITY || suggestedSlot == 0) {
            return deny(uid, "IN", "DENY_FULL");
        }

        OffsetDateTime enteredAt = OffsetDateTime.now(LOCAL_ZONE);
        if (!recordScan(uid, "IN", "OPEN_IN", enteredAt)) {
            return "ERROR_DB";
        }
        activeCards.put(uid, enteredAt);
        refreshDashboard();
        if (dashboard != null) {
            dashboard.triggerGateAnimation(true);
        }
        log("[OPEN_IN] " + uid + " · Gợi ý ô " + suggestedSlot);
        return "OPEN_IN";
    }

    private String processExit(String uid) {
        if (!activeCards.containsKey(uid)) {
            return deny(uid, "OUT", "DENY_NOT_IN");
        }
        if (!recordScan(uid, "OUT", "OPEN_OUT", null)) {
            return "ERROR_DB";
        }
        activeCards.remove(uid);
        refreshDashboard();
        if (dashboard != null) {
            dashboard.triggerGateAnimation(false);
        }
        log("[OPEN_OUT] " + uid);
        return "OPEN_OUT";
    }

    private int firstEmptySlot() {
        for (int i = 0; i < physicalSlots.length; i++) {
            if (!physicalSlots[i]) {
                return i + 1;
            }
        }
        return 0;
    }

    private String deny(String uid, String action, String reason) {
        if (!recordScan(uid, action, reason, null)) {
            return "ERROR_DB";
        }
        refreshDashboard();
        log("[" + reason + "] " + uid);
        return "DENY_" + action;
    }

    private boolean recordScan(String uid, String action, String result, OffsetDateTime enteredAt) {
        try {
            db.recordScan(uid, action, result, enteredAt);
            totalTransactions++;
            return true;
        } catch (SQLException failure) {
            log("[PostgreSQL] Không lưu được lượt quẹt: " + failure.getMessage());
            return false;
        }
    }

    private void refreshDashboard() {
        if (dashboard == null) {
            return;
        }
        Map<String, String> displayCards = new LinkedHashMap<>();
        activeCards.forEach((uid, time) -> displayCards.put(uid, time.atZoneSameInstant(LOCAL_ZONE).format(TIME_FORMAT)));
        dashboard.updateUIState(physicalSlots.clone(), activeCards.size(), totalTransactions, displayCards);
    }

    private void log(String message) {
        if (dashboard == null) {
            System.out.println(message);
        } else {
            dashboard.addLog(message);
        }
    }
}
