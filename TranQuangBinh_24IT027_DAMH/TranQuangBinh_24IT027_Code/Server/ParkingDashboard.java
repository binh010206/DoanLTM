package Server;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.*;
import java.awt.*;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

public class ParkingDashboard extends JFrame {
    // Bảng màu Dark Mode
    private static final Color BG_DARK = new Color(11, 17, 32);
    private static final Color CARD_BG = new Color(23, 33, 54);
    private static final Color BORDER_COLOR = new Color(45, 59, 85);
    private static final Color GREEN = new Color(16, 185, 129);
    private static final Color RED = new Color(239, 68, 68);
    private static final Color BLUE = new Color(56, 189, 248);
    private static final Color AMBER = new Color(245, 158, 11);
    private static final Color TEXT_MAIN = new Color(248, 250, 252);
    private static final Color TEXT_MUTED = new Color(148, 163, 184);

    private JLabel lblClock;
    private JLabel lblAvailable, lblOccupied, lblCardsInside, lblTotalTx;
    private JLabel lblGateInStatus, lblGateOutStatus;
    private ParkingLotCanvas parkingCanvas;
    private DefaultTableModel cardTableModel;
    private JTextPane logPane;
    private JButton btnReset, btnClearLog;

    private final DateTimeFormatter timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final DateTimeFormatter clockFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy  HH:mm:ss");

    public ParkingDashboard() {
        setTitle("Smart Parking RMI Monitor - Hệ Thống Bãi Đỗ Xe Phân Tán");
        setSize(1120, 720);
        setMinimumSize(new Dimension(980, 650));
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        getContentPane().setBackground(BG_DARK);
        setLayout(new BorderLayout(14, 14));
        ((JPanel) getContentPane()).setBorder(new EmptyBorder(16, 18, 16, 18));

        // 1. TOP: Header + 4 thẻ thống kê
        JPanel topWrapper = new JPanel(new BorderLayout(0, 14));
        topWrapper.setOpaque(false);
        topWrapper.add(createHeaderPanel(), BorderLayout.NORTH);
        topWrapper.add(createStatsPanel(), BorderLayout.SOUTH);
        add(topWrapper, BorderLayout.NORTH);

        // 2. CENTER: Sơ đồ 2D (Trái) + Bảng thẻ & Cổng (Phải)
        JPanel centerPanel = new JPanel(new BorderLayout(14, 0));
        centerPanel.setOpaque(false);
        centerPanel.add(createMapPanel(), BorderLayout.CENTER);
        centerPanel.add(createRightPanel(), BorderLayout.EAST);
        add(centerPanel, BorderLayout.CENTER);

        // 3. BOTTOM: Log màu thời gian thực
        add(createLogPanel(), BorderLayout.SOUTH);

        // Đồng hồ chạy mỗi giây
        new Timer(1000, e -> lblClock.setText(LocalDateTime.now().format(clockFmt))).start();
    }

    private JPanel createHeaderPanel() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));
        left.setOpaque(false);

        JLabel title = new JLabel("SMART PARKING RMI MONITOR");
        title.setFont(new Font("Segoe UI", Font.BOLD, 24));
        title.setForeground(TEXT_MAIN);

        JLabel subtitle = new JLabel("● ONLINE   |   RMI Registry :1099   |   TCP Gateway :8080   |   3x HC-SR04 + 2x RFID");
        subtitle.setFont(new Font("Segoe UI", Font.BOLD, 12));
        subtitle.setForeground(GREEN);

        left.add(title);
        left.add(Box.createVerticalStrut(4));
        left.add(subtitle);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);

        lblClock = new JLabel(LocalDateTime.now().format(clockFmt));
        lblClock.setFont(new Font("Consolas", Font.BOLD, 14));
        lblClock.setForeground(BLUE);
        lblClock.setBorder(new EmptyBorder(0, 0, 0, 10));

        btnClearLog = createStyledButton("Xóa Log", new Color(51, 65, 85));
        btnClearLog.addActionListener(e -> logPane.setText(""));

        btnReset = createStyledButton("Reset Bãi Xe", new Color(185, 28, 28));

        right.add(lblClock);
        right.add(btnClearLog);
        right.add(btnReset);

        header.add(left, BorderLayout.WEST);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JButton createStyledButton(String text, Color bg) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        btn.setBackground(bg);
        btn.setForeground(Color.WHITE);
        btn.setFocusPainted(false);
        btn.setBorder(new EmptyBorder(9, 16, 9, 16));
        btn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private JPanel createStatsPanel() {
        JPanel stats = new JPanel(new GridLayout(1, 4, 14, 0));
        stats.setOpaque(false);

        lblAvailable = createStatCard(stats, "CHỖ TRỐNG (SIÊU ÂM)", "3 / 3", GREEN);
        lblOccupied = createStatCard(stats, "ĐANG CÓ XE ĐỖ", "0 / 3", RED);
        lblCardsInside = createStatCard(stats, "THẺ ĐANG GỬI", "0 / 3", BLUE);
        lblTotalTx = createStatCard(stats, "TỔNG LƯỢT QUẸT THẺ", "0", AMBER);

        return stats;
    }

    private JLabel createStatCard(JPanel parent, String title, String value, Color accent) {
        RoundedPanel card = new RoundedPanel(16, CARD_BG, BORDER_COLOR);
        card.setLayout(new BorderLayout(0, 4));
        card.setBorder(new EmptyBorder(12, 16, 12, 16));

        JLabel lblTitle = new JLabel(title);
        lblTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        lblTitle.setForeground(TEXT_MUTED);

        JLabel lblVal = new JLabel(value);
        lblVal.setFont(new Font("Segoe UI", Font.BOLD, 26));
        lblVal.setForeground(accent);

        card.add(lblTitle, BorderLayout.NORTH);
        card.add(lblVal, BorderLayout.CENTER);
        parent.add(card);
        return lblVal;
    }

    private JPanel createMapPanel() {
        RoundedPanel container = new RoundedPanel(18, CARD_BG, BORDER_COLOR);
        container.setLayout(new BorderLayout(0, 8));
        container.setBorder(new EmptyBorder(14, 16, 14, 16));

        JLabel title = new JLabel("SƠ ĐỒ BÃI ĐỖ XE THỜI GIAN THỰC (LIVE TOPOLOGY)");
        title.setFont(new Font("Segoe UI", Font.BOLD, 12));
        title.setForeground(TEXT_MUTED);

        parkingCanvas = new ParkingLotCanvas();
        container.add(title, BorderLayout.NORTH);
        container.add(parkingCanvas, BorderLayout.CENTER);
        return container;
    }

    private JPanel createRightPanel() {
        JPanel right = new JPanel(new BorderLayout(0, 12));
        right.setOpaque(false);
        right.setPreferredSize(new Dimension(340, 0));

        // 1. Trạng thái 2 cổng Barie
        RoundedPanel gateBox = new RoundedPanel(16, CARD_BG, BORDER_COLOR);
        gateBox.setLayout(new GridLayout(2, 1, 0, 8));
        gateBox.setBorder(new EmptyBorder(12, 14, 12, 14));

        lblGateInStatus = createGateRow(gateBox, "CỔNG VÀO (RFID #1):", "ĐANG ĐÓNG");
        lblGateOutStatus = createGateRow(gateBox, "CỔNG RA (RFID #2):", "ĐANG ĐÓNG");

        // 2. Bảng danh sách thẻ đang trong bãi
        RoundedPanel tableBox = new RoundedPanel(16, CARD_BG, BORDER_COLOR);
        tableBox.setLayout(new BorderLayout(0, 8));
        tableBox.setBorder(new EmptyBorder(12, 14, 12, 14));

        JLabel lblTable = new JLabel("DANH SÁCH THẺ ĐANG TRONG BÃI");
        lblTable.setFont(new Font("Segoe UI", Font.BOLD, 12));
        lblTable.setForeground(TEXT_MUTED);

        cardTableModel = new DefaultTableModel(new String[]{"Mã Thẻ (UID)", "Giờ Vào", "Trạng Thái"}, 0) {
            @Override
            public boolean isCellEditable(int r, int c) { return false; }
        };

        JTable table = new JTable(cardTableModel);
        table.setBackground(new Color(15, 23, 42));
        table.setForeground(TEXT_MAIN);
        table.setRowHeight(28);
        table.setFont(new Font("Consolas", Font.PLAIN, 12));
        table.setGridColor(BORDER_COLOR);
        table.getTableHeader().setBackground(new Color(30, 41, 59));
        table.getTableHeader().setForeground(BLUE);
        table.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));

        DefaultTableCellRenderer centerRenderer = new DefaultTableCellRenderer();
        centerRenderer.setHorizontalAlignment(JLabel.CENTER);
        for (int i = 0; i < 3; i++) table.getColumnModel().getColumn(i).setCellRenderer(centerRenderer);

        JScrollPane scroll = new JScrollPane(table);
        scroll.getViewport().setBackground(new Color(15, 23, 42));
        scroll.setBorder(BorderFactory.createLineBorder(BORDER_COLOR));

        tableBox.add(lblTable, BorderLayout.NORTH);
        tableBox.add(scroll, BorderLayout.CENTER);

        right.add(gateBox, BorderLayout.NORTH);
        right.add(tableBox, BorderLayout.CENTER);
        return right;
    }

    private JLabel createGateRow(JPanel parent, String name, String status) {
        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);

        JLabel lblName = new JLabel(name);
        lblName.setFont(new Font("Segoe UI", Font.BOLD, 12));
        lblName.setForeground(TEXT_MAIN);

        JLabel lblStatus = new JLabel(status);
        lblStatus.setFont(new Font("Segoe UI", Font.BOLD, 12));
        lblStatus.setForeground(TEXT_MUTED);

        row.add(lblName, BorderLayout.WEST);
        row.add(lblStatus, BorderLayout.EAST);
        parent.add(row);
        return lblStatus;
    }

    private JPanel createLogPanel() {
        RoundedPanel container = new RoundedPanel(16, CARD_BG, BORDER_COLOR);
        container.setLayout(new BorderLayout(0, 6));
        container.setBorder(new EmptyBorder(10, 14, 10, 14));
        container.setPreferredSize(new Dimension(0, 165));

        JLabel title = new JLabel("NHẬT KÝ GIAO DỊCH RMI & CẢM BIẾN (REAL-TIME LOG)");
        title.setFont(new Font("Segoe UI", Font.BOLD, 11));
        title.setForeground(TEXT_MUTED);

        logPane = new JTextPane();
        logPane.setEditable(false);
        logPane.setBackground(new Color(11, 17, 32));
        logPane.setFont(new Font("Consolas", Font.PLAIN, 13));
        logPane.setBorder(new EmptyBorder(6, 8, 6, 8));

        JScrollPane scroll = new JScrollPane(logPane);
        scroll.setBorder(BorderFactory.createLineBorder(BORDER_COLOR));

        container.add(title, BorderLayout.NORTH);
        container.add(scroll, BorderLayout.CENTER);
        return container;
    }

    // --- CÁC HÀM CẬP NHẬT TỪ RMI SERVER ---

    public void updateUIState(boolean[] slots, int cardsInside, int totalTx, Map<String, String> activeCards) {
        SwingUtilities.invokeLater(() -> {
            int occupied = 0;
            for (boolean s : slots) if (s) occupied++;

            lblAvailable.setText((3 - occupied) + " / 3");
            lblOccupied.setText(occupied + " / 3");
            lblCardsInside.setText(cardsInside + " / 3");
            lblTotalTx.setText(String.valueOf(totalTx));

            parkingCanvas.setSlots(slots);

            cardTableModel.setRowCount(0);
            for (Map.Entry<String, String> entry : activeCards.entrySet()) {
                cardTableModel.addRow(new Object[]{entry.getKey(), entry.getValue(), "Đang gửi"});
            }
        });
    }

    // Hiệu ứng sáng đèn Cổng 3 giây (khớp với delay(3000) của Servo)
    public void triggerGateAnimation(boolean isGateIn) {
        SwingUtilities.invokeLater(() -> {
            if (isGateIn) {
                lblGateInStatus.setText("ĐANG MỞ (1.5s)...");
                lblGateInStatus.setForeground(GREEN);
                parkingCanvas.setGateInOpen(true);
            } else {
                lblGateOutStatus.setText("ĐANG MỞ (1.5s)...");
                lblGateOutStatus.setForeground(BLUE);
                parkingCanvas.setGateOutOpen(true);
            }

            Timer t = new Timer(1500, e -> {
                if (isGateIn) {
                    lblGateInStatus.setText("ĐANG ĐÓNG");
                    lblGateInStatus.setForeground(TEXT_MUTED);
                    parkingCanvas.setGateInOpen(false);
                } else {
                    lblGateOutStatus.setText("ĐANG ĐÓNG");
                    lblGateOutStatus.setForeground(TEXT_MUTED);
                    parkingCanvas.setGateOutOpen(false);
                }
            });
            t.setRepeats(false);
            t.start();
        });
    }

    public void addLog(String message) {
        SwingUtilities.invokeLater(() -> {
            Color color = TEXT_MAIN;
            if (message.startsWith("[OPEN_") || message.startsWith("[OK]")) color = GREEN;
            else if (message.startsWith("[DENY_") || message.contains("Không lưu được")) color = RED;
            else if (message.startsWith("[Cảm biến]")) color = BLUE;
            else if (message.startsWith("[Hệ thống]")) color = AMBER;

            StyledDocument doc = logPane.getStyledDocument();
            Style style = logPane.addStyle("LogStyle", null);
            StyleConstants.setForeground(style, color);
            try {
                String time = "[" + LocalTime.now().format(timeFmt) + "] ";
                doc.insertString(doc.getLength(), time + message + "\n", style);
                logPane.setCaretPosition(doc.getLength());
            } catch (BadLocationException ignored) {}
        });
    }

    public void setResetAction(Runnable action) {
        btnReset.addActionListener(e -> action.run());
    }

    // --- PANEL BO GÓC ---
    static class RoundedPanel extends JPanel {
        private int radius;
        private Color bgColor, borderColor;

        public RoundedPanel(int radius, Color bgColor, Color borderColor) {
            this.radius = radius;
            this.bgColor = bgColor;
            this.borderColor = borderColor;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bgColor);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            g2.setColor(borderColor);
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    // --- VẼ SƠ ĐỒ BÃI ĐỖ XE 2D ---
    static class ParkingLotCanvas extends JPanel {
        private boolean[] slots = {false, false, false};
        private boolean gateInOpen = false;
        private boolean gateOutOpen = false;

        public ParkingLotCanvas() {
            setOpaque(false);
        }

        public void setSlots(boolean[] s) {
            System.arraycopy(s, 0, this.slots, 0, 3);
            repaint();
        }

        public void setGateInOpen(boolean open) { this.gateInOpen = open; repaint(); }
        public void setGateOutOpen(boolean open) { this.gateOutOpen = open; repaint(); }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();

            // Nền đường nhựa
            g2.setColor(new Color(15, 23, 42));
            g2.fillRoundRect(0, 0, w, h, 14, 14);

            // Vẽ 3 ô đỗ xe ở nửa trên
            int gap = 22;
            int marginX = 28;
            int slotW = (w - marginX * 2 - gap * 2) / 3;
            int slotH = (int) (h * 0.56);
            int slotY = 20;

            for (int i = 0; i < 3; i++) {
                int x = marginX + i * (slotW + gap);
                boolean occ = slots[i];

                // Khung ô đỗ
                g2.setColor(occ ? new Color(127, 29, 29, 170) : new Color(6, 78, 59, 150));
                g2.fillRoundRect(x, slotY, slotW, slotH, 16, 16);

                g2.setStroke(new BasicStroke(2.2f));
                g2.setColor(occ ? RED : GREEN);
                g2.drawRoundRect(x, slotY, slotW, slotH, 16, 16);

                // Tên ô
                g2.setFont(new Font("Segoe UI", Font.BOLD, 13));
                g2.setColor(TEXT_MAIN);
                String label = "Ô ĐỖ SỐ " + (i + 1);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(label, x + (slotW - fm.stringWidth(label)) / 2, slotY + 24);

                if (occ) {
                    // Vẽ ô tô 2D nhìn từ trên xuống
                    int carW = Math.min(72, slotW - 40);
                    int carH = Math.min(115, slotH - 65);
                    int carX = x + (slotW - carW) / 2;
                    int carY = slotY + 38 + (slotH - 65 - carH) / 2;

                    // Thân xe
                    g2.setColor(new Color(239, 68, 68));
                    g2.fillRoundRect(carX, carY, carW, carH, 18, 18);
                    // Kính lái trước & sau
                    g2.setColor(new Color(15, 23, 42));
                    g2.fillRoundRect(carX + 8, carY + 18, carW - 16, 22, 8, 8);
                    g2.fillRoundRect(carX + 10, carY + carH - 30, carW - 20, 14, 6, 6);
                    // Đèn pha
                    g2.setColor(new Color(253, 224, 71));
                    g2.fillOval(carX + 8, carY + 4, 10, 6);
                    g2.fillOval(carX + carW - 18, carY + 4, 10, 6);

                    g2.setColor(new Color(254, 202, 202));
                    g2.setFont(new Font("Segoe UI", Font.BOLD, 12));
                    String st = "CÓ XE";
                    g2.drawString(st, x + (slotW - g2.getFontMetrics().stringWidth(st)) / 2, slotY + slotH - 12);
                } else {
                    g2.setColor(GREEN);
                    g2.setFont(new Font("Segoe UI", Font.BOLD, 20));
                    String st = "TRỐNG";
                    g2.drawString(st, x + (slotW - g2.getFontMetrics().stringWidth(st)) / 2, slotY + slotH / 2 + 10);
                }
            }

            // Vạch kẻ đường nét đứt ở làn chạy xe
            int roadY = slotY + slotH + (h - (slotY + slotH)) / 2;
            g2.setColor(new Color(71, 85, 105));
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{12f, 10f}, 0f));
            g2.drawLine(30, roadY, w - 30, roadY);

            // Vẽ Cổng VÀO (Trái dưới) & Cổng RA (Phải dưới)
            drawGate(g2, 28, h - 46, "CỔNG VÀO (IN)", gateInOpen, GREEN);
            drawGate(g2, w - 188, h - 46, "CỔNG RA (OUT)", gateOutOpen, BLUE);

            g2.dispose();
        }

        private void drawGate(Graphics2D g2, int x, int y, String text, boolean isOpen, Color openColor) {
            g2.setStroke(new BasicStroke(2f));
            g2.setColor(isOpen ? new Color(openColor.getRed(), openColor.getGreen(), openColor.getBlue(), 60) : new Color(30, 41, 59));
            g2.fillRoundRect(x, y, 160, 32, 10, 10);
            g2.setColor(isOpen ? openColor : BORDER_COLOR);
            g2.drawRoundRect(x, y, 160, 32, 10, 10);

            g2.setFont(new Font("Segoe UI", Font.BOLD, 12));
            g2.setColor(isOpen ? openColor : TEXT_MUTED);
            String label = text + (isOpen ? " • MỞ" : "");
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(label, x + (160 - fm.stringWidth(label)) / 2, y + 21);
        }
    }
}
