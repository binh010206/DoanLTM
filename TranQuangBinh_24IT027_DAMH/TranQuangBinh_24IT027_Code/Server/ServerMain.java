package Server;

import java.awt.GraphicsEnvironment;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import javax.swing.SwingUtilities;

public class ServerMain {
    public static void main(String[] args) throws Exception {
        PostgresManager db = new PostgresManager();
        var cards = db.loadActiveCards();
        int totalTransactions = db.getTotalTransactions();

        ParkingDashboard[] dashboard = new ParkingDashboard[1];
        if (!GraphicsEnvironment.isHeadless()) {
            SwingUtilities.invokeAndWait(() -> dashboard[0] = new ParkingDashboard());
        }

        Registry registry = LocateRegistry.createRegistry(1099);
        ParkingServiceImpl service = new ParkingServiceImpl(dashboard[0], db, cards, totalTransactions);
        registry.rebind("ParkingService", service);
        System.out.println("[OK] RMI Registry đã sẵn sàng tại cổng 1099.");

        if (dashboard[0] != null) {
            SwingUtilities.invokeLater(() -> {
                dashboard[0].setResetAction(service::resetCards);
                dashboard[0].setVisible(true);
                dashboard[0].addLog("[OK] RMI Registry đã sẵn sàng tại cổng 1099.");
            });
        }
    }
}
