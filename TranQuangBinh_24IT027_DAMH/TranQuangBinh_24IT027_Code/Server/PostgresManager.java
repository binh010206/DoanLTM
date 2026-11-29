package Server;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

final class PostgresManager {
    private final String url = System.getenv().getOrDefault(
            "LTM_DB_URL", "jdbc:postgresql://127.0.0.1:5432/ltm_parking");
    private final String user = System.getenv().getOrDefault("LTM_DB_USER", "ltm_parking");
    private final String password = System.getenv().getOrDefault("LTM_DB_PASSWORD", "");

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    Map<String, OffsetDateTime> loadActiveCards() throws SQLException {
        try (var connection = connect();
             var statement = connection.prepareStatement(
                     "SELECT card_uid, entered_at FROM active_cards ORDER BY entered_at, card_uid");
             var rows = statement.executeQuery()) {
            Map<String, OffsetDateTime> active = new LinkedHashMap<>();
            while (rows.next()) {
                active.put(rows.getString(1), rows.getObject(2, OffsetDateTime.class));
            }
            return active;
        }
    }

    int getTotalTransactions() throws SQLException {
        try (var connection = connect();
             var statement = connection.prepareStatement("SELECT COUNT(*) FROM parking_logs");
             var rows = statement.executeQuery()) {
            rows.next();
            return rows.getInt(1);
        }
    }

    void clearActiveCards() throws SQLException {
        try (var connection = connect();
             var statement = connection.prepareStatement("DELETE FROM active_cards")) {
            statement.executeUpdate();
        }
    }

    void recordScan(String uid, String action, String result, OffsetDateTime enteredAt) throws SQLException {
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                if (result.equals("OPEN_IN")) {
                    try (var statement = connection.prepareStatement(
                            "INSERT INTO active_cards (card_uid, entered_at) VALUES (?, ?)")) {
                        statement.setString(1, uid);
                        statement.setObject(2, enteredAt);
                        statement.executeUpdate();
                    }
                } else if (result.equals("OPEN_OUT")) {
                    try (var statement = connection.prepareStatement("DELETE FROM active_cards WHERE card_uid = ?")) {
                        statement.setString(1, uid);
                        if (statement.executeUpdate() != 1) {
                            throw new SQLException("Không tìm thấy thẻ đang ở trong bãi");
                        }
                    }
                }
                writeLog(connection, uid, action, result);
                connection.commit();
            } catch (SQLException failure) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw failure;
            }
        }
    }

    private void writeLog(Connection connection, String uid, String action, String result) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO parking_logs (card_uid, action, result) VALUES (?, ?, ?)")) {
            statement.setString(1, uid);
            statement.setString(2, action);
            statement.setString(3, result);
            statement.executeUpdate();
        }
    }
}
