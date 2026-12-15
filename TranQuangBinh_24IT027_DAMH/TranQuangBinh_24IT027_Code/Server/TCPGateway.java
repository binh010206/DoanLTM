package Server;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.Reader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.util.Locale;

public class TCPGateway {
    /** Số ký tự tối đa của một bản tin (không tính CR/LF) trước khi gặp '\n'. */
    private static final int MAX_LINE_LENGTH = 128;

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
             var in = new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8);
             var out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
            // ESP32 giữ kết nối lâu dài và không gửi STATUS khi bãi đứng yên:
            // chỉ bật KeepAlive để phát hiện kết nối chết, KHÔNG đặt setSoTimeout.
            socket.setKeepAlive(true);
            while (true) {
                String line;
                try {
                    line = readBoundedLine(in);
                } catch (LineTooLongException tooLong) {
                    out.println("INVALID_FORMAT");
                    out.flush();
                    System.err.println("[Gateway] Dòng vượt quá " + MAX_LINE_LENGTH
                            + " ký tự, đóng kết nối " + socket.getRemoteSocketAddress());
                    break;
                }
                if (line == null) {
                    break;
                }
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

    /**
     * Đọc một bản tin theo từng ký tự, tái ghép đúng khi dòng bị chia nhiều mảnh TCP
     * (fragmentation) hoặc nhiều dòng đến chung một lần đọc (coalescing).
     * Bỏ qua '\r', kết thúc bản tin tại '\n'.
     *
     * @return dòng đã đọc (không gồm CR/LF); dòng cuối chưa có '\n' khi gặp EOF;
     *         {@code null} khi gặp EOF lúc bộ đệm rỗng.
     * @throws LineTooLongException khi dòng hiện tại vượt quá {@link #MAX_LINE_LENGTH} ký tự.
     */
    private static String readBoundedLine(Reader in) throws IOException {
        var buffer = new StringBuilder(MAX_LINE_LENGTH);
        while (true) {
            int ch = in.read();
            if (ch == -1) {
                return buffer.length() == 0 ? null : buffer.toString();
            }
            if (ch == '\n') {
                return buffer.toString();
            }
            if (ch == '\r') {
                continue;
            }
            if (buffer.length() >= MAX_LINE_LENGTH) {
                throw new LineTooLongException();
            }
            buffer.append((char) ch);
        }
    }

    /** Báo hiệu dòng vượt giới hạn {@link #MAX_LINE_LENGTH}; Gateway trả INVALID_FORMAT rồi đóng Socket. */
    private static final class LineTooLongException extends IOException {
        private static final long serialVersionUID = 1L;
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
