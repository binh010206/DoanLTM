package Server;

import java.rmi.Remote;
import java.rmi.RemoteException;

public interface ParkingService extends Remote {
    String processRequest(String action, String cardID) throws RemoteException;

    void updateSlotStatus(boolean slot1, boolean slot2, boolean slot3) throws RemoteException;

    ParkingSnapshot getSnapshot() throws RemoteException;

    void resetParkingState() throws RemoteException;
}
