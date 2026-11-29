package Server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.util.Locale;

public class TCPGateway {
    public static void main(String[] args) throws Exception {
        var registry = LocateRegistry.getRegistry(1099);
        var service = (ParkingService) registry.lookup("ParkingService");
        try (var server = new ServerSocket(8080)) {
            System.out.println("[OK] TCP Gateway đã sẵn sàng tại cổng 8080.");
            while (true) {
                Socket client = server.accept();
                new Thread(() -> handle(client, service)).start();
            }
        }
    }

    private static void handle(Socket socket, ParkingService service) {
        try (socket;
             var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             var out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
            for (String line; (line = in.readLine()) != null; ) {
                String message = line.trim();
                if (message.startsWith("STATUS|")) {
                    updateStatus(message, service);
                } else {
                    String[] parts = message.split("\\|", -1);
                    if (parts.length == 2 && (parts[0].equals("IN") || parts[0].equals("OUT"))
                            && parts[1].matches("[0-9A-Fa-f]{8,20}")) {
                        out.println(service.processRequest(parts[0], parts[1].toUpperCase(Locale.ROOT)));
                    } else if (!message.isEmpty()) {
                        out.println("INVALID_FORMAT");
                    }
                }
            }
        } catch (IOException failure) {
            System.err.println("[Gateway] Đóng kết nối: " + failure.getMessage());
        }
    }

    private static void updateStatus(String message, ParkingService service) throws RemoteException {
        String[] bits = message.substring("STATUS|".length()).split("[|,]", -1);
        if (bits.length == 3 && validBit(bits[0]) && validBit(bits[1]) && validBit(bits[2])) {
            service.updateSlotStatus(bits[0].equals("1"), bits[1].equals("1"), bits[2].equals("1"));
        }
        // STATUS không gửi phản hồi để không lẫn với phản hồi của lần quẹt thẻ tiếp theo.
    }

    private static boolean validBit(String bit) {
        return bit.equals("0") || bit.equals("1");
    }
}
