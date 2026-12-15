package Server;

import java.io.Serializable;
import java.util.List;

/**
 * Ảnh chụp bất biến (immutable snapshot) trạng thái bãi đỗ xe truyền qua Java RMI (:1099).
 */
public record ParkingSnapshot(
        long sequenceId,
        int capacity,
        boolean[] physicalSlots,
        int activeCardCount,
        int totalTransactions,
        long gateInOpenUntilEpochMs,
        long gateOutOpenUntilEpochMs,
        List<ActiveCardItem> activeCards,
        List<LogItem> recentLogs
) implements Serializable {
    private static final long serialVersionUID = 1L;

    public ParkingSnapshot {
        physicalSlots = physicalSlots == null ? new boolean[3] : physicalSlots.clone();
        activeCards = activeCards == null ? List.of() : List.copyOf(activeCards);
        recentLogs = recentLogs == null ? List.of() : List.copyOf(recentLogs);
    }

    @Override
    public boolean[] physicalSlots() {
        return physicalSlots.clone();
    }

    public record ActiveCardItem(String uid, String enteredAt) implements Serializable {
        private static final long serialVersionUID = 1L;
    }

    public record LogItem(long id, String time, String type, String message) implements Serializable {
        private static final long serialVersionUID = 1L;
    }
}
