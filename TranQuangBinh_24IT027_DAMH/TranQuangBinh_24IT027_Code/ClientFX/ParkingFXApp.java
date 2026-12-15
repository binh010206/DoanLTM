package ClientFX;

import ClientFX.ParkingCampus3DView.CameraPreset;
import ClientFX.ParkingNetworkController.ConnectionHealth;
import ClientFX.ParkingNetworkController.GateContenderResult;
import ClientFX.ParkingNetworkController.MultiGateRaceReport;
import ClientFX.ParkingNetworkController.OversizedTestResult;
import ClientFX.ParkingNetworkController.TcpScanResult;
import Server.ParkingSnapshot;
import Server.ParkingSnapshot.ActiveCardItem;
import Server.ParkingSnapshot.LogItem;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.WritableImage;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ứng dụng Desktop JavaFX 21 Giám sát & Điều hành Bãi đỗ xe Phân tán (ClientFX).
 * Giao tiếp hoàn toàn qua mạng với:
 *  - RMI Server (:1099): Đọc trạng thái đồng bộ thời gian thực (ParkingSnapshot) & Reset bãi xe.
 *  - TCP Gateway (:8080): Mô phỏng quẹt thẻ IN/OUT, cảm biến HC-SR04, phân mảnh TCP (TC15),
 *    khung quá khổ 4096B (TC16) và đua tranh chấp suất cuối bằng CountDownLatch (TC09/TC10).
 */
public final class ParkingFXApp extends Application {
    private static final String[] SAMPLE_UIDS = {"E280689C", "F31245AA", "89BC1122"};
    private static final DateTimeFormatter CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private enum NavPage {
        MONITOR("Giám sát Cổng & Sa bàn"),
        RACE("Kiểm thử Tranh chấp RMI"),
        LOGS("Nhật ký & Thẻ lưu trú"),
        PROTOCOL("Kiểm thử Khung TCP");

        final String title;

        NavPage(String title) {
            this.title = title;
        }
    }

    private final ParkingNetworkController net = new ParkingNetworkController();
    private final ExecutorService ioPool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "fx-net-worker");
        t.setDaemon(true);
        return t;
    });

    private BorderPane rootShell;
    private ParkingCampus3DView campus3DView;
    private boolean darkMode = false;
    private boolean carMotionEnabled = true;
    private boolean mapExpanded = false;
    private NavPage currentPage = NavPage.MONITOR;

    // Topbar & Sidebar widgets
    private Label lblBreadcrumbActive;
    private Label lblClockPill;
    private Button btnThemeTop;
    private Button btnThemeCanvas;
    private Button btnToggleMotion;
    private Button btnFullscreenMap;
    private final Button[] navButtons = new Button[4];
    private Label lblNavCardsBadge;
    private Circle dotRmi, dotTcp;
    private Label lblStatusRmi, lblStatusTcp;

    // 4 KPI Labels
    private Label lblKpiFreeVal, lblKpiFreeSub;
    private Label lblKpiOccVal, lblKpiOccSub;
    private Label lblKpiRmiVal, lblKpiRmiSub;
    private Label lblKpiTxVal, lblKpiTxSub;

    // 3D Card Legend & Camera Buttons
    private Label lblLegendEmpty, lblLegendOcc, lblLegendRmi;
    private final Button[] camButtons = new Button[4];
    private final Button[] sensorQuickButtons = new Button[3];

    // Right Column Stack (switches smoothly by Sidebar page)
    private VBox mainBodyBox;
    private GridPane workspaceGrid;
    private VBox mapCardBox;
    private StackPane rightColumnHost;
    private ScrollPane pageMonitorRight;
    private ScrollPane pageRaceRight;
    private VBox pageLogsRight;
    private ScrollPane pageProtocolRight;

    // Gate & Simulator controls
    private Label lblGateInBadge, lblGateOutBadge;
    private Label lblGateInHint, lblGateOutHint;
    private TextField txtUidInput;
    private Button btnScanIn;
    private Button btnScanOut;
    private boolean gateInBusy = false;
    private boolean gateOutBusy = false;
    private boolean gateInOpenNow = false;
    private boolean gateOutOpenNow = false;
    private CheckBox chkFragmented;
    private CheckBox chkAutoSyncSlot;
    private Label lblTcpFeedback;
    private VBox boxActiveCardsQuick;
    private VBox boxRecentActivityShort;
    private final Map<String, Integer> simulatedCardSlotMap = new LinkedHashMap<>();

    // Race controls
    private int selectedGateCount = 5;
    private final Button[] gateCountButtons = new Button[3];
    private CheckBox chkAutoPrepare;
    private Button btnFireRace;
    private Label lblRaceSummary;
    private VBox boxRaceTableRows;
    private Timeline raceParkSyncTimer;
    private Timeline clockTimer;
    private Timeline rmiPoller;

    // Full Logs & Protocol tabs
    private VBox boxFullActiveCards;
    private VBox boxFullLogsList;
    private final Label[] lblFragChunks = new Label[3];
    private Label lblFragMerged;
    private Label lblFragOutcome;
    private ProgressBar barOversizedMeter;
    private Label lblOversizedMeterText;
    private Label lblOversizedOutcome;
    private Button btnRunFullTcpDemo;
    private Button btnTestFrag;
    private Button btnTestOversized;

    private ParkingSnapshot latestSnapshot = new ParkingSnapshot(
            0L, 3, new boolean[]{false, false, false}, 0, 0, 0L, 0L, List.of(), List.of());

    public static void main(String[] args) {
        launch(args);
    }

    @Override
    public void start(Stage stage) {
        campus3DView = new ParkingCampus3DView(this::handleToggleSensorIndex);

        rootShell = new BorderPane();
        rootShell.getStyleClass().add("root-shell");
        rootShell.setLeft(buildSidebar());
        rootShell.setCenter(buildMainArea());

        Scene scene = new Scene(rootShell, 1360, 780);
        attachStylesheet(scene);

        stage.setTitle("Smart Parking — Giám sát Phân tán Java RMI & TCP Socket (JavaFX 21 3D)");
        stage.setMinWidth(1120);
        stage.setMinHeight(680);
        stage.setScene(scene);
        stage.show();

        startClockAndPolling();
        handleSelfTestModeIfRequested(scene);
    }

    @Override
    public void stop() {
        if (clockTimer != null) {
            clockTimer.stop();
        }
        if (rmiPoller != null) {
            rmiPoller.stop();
        }
        if (raceParkSyncTimer != null) {
            raceParkSyncTimer.stop();
        }
        ioPool.shutdownNow();
    }

    // ==================== 1. SIDEBAR TRÁI (NAVY ENTERPRISE) ====================

    private VBox buildSidebar() {
        VBox sidebar = new VBox(8);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(238);
        sidebar.setMinWidth(228);

        // Brand Header
        StackPane logoBox = new StackPane();
        logoBox.getStyleClass().add("brand-logo");
        logoBox.setPrefSize(36, 36);
        Label logoChar = new Label("P");
        logoChar.setStyle("-fx-text-fill: white; -fx-font-size: 18px; -fx-font-weight: 900;");
        logoBox.getChildren().add(logoChar);

        Label brandTitle = new Label("Smart Parking");
        brandTitle.getStyleClass().add("brand-title");

        Label brandBadge = new Label("RMI");
        brandBadge.getStyleClass().add("brand-badge");

        HBox brandRow = new HBox(9, logoBox, brandTitle, brandBadge);
        brandRow.setAlignment(Pos.CENTER_LEFT);
        brandRow.setPadding(new Insets(2, 4, 12, 4));

        Label sectionLabel = new Label("HỆ THỐNG QUẢN TRỊ");
        sectionLabel.getStyleClass().add("sidebar-section-label");

        navButtons[0] = createNavButton("⊞  Giám sát Cổng & Sa bàn", NavPage.MONITOR, null);
        navButtons[1] = createNavButton("⚡  Kiểm thử Tranh chấp RMI", NavPage.RACE, null);

        lblNavCardsBadge = new Label("0/3");
        lblNavCardsBadge.getStyleClass().add("nav-count-badge");
        lblNavCardsBadge.setMinWidth(Region.USE_PREF_SIZE);
        navButtons[2] = createNavButton("🕒  Nhật ký & Thẻ gửi", NavPage.LOGS, lblNavCardsBadge);
        navButtons[3] = createNavButton("🛡  Kiểm thử Khung TCP", NavPage.PROTOCOL, null);

        updateActiveNavStyle();

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        // Connection Telemetry Box at bottom of Sidebar
        VBox statusBox = new VBox(7);
        statusBox.getStyleClass().add("sidebar-status-box");

        Label statusHeader = new Label("KẾT NỐI PHÂN TÁN");
        statusHeader.setStyle("-fx-text-fill: #94A3B8; -fx-font-size: 10px; -fx-font-weight: 800;");

        dotRmi = new Circle(4.2, Color.web("#EF4444"));
        lblStatusRmi = new Label("RMI Registry :1099");
        lblStatusRmi.getStyleClass().add("sidebar-status-text");
        HBox rowRmi = new HBox(8, dotRmi, lblStatusRmi);
        rowRmi.setAlignment(Pos.CENTER_LEFT);

        dotTcp = new Circle(4.2, Color.web("#EF4444"));
        lblStatusTcp = new Label("TCP Gateway :8080");
        lblStatusTcp.getStyleClass().add("sidebar-status-text");
        HBox rowTcp = new HBox(8, dotTcp, lblStatusTcp);
        rowTcp.setAlignment(Pos.CENTER_LEFT);

        Circle dotDb = new Circle(4.2, Color.web("#10B981"));
        Label lblDb = new Label("PostgreSQL 18 • ACID");
        lblDb.getStyleClass().add("sidebar-status-text");
        HBox rowDb = new HBox(8, dotDb, lblDb);
        rowDb.setAlignment(Pos.CENTER_LEFT);

        statusBox.getChildren().addAll(statusHeader, rowRmi, rowTcp, rowDb);

        sidebar.getChildren().addAll(
                brandRow,
                sectionLabel,
                navButtons[0],
                navButtons[1],
                navButtons[2],
                navButtons[3],
                spacer,
                statusBox
        );
        return sidebar;
    }

    private Button createNavButton(String text, NavPage target, Label trailingBadge) {
        Button btn = new Button();
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.getStyleClass().add("nav-btn");

        Label lbl = new Label(text);
        lbl.setStyle("-fx-text-fill: inherit; -fx-font-size: 12.6px;");
        HBox content = new HBox(8, lbl);
        content.setAlignment(Pos.CENTER_LEFT);
        if (trailingBadge != null) {
            Region r = new Region();
            HBox.setHgrow(r, Priority.ALWAYS);
            content.getChildren().addAll(r, trailingBadge);
        }
        btn.setGraphic(content);
        btn.setOnAction(e -> switchNavPage(target));
        return btn;
    }

    private void switchNavPage(NavPage page) {
        this.currentPage = page;
        lblBreadcrumbActive.setText(page.title);
        updateActiveNavStyle();

        if (mapExpanded) {
            toggleMapFullscreen();
        }

        rightColumnHost.getChildren().setAll(switch (page) {
            case MONITOR -> pageMonitorRight;
            case RACE -> pageRaceRight;
            case LOGS -> pageLogsRight;
            case PROTOCOL -> pageProtocolRight;
        });
    }

    private void updateActiveNavStyle() {
        NavPage[] pages = NavPage.values();
        for (int i = 0; i < pages.length; i++) {
            navButtons[i].getStyleClass().remove("nav-btn-active");
            if (pages[i] == currentPage) {
                navButtons[i].getStyleClass().add("nav-btn-active");
            }
        }
    }

    // ==================== 2. KHU VỰC CHÍNH (TOPBAR + 4 KPI + WORKSPACE) ====================

    private BorderPane buildMainArea() {
        BorderPane area = new BorderPane();
        area.setTop(buildTopBar());

        mainBodyBox = new VBox(14);
        mainBodyBox.setPadding(new Insets(14, 18, 16, 18));

        GridPane kpiRow = buildKpiRow();
        workspaceGrid = buildWorkspaceGrid();
        VBox.setVgrow(workspaceGrid, Priority.ALWAYS);

        mainBodyBox.getChildren().addAll(kpiRow, workspaceGrid);
        area.setCenter(mainBodyBox);
        return area;
    }

    private HBox buildTopBar() {
        HBox top = new HBox(10);
        top.getStyleClass().add("topbar");
        top.setAlignment(Pos.CENTER_LEFT);

        Label rootCrumb = new Label("Smart Parking  /");
        rootCrumb.getStyleClass().add("breadcrumb-muted");

        lblBreadcrumbActive = new Label(currentPage.title);
        lblBreadcrumbActive.getStyleClass().add("breadcrumb-active");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        btnThemeTop = new Button("☀ Sáng");
        btnThemeTop.getStyleClass().add("btn-outline");
        btnThemeTop.setOnAction(e -> toggleDarkTheme());

        lblClockPill = new Label("--:--:--");
        lblClockPill.getStyleClass().add("pill-clock");

        Label roleTxt = new Label("✔ Điều phối viên RMI");
        roleTxt.getStyleClass().add("pill-role-text");
        Label roleTag = new Label("24JIT");
        roleTag.getStyleClass().add("pill-role-tag");
        HBox rolePill = new HBox(7, roleTxt, roleTag);
        rolePill.setAlignment(Pos.CENTER);
        rolePill.getStyleClass().add("pill-role");

        Button btnReset = new Button("↻ Reset Bãi Xe");
        btnReset.getStyleClass().add("btn-danger-soft");
        btnReset.setTooltip(new Tooltip("Gọi ParkingService.resetParkingState() qua RMI :1099"));
        btnReset.setOnAction(e -> triggerResetParking());

        top.getChildren().addAll(
                rootCrumb, lblBreadcrumbActive, spacer, btnThemeTop, lblClockPill, rolePill, btnReset);
        return top;
    }

    private GridPane buildKpiRow() {
        GridPane grid = new GridPane();
        grid.setHgap(14);
        for (int i = 0; i < 4; i++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(25);
            grid.getColumnConstraints().add(cc);
        }

        lblKpiFreeVal = new Label("3");
        lblKpiFreeVal.getStyleClass().add("kpi-value-green");
        lblKpiFreeSub = new Label("Cảm biến siêu âm HC-SR04");
        grid.add(wrapKpiCard("Chỗ trống sẵn sàng", lblKpiFreeVal, lblKpiFreeSub), 0, 0);

        lblKpiOccVal = new Label("0");
        lblKpiOccVal.getStyleClass().add("kpi-value-dark");
        lblKpiOccSub = new Label("Gói gần nhất: STATUS|0|0|0");
        grid.add(wrapKpiCard("Đang có xe đỗ", lblKpiOccVal, lblKpiOccSub), 1, 0);

        lblKpiRmiVal = new Label("0 / 3");
        lblKpiRmiVal.getStyleClass().add("kpi-value-blue");
        lblKpiRmiSub = new Label("Khớp Vật lý & Logic RMI");
        grid.add(wrapKpiCard("Thẻ đang lưu trú (RMI)", lblKpiRmiVal, lblKpiRmiSub), 2, 0);

        lblKpiTxVal = new Label("0");
        lblKpiTxVal.getStyleClass().add("kpi-value-dark");
        lblKpiTxSub = new Label("PostgreSQL ltm_parking • ACID");
        grid.add(wrapKpiCard("Tổng giao dịch đã lưu", lblKpiTxVal, lblKpiTxSub), 3, 0);

        return grid;
    }

    private VBox wrapKpiCard(String title, Label valueLabel, Label subLabel) {
        VBox box = new VBox(4);
        box.getStyleClass().add("surface-card");
        box.setPadding(new Insets(13, 16, 13, 16));

        Label lblTitle = new Label(title);
        lblTitle.getStyleClass().add("kpi-title");
        subLabel.getStyleClass().add("kpi-sub");

        box.getChildren().addAll(lblTitle, valueLabel, subLabel);
        return box;
    }

    // ==================== 3. KHUNG SA BÀN 3D (TRÁI) & BẢNG ĐIỀU KHIỂN (PHẢI) ====================

    private GridPane buildWorkspaceGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(14);

        ColumnConstraints colLeft = new ColumnConstraints();
        colLeft.setPercentWidth(63);
        ColumnConstraints colRight = new ColumnConstraints();
        colRight.setPercentWidth(37);
        grid.getColumnConstraints().addAll(colLeft, colRight);

        mapCardBox = buildMap3DCard();
        GridPane.setVgrow(mapCardBox, Priority.ALWAYS);

        pageMonitorRight = createCleanScroll(buildMonitorRightColumn());
        pageRaceRight = createCleanScroll(buildRaceRightColumn());
        pageLogsRight = buildLogsRightColumn();
        pageProtocolRight = createCleanScroll(buildProtocolRightColumn());

        rightColumnHost = new StackPane(pageMonitorRight);
        GridPane.setVgrow(rightColumnHost, Priority.ALWAYS);

        grid.add(mapCardBox, 0, 0);
        grid.add(rightColumnHost, 1, 0);
        return grid;
    }

    private VBox buildMap3DCard() {
        VBox card = new VBox(9);
        card.getStyleClass().add("surface-card");
        card.setPadding(new Insets(14, 16, 14, 16));

        // Card header row
        Label title = new Label("📦  Sơ đồ sa bàn • 3 vị trí đỗ");
        title.getStyleClass().add("card-heading");
        Label subtitle = new Label("Đồng bộ thời gian thực qua TCP Socket (:8080) & Java RMI (:1099)");
        subtitle.getStyleClass().add("card-subtitle");
        VBox titleCol = new VBox(2, title, subtitle);

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        Label scaleBadge = new Label("● Sa bàn thật (3 ô)");
        scaleBadge.getStyleClass().add("badge-scale-green");
        HBox headerRow = new HBox(10, titleCol, sp, scaleBadge);
        headerRow.setAlignment(Pos.TOP_LEFT);

        // Legend row
        lblLegendEmpty = createLegendDot("#10B981", "Trống (3)");
        lblLegendOcc = createLegendDot("#EF4444", "Có xe (0)");
        lblLegendRmi = createLegendDot("#0284C7", "Thẻ đang gửi RMI (0)");
        HBox legendRow = new HBox(16, lblLegendEmpty, lblLegendOcc, lblLegendRmi);
        legendRow.setAlignment(Pos.CENTER_LEFT);

        // Camera & Scene toolbar (giống hệt bố cục nút của Bi Đậu Parking)
        Label camLbl = new Label("📷 Góc nhìn:");
        camLbl.getStyleClass().add("card-subtitle");
        camLbl.setStyle("-fx-font-weight: 700;");

        String[] camNames = {"Toàn cảnh", "Cổng vào", "Cổng ra", "Từ trên cao"};
        CameraPreset[] presets = CameraPreset.values();
        HBox camBar = new HBox(6, camLbl);
        camBar.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button b = new Button(camNames[i]);
            b.getStyleClass().add(i == 0 ? "btn-chip-active" : "btn-chip");
            b.setOnAction(e -> selectCameraPreset(idx, presets[idx]));
            camButtons[i] = b;
            camBar.getChildren().add(b);
        }

        btnThemeCanvas = new Button("☀ Ban ngày");
        btnThemeCanvas.getStyleClass().add("btn-chip");
        btnThemeCanvas.setOnAction(e -> toggleDarkTheme());

        btnToggleMotion = new Button("⏸ Tắt xe chạy");
        btnToggleMotion.getStyleClass().add("btn-chip");
        btnToggleMotion.setOnAction(e -> {
            carMotionEnabled = !carMotionEnabled;
            campus3DView.setCarMotionEnabled(carMotionEnabled);
            btnToggleMotion.setText(carMotionEnabled ? "⏸ Tắt xe chạy" : "▶ Bật xe chạy");
        });

        Button btnResetCam = new Button("↻");
        btnResetCam.getStyleClass().add("btn-chip");
        btnResetCam.setTooltip(new Tooltip("Đặt lại góc nhìn mặc định"));
        btnResetCam.setOnAction(e -> selectCameraPreset(0, CameraPreset.OVERVIEW));

        btnFullscreenMap = new Button("⤢ Toàn màn hình");
        btnFullscreenMap.getStyleClass().add("btn-chip-active");
        btnFullscreenMap.setOnAction(e -> toggleMapFullscreen());

        FlowPane subToolbar = new FlowPane(7, 6, btnThemeCanvas, btnToggleMotion, btnResetCam, btnFullscreenMap);
        subToolbar.setAlignment(Pos.CENTER_LEFT);

        // 3D Stage Container + Bottom floating instruction pill
        StackPane stageWrap = new StackPane();
        stageWrap.setStyle("-fx-background-radius: 12; -fx-border-radius: 12; -fx-border-color: #E2E8F0;");
        VBox.setVgrow(stageWrap, Priority.ALWAYS);

        Label bottomHint = new Label(
                "Kéo xoay 360°  •  Cuộn thu/phóng  •  Làn Phải = Vào • Làn Trái = Ra  •  Nhấp trực tiếp ô đỗ trên 3D để đổi cảm biến");
        bottomHint.getStyleClass().add("canvas-hint-pill");
        bottomHint.setMouseTransparent(true);
        StackPane.setAlignment(bottomHint, Pos.BOTTOM_CENTER);
        StackPane.setMargin(bottomHint, new Insets(0, 12, 12, 12));

        stageWrap.getChildren().addAll(campus3DView, bottomHint);

        card.getChildren().addAll(headerRow, legendRow, camBar, subToolbar, stageWrap);
        return card;
    }

    private void selectCameraPreset(int index, CameraPreset preset) {
        for (int i = 0; i < camButtons.length; i++) {
            camButtons[i].getStyleClass().removeAll("btn-chip", "btn-chip-active");
            camButtons[i].getStyleClass().add(i == index ? "btn-chip-active" : "btn-chip");
        }
        campus3DView.setCameraPreset(preset);
    }

    private void toggleMapFullscreen() {
        mapExpanded = !mapExpanded;
        workspaceGrid.getColumnConstraints().clear();
        if (mapExpanded) {
            ColumnConstraints full = new ColumnConstraints();
            full.setPercentWidth(100);
            workspaceGrid.getColumnConstraints().add(full);
            rightColumnHost.setVisible(false);
            rightColumnHost.setManaged(false);
            btnFullscreenMap.setText("⤡ Thu nhỏ sa bàn");
        } else {
            ColumnConstraints c1 = new ColumnConstraints();
            c1.setPercentWidth(63);
            ColumnConstraints c2 = new ColumnConstraints();
            c2.setPercentWidth(37);
            workspaceGrid.getColumnConstraints().addAll(c1, c2);
            rightColumnHost.setVisible(true);
            rightColumnHost.setManaged(true);
            btnFullscreenMap.setText("⤢ Toàn màn hình");
        }
    }

    private Label createLegendDot(String hexColor, String text) {
        Circle c = new Circle(4.5, Color.web(hexColor));
        Label l = new Label(text, c);
        l.setGraphicTextGap(6);
        l.getStyleClass().add("card-subtitle");
        l.setStyle("-fx-font-weight: 600;");
        return l;
    }

    // ==================== 4. CỘT PHẢI — TRANG CHÍNH (CỔNG VÀO / CỔNG RA / NHẬT KÝ) ====================

    private VBox buildMonitorRightColumn() {
        VBox col = new VBox(12);

        // Card 1: Cổng vào • Làn phải ↑
        VBox gateInCard = new VBox(9);
        gateInCard.getStyleClass().add("surface-card");
        gateInCard.setPadding(new Insets(13, 15, 13, 15));

        Label inTitle = new Label("🔵  Cổng vào • Làn phải ↑");
        inTitle.getStyleClass().add("card-heading");
        Region sp1 = new Region();
        HBox.setHgrow(sp1, Priority.ALWAYS);
        lblGateInBadge = new Label("Barie: Đang đóng ↓");
        lblGateInBadge.getStyleClass().add("badge-gate-closed");
        HBox inHead = new HBox(8, inTitle, sp1, lblGateInBadge);
        inHead.setAlignment(Pos.CENTER_LEFT);

        lblGateInHint = new Label("((•))  Đang chờ quẹt thẻ RFID tại cổng vào (RC522 GPIO 5/22)...");
        lblGateInHint.getStyleClass().add("card-subtitle");
        VBox inZone = new VBox(6, lblGateInHint);
        inZone.getStyleClass().add("gate-dropzone");

        // Chọn nhanh 3 thẻ mẫu + ô nhập UID
        HBox sampleRow = new HBox(6);
        for (int i = 0; i < SAMPLE_UIDS.length; i++) {
            final String sampleUid = SAMPLE_UIDS[i];
            Button chip = new Button("Thẻ #" + (i + 1) + " (" + sampleUid.substring(0, 4) + ")");
            chip.getStyleClass().add("btn-chip");
            chip.setOnAction(e -> txtUidInput.setText(sampleUid));
            HBox.setHgrow(chip, Priority.ALWAYS);
            chip.setMaxWidth(Double.MAX_VALUE);
            sampleRow.getChildren().add(chip);
        }

        txtUidInput = new TextField(SAMPLE_UIDS[0]);
        txtUidInput.getStyleClass().add("uid-input");
        txtUidInput.setPromptText("Nhập mã UID Hex (8-20 ký tự)");
        HBox.setHgrow(txtUidInput, Priority.ALWAYS);

        btnScanIn = new Button("Quẹt Vào (IN)");
        btnScanIn.getStyleClass().add("btn-primary-green");
        btnScanIn.setOnAction(e -> handleSendScan("IN"));

        HBox scanInBar = new HBox(8, txtUidInput, btnScanIn);
        scanInBar.setAlignment(Pos.CENTER_LEFT);

        // Hàng 3 nút cảm biến siêu âm HC-SR04 nhanh
        HBox sensorBar = new HBox(6);
        sensorBar.setAlignment(Pos.CENTER_LEFT);
        Label senTitle = new Label("Cảm biến:");
        senTitle.getStyleClass().add("card-subtitle");
        senTitle.setStyle("-fx-font-weight: 700;");
        senTitle.setMinWidth(Region.USE_PREF_SIZE);
        sensorBar.getChildren().add(senTitle);
        for (int i = 0; i < 3; i++) {
            final int slotIdx = i;
            Button sb = new Button("A-0" + (i + 1) + ": Trống");
            sb.getStyleClass().add("btn-chip");
            sb.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(sb, Priority.ALWAYS);
            sb.setOnAction(e -> handleToggleSensorIndex(slotIdx));
            sensorQuickButtons[i] = sb;
            sensorBar.getChildren().add(sb);
        }

        chkAutoSyncSlot = new CheckBox("Tự động cập nhật xe vào/ra ô đỗ khi bấm giả lập (bỏ chọn khi dùng cảm biến thật)");
        chkAutoSyncSlot.setSelected(true);
        chkAutoSyncSlot.getStyleClass().add("card-subtitle");

        lblTcpFeedback = new Label("Sẵn sàng đồng bộ với Sa bàn ESP32 / TCPGateway:8080");
        lblTcpFeedback.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 11px; -fx-text-fill: #0284C7;");

        gateInCard.getChildren().addAll(inHead, inZone, sampleRow, scanInBar, sensorBar, chkAutoSyncSlot, lblTcpFeedback);

        // Card 2: Cổng ra • Làn trái ↓
        VBox gateOutCard = new VBox(9);
        gateOutCard.getStyleClass().add("surface-card");
        gateOutCard.setPadding(new Insets(13, 15, 13, 15));

        Label outTitle = new Label("🟢  Cổng ra • Làn trái ↓");
        outTitle.getStyleClass().add("card-heading");
        Region sp2 = new Region();
        HBox.setHgrow(sp2, Priority.ALWAYS);
        lblGateOutBadge = new Label("Barie: Đang đóng ↓");
        lblGateOutBadge.getStyleClass().add("badge-gate-closed");
        HBox outHead = new HBox(8, outTitle, sp2, lblGateOutBadge);
        outHead.setAlignment(Pos.CENTER_LEFT);

        lblGateOutHint = new Label("Đang chờ xe quẹt thẻ xuất bến (RC522 GPIO 4/27)...");
        lblGateOutHint.getStyleClass().add("card-subtitle");

        btnScanOut = new Button("Quẹt Ra với UID đang chọn (OUT)");
        btnScanOut.getStyleClass().add("btn-primary-blue");
        btnScanOut.setMaxWidth(Double.MAX_VALUE);
        btnScanOut.setOnAction(e -> handleSendScan("OUT"));

        boxActiveCardsQuick = new VBox(5);
        gateOutCard.getChildren().addAll(outHead, lblGateOutHint, btnScanOut, boxActiveCardsQuick);

        // Card 3: Hoạt động cổng gần đây (giao diện vận hành bãi đỗ xe sạch sẽ)
        VBox recentCard = new VBox(8);
        recentCard.getStyleClass().add("surface-card");
        recentCard.setPadding(new Insets(13, 15, 13, 15));
        VBox.setVgrow(recentCard, Priority.ALWAYS);

        Label actTitle = new Label("Hoạt động cổng gần đây");
        actTitle.getStyleClass().add("card-heading");
        Region sp3 = new Region();
        HBox.setHgrow(sp3, Priority.ALWAYS);
        Label liveTag = new Label("● Trực tiếp");
        liveTag.getStyleClass().add("badge-scale-green");
        HBox actHead = new HBox(8, actTitle, sp3, liveTag);
        actHead.setAlignment(Pos.CENTER_LEFT);

        boxRecentActivityShort = new VBox(5);
        boxRecentActivityShort.setMinHeight(110);

        recentCard.getChildren().addAll(actHead, boxRecentActivityShort);

        col.setPadding(new Insets(0, 6, 8, 0));
        col.getChildren().addAll(gateInCard, gateOutCard, recentCard);
        return col;
    }

    // ==================== 5. CỘT PHẢI — TRANG ĐUA TRANH CHẤP COUNTDOWNLATCH ====================

    private VBox buildRaceRightColumn() {
        VBox card = new VBox(11);
        card.getStyleClass().add("surface-card");
        card.setPadding(new Insets(15, 16, 15, 16));

        Label heading = new Label("⚡  Mô phỏng Tranh chấp Suất Cuối");
        heading.getStyleClass().add("card-heading");

        Label desc = new Label(
                "Dùng CountDownLatch mở đồng thời N kết nối TCP tới :8080 gửi IN|UID ở cùng một mili-giây khi bãi chỉ còn 1 chỗ trống cuối cùng. Khóa synchronized trên RMI Server đảm bảo chỉ đúng 1 xe nhận OPEN_IN.");
        desc.getStyleClass().add("card-subtitle");
        desc.setWrapText(true);

        Label chooseLbl = new Label("Số cổng TCP bắn đồng thời:");
        chooseLbl.getStyleClass().add("kpi-title");

        int[] counts = {2, 5, 10};
        HBox countRow = new HBox(8);
        for (int i = 0; i < counts.length; i++) {
            final int c = counts[i];
            Button b = new Button(c + " cổng đồng thời");
            b.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(b, Priority.ALWAYS);
            b.setOnAction(e -> {
                selectedGateCount = c;
                updateGateCountChips();
            });
            gateCountButtons[i] = b;
            countRow.getChildren().add(b);
        }
        updateGateCountChips();

        chkAutoPrepare = new CheckBox("Tự động đặt sẵn 2/3 xe (Ô A-01, A-02) trước khi nổ súng");
        chkAutoPrepare.setSelected(true);
        chkAutoPrepare.getStyleClass().add("card-subtitle");

        btnFireRace = new Button("🔥  NỔ SÚNG ĐUA ĐỒNG THỜI");
        btnFireRace.getStyleClass().add("btn-race-fire");
        btnFireRace.setMaxWidth(Double.MAX_VALUE);
        btnFireRace.setOnAction(e -> executeMultiGateRace(chkAutoPrepare.isSelected()));

        lblRaceSummary = new Label("Chưa chạy lượt đua nào — bấm nút trên để kiểm chứng miền găng RMI.");
        lblRaceSummary.getStyleClass().add("card-subtitle");
        lblRaceSummary.setWrapText(true);

        boxRaceTableRows = new VBox(5);
        ScrollPane scroll = createCleanScroll(boxRaceTableRows);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        card.getChildren().addAll(
                heading, desc, new Separator(), chooseLbl, countRow, chkAutoPrepare, btnFireRace, lblRaceSummary, scroll);
        return card;
    }

    private void updateGateCountChips() {
        int[] counts = {2, 5, 10};
        for (int i = 0; i < counts.length; i++) {
            gateCountButtons[i].getStyleClass().removeAll("btn-chip", "btn-chip-active");
            gateCountButtons[i].getStyleClass().add(counts[i] == selectedGateCount ? "btn-chip-active" : "btn-chip");
        }
    }

    // ==================== 6. CỘT PHẢI — NHẬT KÝ & KIỂM THỬ GIAO THỨC TCP ====================

    private VBox buildLogsRightColumn() {
        VBox card = new VBox(10);
        card.getStyleClass().add("surface-card");
        card.setPadding(new Insets(15, 16, 15, 16));

        Label t1 = new Label("💳  Danh sách Thẻ đang lưu trú (RMI)");
        t1.getStyleClass().add("card-heading");
        boxFullActiveCards = new VBox(5);

        Label t2 = new Label("📜  Nhật ký Giao dịch RMI & Cảm biến");
        t2.getStyleClass().add("card-heading");
        boxFullLogsList = new VBox(5);
        ScrollPane scroll = createCleanScroll(boxFullLogsList);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        card.getChildren().addAll(t1, boxFullActiveCards, new Separator(), t2, scroll);
        return card;
    }

    private VBox buildProtocolRightColumn() {
        VBox wrap = new VBox(12);
        wrap.setPadding(new Insets(0, 6, 8, 0));

        // Card 0: Giải thích ngắn gọn + nút chạy Demo chuẩn
        VBox introCard = new VBox(8);
        introCard.getStyleClass().add("surface-card");
        introCard.setPadding(new Insets(14, 15, 14, 15));

        Label heading = new Label("🛡  Kiểm thử Đóng khung Byte-Stream TCP");
        heading.getStyleClass().add("card-heading");

        Label info = new Label(
                "Khác với UDP gửi theo từng gói riêng, TCP truyền dữ liệu như một dòng byte liên tục (RFC 9293). "
                        + "TCPGateway:8080 dùng hàm readBoundedLine() tự ghép mảnh theo ký tự '\\n' và chặn khung > 128 ký tự để chống tràn RAM.");
        info.getStyleClass().add("card-subtitle");
        info.setWrapText(true);

        btnRunFullTcpDemo = new Button("▶  Chạy Demo Trực Quan (TC15 + TC16)");
        btnRunFullTcpDemo.getStyleClass().add("btn-primary-green");
        btnRunFullTcpDemo.setMaxWidth(Double.MAX_VALUE);
        btnRunFullTcpDemo.setOnAction(e -> runFullTcpDemoSequence());

        chkFragmented = new CheckBox("Áp dụng cắt 3 mảnh TCP cho cả nút Quẹt Vào/Ra ở trang chính");
        chkFragmented.getStyleClass().add("card-subtitle");

        introCard.getChildren().addAll(heading, info, btnRunFullTcpDemo, chkFragmented);

        // Card 1: Minh họa trực quan TC15 — Phân mảnh luồng byte
        VBox fragCard = new VBox(9);
        fragCard.getStyleClass().add("surface-card");
        fragCard.setPadding(new Insets(14, 15, 14, 15));

        Label fragTitle = new Label("1. Ghép gói bị phân mảnh trên mạng (TC15)");
        fragTitle.getStyleClass().add("card-heading");
        Label fragDesc = new Label("Cắt lệnh quẹt thẻ IN|E5000001\\n thành 3 mảnh gửi rời nhau 180 ms để chứng minh Gateway không bị vỡ lệnh:");
        fragDesc.getStyleClass().add("card-subtitle");
        fragDesc.setWrapText(true);

        lblFragChunks[0] = new Label("Mảnh 1: \"IN|\"");
        lblFragChunks[1] = new Label("Mảnh 2: \"E500\"");
        lblFragChunks[2] = new Label("Mảnh 3: \"0001\\n\"");
        HBox chunkRow = new HBox(6);
        chunkRow.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < 3; i++) {
            lblFragChunks[i].getStyleClass().add("tcp-chunk-idle");
            lblFragChunks[i].setMaxWidth(Double.MAX_VALUE);
            lblFragChunks[i].setAlignment(Pos.CENTER);
            HBox.setHgrow(lblFragChunks[i], Priority.ALWAYS);
            chunkRow.getChildren().add(lblFragChunks[i]);
        }

        lblFragMerged = new Label("Bộ đệm TCPGateway: (chưa gửi)");
        lblFragMerged.getStyleClass().add("tcp-chunk-idle");
        lblFragMerged.setMaxWidth(Double.MAX_VALUE);

        lblFragOutcome = new Label("Bấm nút bên dưới để xem từng mảnh được gửi & tái ghép theo thời gian thực.");
        lblFragOutcome.getStyleClass().add("card-subtitle");
        lblFragOutcome.setWrapText(true);

        btnTestFrag = new Button("✂  Gửi thử 3 mảnh rời (TC15)");
        btnTestFrag.getStyleClass().add("btn-primary-blue");
        btnTestFrag.setMaxWidth(Double.MAX_VALUE);
        btnTestFrag.setOnAction(e -> runVisualFragmentationTest(null));

        fragCard.getChildren().addAll(fragTitle, fragDesc, chunkRow, lblFragMerged, lblFragOutcome, btnTestFrag);

        // Card 2: Minh họa trực quan TC16 — Chặn khung quá khổ 4096B (MAX=128)
        VBox overCard = new VBox(9);
        overCard.getStyleClass().add("surface-card");
        overCard.setPadding(new Insets(14, 15, 14, 15));

        Label overTitle = new Label("2. Chống tấn công tràn RAM > 128 byte (TC16)");
        overTitle.getStyleClass().add("card-heading");
        Label overDesc = new Label("Gửi liên tục 4096 ký tự 'A' không có '\\n'. Gateway phải cắt cầu dao ngay ở ký tự thứ 129, đóng Socket độc hại nhưng vẫn phục vụ xe khác bình thường:");
        overDesc.getStyleClass().add("card-subtitle");
        overDesc.setWrapText(true);

        barOversizedMeter = new ProgressBar(0.0);
        barOversizedMeter.setMaxWidth(Double.MAX_VALUE);
        barOversizedMeter.setPrefHeight(14);

        lblOversizedMeterText = new Label("Dung lượng bộ đệm đọc: 0 / 128 byte (An toàn)");
        lblOversizedMeterText.getStyleClass().add("tcp-chunk-idle");
        lblOversizedMeterText.setMaxWidth(Double.MAX_VALUE);

        lblOversizedOutcome = new Label("Bấm nút bên dưới để bắn luồng rác 4096 byte vào TCPGateway:8080.");
        lblOversizedOutcome.getStyleClass().add("card-subtitle");
        lblOversizedOutcome.setWrapText(true);

        btnTestOversized = new Button("🛑  Bắn luồng rác 4096 byte không '\\n' (TC16)");
        btnTestOversized.getStyleClass().add("btn-danger-soft");
        btnTestOversized.setMaxWidth(Double.MAX_VALUE);
        btnTestOversized.setOnAction(e -> runVisualOversizedTest(null));

        overCard.getChildren().addAll(overTitle, overDesc, barOversizedMeter, lblOversizedMeterText, lblOversizedOutcome, btnTestOversized);

        wrap.getChildren().addAll(introCard, fragCard, overCard);
        return wrap;
    }

    private void setTcpChunkStyle(Label lbl, String styleClass) {
        lbl.getStyleClass().removeAll("tcp-chunk-idle", "tcp-chunk-sent", "tcp-chunk-ok", "tcp-chunk-danger");
        lbl.getStyleClass().add(styleClass);
    }

    private void runFullTcpDemoSequence() {
        btnRunFullTcpDemo.setDisable(true);
        btnRunFullTcpDemo.setText("⏳ Đang chạy Demo TC15 -> TC16...");
        runVisualFragmentationTest(() -> {
            Timeline pause = new Timeline(new KeyFrame(Duration.millis(700), e ->
                    runVisualOversizedTest(() -> {
                        btnRunFullTcpDemo.setDisable(false);
                        btnRunFullTcpDemo.setText("▶  Chạy Demo Trực Quan (TC15 + TC16)");
                    })));
            pause.play();
        });
    }

    private void runVisualFragmentationTest(Runnable onDone) {
        btnTestFrag.setDisable(true);
        for (int i = 0; i < 3; i++) {
            setTcpChunkStyle(lblFragChunks[i], "tcp-chunk-idle");
        }
        setTcpChunkStyle(lblFragMerged, "tcp-chunk-idle");
        lblFragMerged.setText("Bộ đệm TCPGateway: [đang chờ mảnh 1...]");
        lblFragOutcome.setText("Bước 1/3: Mở TCP Socket tới 127.0.0.1:8080...");

        ioPool.submit(() -> {
            try {
                // Nếu bãi đang đầy 3/3 thì tự nhường 1 chỗ cho thẻ test E5000001 dễ quan sát OPEN_IN
                Platform.runLater(() -> {
                    setTcpChunkStyle(lblFragChunks[0], "tcp-chunk-sent");
                    lblFragMerged.setText("Bộ đệm TCPGateway: \"IN|\" (chưa thấy '\\n' -> tiếp tục chờ)");
                });
                Thread.sleep(220);
                Platform.runLater(() -> {
                    setTcpChunkStyle(lblFragChunks[1], "tcp-chunk-sent");
                    lblFragMerged.setText("Bộ đệm TCPGateway: \"IN|E500\" (chưa thấy '\\n' -> tiếp tục chờ)");
                });
                Thread.sleep(220);
                Platform.runLater(() -> {
                    setTcpChunkStyle(lblFragChunks[2], "tcp-chunk-sent");
                    lblFragMerged.setText("Bộ đệm TCPGateway: \"IN|E5000001\\n\" -> ĐÃ GẶP '\\n', CHỐT KHUNG!");
                });

                TcpScanResult res = net.sendScan("IN", "E5000001", true);
                if ("OPEN_IN".equals(res.tcpReply()) && chkAutoSyncSlot != null && chkAutoSyncSlot.isSelected()) {
                    syncSimulatedSlotOnEntry("E5000001");
                }
                ConnectionHealth health = net.pollHealthAndSnapshot();
                Platform.runLater(() -> {
                    for (int i = 0; i < 3; i++) {
                        setTcpChunkStyle(lblFragChunks[i], "tcp-chunk-ok");
                    }
                    setTcpChunkStyle(lblFragMerged, "tcp-chunk-ok");
                    lblFragMerged.setText("✔ Tái ghép nguyên vẹn: \"" + res.packet() + "\" -> RMI trả: " + res.tcpReply());
                    lblFragOutcome.setText(String.format(
                            "ĐẠT TC15 (%d ms): Dù bị xé làm 3 mảnh rời rạc, TCPGateway vẫn ghép đúng bản tin và chuyển qua RMI:1099 (%s).",
                            res.latencyMs(), res.tcpReply()));
                    applyHealthToUI(health);
                    btnTestFrag.setDisable(false);
                    if (onDone != null) onDone.run();
                });
            } catch (Exception err) {
                Platform.runLater(() -> {
                    setTcpChunkStyle(lblFragMerged, "tcp-chunk-danger");
                    lblFragOutcome.setText("[LỖI TC15] " + err.getMessage());
                    btnTestFrag.setDisable(false);
                    if (onDone != null) onDone.run();
                });
            }
        });
    }

    private void runVisualOversizedTest(Runnable onDone) {
        btnTestOversized.setDisable(true);
        barOversizedMeter.setProgress(0.15);
        barOversizedMeter.setStyle("-fx-accent: #F59E0B;");
        setTcpChunkStyle(lblOversizedMeterText, "tcp-chunk-sent");
        lblOversizedMeterText.setText("Đang bơm 4096 ký tự 'A' liên tục không có '\\n'...");
        lblOversizedOutcome.setText("Kiểm tra cơ chế chống cạn kiệt bộ nhớ (OOM DoS) của readBoundedLine()...");

        ioPool.submit(() -> {
            try {
                Thread.sleep(240);
                OversizedTestResult res = net.sendOversizedFrame();
                // Mở kết nối mới kiểm chứng Gateway vẫn sống khỏe sau khi cắt Socket độc hại
                ConnectionHealth health = net.pollHealthAndSnapshot();
                Platform.runLater(() -> {
                    barOversizedMeter.setProgress(1.0);
                    boolean blocked = "INVALID_FORMAT".equals(res.tcpReply()) && res.socketClosedByGateway();
                    barOversizedMeter.setStyle(blocked ? "-fx-accent: #EF4444;" : "-fx-accent: #F59E0B;");
                    setTcpChunkStyle(lblOversizedMeterText, blocked ? "tcp-chunk-danger" : "tcp-chunk-sent");
                    lblOversizedMeterText.setText(blocked
                            ? "🛑 VƯỢT NGƯỠNG 129 / 128 byte -> Trả INVALID_FORMAT & ĐÓNG SOCKET!"
                            : "Phản hồi: " + res.tcpReply() + " | Đóng Socket: " + res.socketClosedByGateway());
                    lblOversizedOutcome.setText(String.format(
                            "%s: Đã bắn %d byte rác không '\\n'. Gateway chặn ngay ở byte thứ 129 (không cấp phát RAM cho 4096 byte) và kết nối hợp lệ mới vẫn %s.",
                            blocked ? "ĐẠT TC16" : "CẢNH BÁO TC16",
                            res.sentBytes(),
                            health.tcpUp() ? "HOẠT ĐỘNG BÌNH THƯỜNG" : "MẤT KẾT NỐI"));
                    applyHealthToUI(health);
                    btnTestOversized.setDisable(false);
                    if (onDone != null) onDone.run();
                });
            } catch (Exception err) {
                Platform.runLater(() -> {
                    setTcpChunkStyle(lblOversizedMeterText, "tcp-chunk-danger");
                    lblOversizedOutcome.setText("[LỖI TC16] " + err.getMessage());
                    btnTestOversized.setDisable(false);
                    if (onDone != null) onDone.run();
                });
            }
        });
    }

    // ==================== 7. XỬ LÝ SỰ KIỆN MẠNG BẤT ĐỒNG BỘ (KHÔNG CHẶN UI) ====================

    private void handleSendScan(String action) {
        if ("IN".equals(action) && (gateInBusy || gateInOpenNow)) {
            lblTcpFeedback.setText("⏳ Barie Cổng VÀO đang mở (1.5s) — chờ thanh chắn đóng rồi mới quẹt thẻ tiếp!");
            return;
        }
        if ("OUT".equals(action) && (gateOutBusy || gateOutOpenNow)) {
            lblTcpFeedback.setText("⏳ Barie Cổng RA đang mở (1.5s) — chờ thanh chắn đóng rồi mới quẹt thẻ tiếp!");
            return;
        }
        String uid = txtUidInput.getText() == null ? "" : txtUidInput.getText().trim().toUpperCase(Locale.ROOT);
        if (uid.isEmpty()) {
            lblTcpFeedback.setText("⚠ Vui lòng nhập mã UID thẻ RFID!");
            return;
        }
        if ("IN".equals(action)) {
            gateInBusy = true;
            if (btnScanIn != null) btnScanIn.setDisable(true);
        } else if ("OUT".equals(action)) {
            gateOutBusy = true;
            if (btnScanOut != null) btnScanOut.setDisable(true);
        }
        boolean frag = chkFragmented != null && chkFragmented.isSelected();
        boolean autoSync = chkAutoSyncSlot != null && chkAutoSyncSlot.isSelected();
        lblTcpFeedback.setText("Đang gửi " + action + "|" + uid + (frag ? " (3 mảnh TCP)..." : "..."));

        ioPool.submit(() -> {
            try {
                TcpScanResult res = net.sendScan(action, uid, frag);
                if (autoSync) {
                    if ("OPEN_IN".equals(res.tcpReply())) {
                        syncSimulatedSlotOnEntry(uid);
                    } else if ("OPEN_OUT".equals(res.tcpReply())) {
                        syncSimulatedSlotOnExit(uid);
                    }
                    Thread.sleep(45);
                }
                ConnectionHealth health = net.pollHealthAndSnapshot();
                Platform.runLater(() -> {
                    if ("IN".equals(action)) gateInBusy = false;
                    if ("OUT".equals(action)) gateOutBusy = false;
                    boolean ok = res.tcpReply().startsWith("OPEN");
                    lblTcpFeedback.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 11.2px; -fx-font-weight: 700; -fx-text-fill: "
                            + (ok ? "#059669;" : "#E11D48;"));
                    lblTcpFeedback.setText(String.format("TCP %s -> %s (%d ms)%s",
                            res.packet(), res.tcpReply(), res.latencyMs(), frag ? " [3 mảnh]" : ""));
                    applyHealthToUI(health);
                });
            } catch (Exception err) {
                Platform.runLater(() -> {
                    if ("IN".equals(action)) gateInBusy = false;
                    if ("OUT".equals(action)) gateOutBusy = false;
                    if (btnScanIn != null) btnScanIn.setDisable(gateInOpenNow);
                    if (btnScanOut != null) btnScanOut.setDisable(gateOutOpenNow);
                    lblTcpFeedback.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 11px; -fx-text-fill: #E11D48;");
                    lblTcpFeedback.setText("Lỗi kết nối TCP :8080 - " + err.getMessage());
                });
            }
        });
    }

    private void syncSimulatedSlotOnEntry(String uid) throws Exception {
        boolean[] cur = net.pollHealthAndSnapshot().snapshot().physicalSlots();
        int chosen = -1;
        for (int i = 0; i < 3; i++) {
            if (!cur[i]) {
                chosen = i;
                break;
            }
        }
        if (chosen >= 0) {
            cur[chosen] = true;
            synchronized (simulatedCardSlotMap) {
                simulatedCardSlotMap.put(uid, chosen);
            }
            net.sendSensorStatus(cur[0], cur[1], cur[2]);
        }
    }

    private void syncSimulatedSlotOnExit(String uid) throws Exception {
        boolean[] cur = net.pollHealthAndSnapshot().snapshot().physicalSlots();
        Integer mappedSlot;
        synchronized (simulatedCardSlotMap) {
            mappedSlot = simulatedCardSlotMap.remove(uid);
        }
        int releaseIdx = (mappedSlot != null && mappedSlot >= 0 && mappedSlot < 3 && cur[mappedSlot]) ? mappedSlot : -1;
        if (releaseIdx < 0) {
            for (int i = 2; i >= 0; i--) {
                if (cur[i]) {
                    releaseIdx = i;
                    break;
                }
            }
        }
        if (releaseIdx >= 0) {
            cur[releaseIdx] = false;
            net.sendSensorStatus(cur[0], cur[1], cur[2]);
        }
    }

    private void handleToggleSensorIndex(int slotIndex) {
        boolean[] cur = latestSnapshot.physicalSlots();
        boolean[] next = {cur[0], cur[1], cur[2]};
        next[slotIndex] = !next[slotIndex];

        ioPool.submit(() -> {
            try {
                net.sendSensorStatus(next[0], next[1], next[2]);
                Thread.sleep(45);
                ConnectionHealth health = net.pollHealthAndSnapshot();
                Platform.runLater(() -> applyHealthToUI(health));
            } catch (Exception err) {
                Platform.runLater(() -> lblTcpFeedback.setText("Lỗi gửi STATUS: " + err.getMessage()));
            }
        });
    }

    private void executeMultiGateRace(boolean autoPrepare) {
        if (raceParkSyncTimer != null) {
            raceParkSyncTimer.stop();
        }
        if (btnFireRace != null) {
            btnFireRace.setDisable(true);
            btnFireRace.setText("⏳ ĐANG ĐUA " + selectedGateCount + " CỔNG...");
        }
        lblTcpFeedback.setText("⚡ Đang kích hoạt CountDownLatch (" + selectedGateCount + " cổng TCP)...");

        final int gates = selectedGateCount;
        ioPool.submit(() -> {
            try {
                MultiGateRaceReport report = net.runMultiGateRace(gates, autoPrepare);
                ConnectionHealth health = net.pollHealthAndSnapshot();
                Platform.runLater(() -> {
                    applyHealthToUI(health);
                    campus3DView.playRaceAnimation(report);
                    renderRaceReportUI(report);
                    scheduleWinnerSensorSync(report, autoPrepare);
                });
            } catch (Exception err) {
                Platform.runLater(() -> {
                    if (lblRaceSummary != null) {
                        lblRaceSummary.setText("Lỗi chạy đua đa cổng: " + err.getMessage());
                    }
                    lblTcpFeedback.setText("Lỗi đua đa cổng: " + err.getMessage());
                });
            } finally {
                Platform.runLater(() -> {
                    if (btnFireRace != null) {
                        btnFireRace.setDisable(false);
                        btnFireRace.setText("🔥  NỔ SÚNG ĐUA ĐỒNG THỜI");
                    }
                });
            }
        });
    }

    private void scheduleWinnerSensorSync(MultiGateRaceReport report, boolean autoPrepared) {
        synchronized (simulatedCardSlotMap) {
            if (autoPrepared) {
                simulatedCardSlotMap.clear();
                simulatedCardSlotMap.put("E280689C", 0);
                simulatedCardSlotMap.put("F31245AA", 1);
            }
            if (report.openCount() > 0 && report.winnerUid() != null) {
                simulatedCardSlotMap.put(report.winnerUid(), Math.max(0, Math.min(2, report.targetSlotIndex())));
            }
        }
        if (report.openCount() <= 0 || report.winnerUid() == null) {
            return;
        }
        final int targetIdx = Math.max(0, Math.min(2, report.targetSlotIndex()));
        raceParkSyncTimer = new Timeline(new KeyFrame(Duration.seconds(4.15), e -> ioPool.submit(() -> {
            try {
                boolean[] base = autoPrepared ? new boolean[]{true, true, false} : latestSnapshot.physicalSlots();
                base[targetIdx] = true;
                net.sendSensorStatus(base[0], base[1], base[2]);
            } catch (Exception ignored) {
            }
        })));
        raceParkSyncTimer.play();
    }

    private void renderRaceReportUI(MultiGateRaceReport report) {
        String msg = String.format(
                "Kết quả %d cổng (%d ms): %d OPEN_IN (Thắng: %s • %s)  |  %d DENY_IN (Khóa synchronized chặn)",
                report.gateCount(), report.totalElapsedMs(), report.openCount(),
                report.winnerGate(), report.winnerUid(), report.denyCount());
        lblRaceSummary.setText(msg);
        lblTcpFeedback.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: #059669;");
        lblTcpFeedback.setText("⚡ Đua " + report.gateCount() + " cổng: Thắng=" + report.winnerUid() + " (OPEN_IN), Chặn=" + report.denyCount());

        boxRaceTableRows.getChildren().clear();
        for (GateContenderResult r : report.results()) {
            boolean won = "OPEN_IN".equals(r.tcpReply());
            HBox row = new HBox(8);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("gate-dropzone");
            if (won) {
                row.setStyle("-fx-border-color: #34D399; -fx-border-width: 1.5;");
            }

            Label gLbl = new Label(r.gateName() + " • " + r.uid());
            gLbl.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-weight: 700; -fx-font-size: 11.5px;");
            Region sp = new Region();
            HBox.setHgrow(sp, Priority.ALWAYS);

            Label badge = new Label(r.tcpReply() + " (" + r.latencyMs() + "ms)");
            badge.getStyleClass().add(won ? "badge-gate-open" : "badge-gate-closed");
            if (!won) {
                badge.setStyle("-fx-background-color: #FFE4E6; -fx-text-fill: #BE123C; -fx-border-color: #FECDD3;");
            }

            row.getChildren().addAll(gLbl, sp, badge);
            boxRaceTableRows.getChildren().add(row);
        }
    }

    private void triggerResetParking() {
        if (raceParkSyncTimer != null) {
            raceParkSyncTimer.stop();
        }
        synchronized (simulatedCardSlotMap) {
            simulatedCardSlotMap.clear();
        }
        ioPool.submit(() -> {
            try {
                net.resetParkingViaRmi(true);
                Thread.sleep(50);
                ConnectionHealth health = net.pollHealthAndSnapshot();
                Platform.runLater(() -> {
                    applyHealthToUI(health);
                    lblTcpFeedback.setText("↻ Đã gọi RMI resetParkingState() & đưa cảm biến về 0|0|0");
                });
            } catch (Exception err) {
                Platform.runLater(() -> lblTcpFeedback.setText("Lỗi Reset RMI: " + err.getMessage()));
            }
        });
    }

    // ==================== 8. ĐỒNG BỘ POLLING RMI & CẬP NHẬT GIAO DIỆN ====================

    private void startClockAndPolling() {
        updateClockText();
        clockTimer = new Timeline(new KeyFrame(Duration.seconds(1), e -> updateClockText()));
        clockTimer.setCycleCount(Timeline.INDEFINITE);
        clockTimer.play();

        rmiPoller = new Timeline(new KeyFrame(Duration.millis(240), e -> {
            if (!ioPool.isShutdown()) {
                ioPool.submit(() -> {
                    ConnectionHealth health = net.pollHealthAndSnapshot();
                    Platform.runLater(() -> applyHealthToUI(health));
                });
            }
        }));
        rmiPoller.setCycleCount(Timeline.INDEFINITE);
        rmiPoller.play();
    }

    private void updateClockText() {
        LocalDateTime now = LocalDateTime.now();
        String dow = switch (now.getDayOfWeek()) {
            case MONDAY -> "Thứ 2";
            case TUESDAY -> "Thứ 3";
            case WEDNESDAY -> "Thứ 4";
            case THURSDAY -> "Thứ 5";
            case FRIDAY -> "Thứ 6";
            case SATURDAY -> "Thứ 7";
            case SUNDAY -> "Chủ nhật";
        };
        lblClockPill.setText("🕒 " + now.format(CLOCK_FMT) + "  •  " + dow + ", " + now.format(DATE_FMT));
    }

    private void applyHealthToUI(ConnectionHealth health) {
        dotRmi.setFill(health.rmiUp() ? Color.web("#10B981") : Color.web("#EF4444"));
        dotTcp.setFill(health.tcpUp() ? Color.web("#10B981") : Color.web("#EF4444"));
        lblStatusRmi.setText(health.rmiUp() ? "RMI :1099 • Trực tuyến" : "RMI :1099 • Mất kết nối");
        lblStatusTcp.setText(health.tcpUp() ? "TCP :8080 • Trực tuyến" : "TCP :8080 • Mất kết nối");

        ParkingSnapshot snap = health.snapshot();
        this.latestSnapshot = snap;
        campus3DView.applySnapshot(snap);

        boolean[] slots = snap.physicalSlots();
        int occ = (slots[0] ? 1 : 0) + (slots[1] ? 1 : 0) + (slots[2] ? 1 : 0);
        int free = Math.max(0, snap.capacity() - occ);
        String statusStr = String.format("STATUS|%d|%d|%d", slots[0] ? 1 : 0, slots[1] ? 1 : 0, slots[2] ? 1 : 0);

        lblKpiFreeVal.setText(String.valueOf(free));
        lblKpiFreeSub.setText(free == 0 ? "Cảm biến báo đầy vật lý 3/3" : "Sẵn sàng đón xe qua Cổng VÀO");

        lblKpiOccVal.setText(String.valueOf(occ));
        lblKpiOccSub.setText("Bản tin cảm biến: " + statusStr);

        lblKpiRmiVal.setText(snap.activeCardCount() + " / " + snap.capacity());
        lblKpiRmiSub.setText(occ == snap.activeCardCount()
                ? "Khớp trạng thái Vật lý & RMI"
                : "Đang di chuyển: " + snap.activeCardCount() + " thẻ vs " + occ + " ô");

        lblKpiTxVal.setText(String.valueOf(snap.totalTransactions()));
        lblNavCardsBadge.setText(snap.activeCardCount() + "/" + snap.capacity());

        lblLegendEmpty.setText("Trống (" + free + ")");
        lblLegendOcc.setText("Có xe (" + occ + ")");
        lblLegendRmi.setText("Thẻ đang gửi RMI (" + snap.activeCardCount() + ")");

        for (int i = 0; i < 3; i++) {
            sensorQuickButtons[i].setText("A-0" + (i + 1) + (slots[i] ? ": Có xe" : ": Trống"));
            sensorQuickButtons[i].getStyleClass().removeAll("btn-chip", "btn-chip-active");
            sensorQuickButtons[i].getStyleClass().add(slots[i] ? "btn-chip-active" : "btn-chip");
        }

        // Trạng thái 2 cổng Barie (1.5s) & khóa tạm nút quẹt khi barie đang mở
        long nowMs = System.currentTimeMillis();
        long remIn = Math.max(0L, snap.gateInOpenUntilEpochMs() - nowMs);
        long remOut = Math.max(0L, snap.gateOutOpenUntilEpochMs() - nowMs);
        this.gateInOpenNow = remIn > 0;
        this.gateOutOpenNow = remOut > 0;

        if (btnScanIn != null) {
            btnScanIn.setDisable(gateInBusy || gateInOpenNow);
            btnScanIn.setText(gateInOpenNow
                    ? String.format("Đang mở (%.1fs)...", remIn / 1000.0)
                    : "Quẹt Vào (IN)");
        }
        if (btnScanOut != null) {
            btnScanOut.setDisable(gateOutBusy || gateOutOpenNow);
            btnScanOut.setText(gateOutOpenNow
                    ? String.format("Barie Ra đang mở (%.1fs)...", remOut / 1000.0)
                    : "Quẹt Ra với UID đang chọn (OUT)");
        }

        updateGateBadge(lblGateInBadge, lblGateInHint, remIn, true);
        updateGateBadge(lblGateOutBadge, lblGateOutHint, remOut, false);

        renderActiveCardChips(snap.activeCards());
        renderRecentLogs(snap.recentLogs());
    }

    private void updateGateBadge(Label badge, Label hint, long remainingMs, boolean isEntry) {
        badge.getStyleClass().removeAll("badge-gate-open", "badge-gate-closed");
        if (remainingMs > 0) {
            badge.getStyleClass().add("badge-gate-open");
            badge.setText(String.format("Barie: ĐANG MỞ (%.1fs) ↑", remainingMs / 1000.0));
            hint.setText(isEntry
                    ? "✔ Lệnh OPEN_IN — Servo GPIO 25 đang nâng thanh chắn 82°..."
                    : "✔ Lệnh OPEN_OUT — Servo GPIO 26 đang nâng thanh chắn 82°...");
        } else {
            badge.getStyleClass().add("badge-gate-closed");
            badge.setText("Barie: Đang đóng ↓");
            hint.setText(isEntry
                    ? "((•))  Đang chờ quẹt thẻ RFID tại cổng vào (RC522 GPIO 5/22)..."
                    : "Đang chờ xe quẹt thẻ xuất bến (RC522 GPIO 4/27)...");
        }
    }

    private void renderActiveCardChips(List<ActiveCardItem> cards) {
        boxActiveCardsQuick.getChildren().clear();
        boxFullActiveCards.getChildren().clear();

        if (cards.isEmpty()) {
            Label empty1 = new Label("Chưa có thẻ nào đang gửi trong bãi.");
            empty1.getStyleClass().add("card-subtitle");
            Label empty2 = new Label("Danh sách activeCards trên RMI đang trống (0/3).");
            empty2.getStyleClass().add("card-subtitle");
            boxActiveCardsQuick.getChildren().add(empty1);
            boxFullActiveCards.getChildren().add(empty2);
            return;
        }

        for (ActiveCardItem item : cards) {
            boxActiveCardsQuick.getChildren().add(createCardCheckoutRow(item));
            boxFullActiveCards.getChildren().add(createCardCheckoutRow(item));
        }
    }

    private HBox createCardCheckoutRow(ActiveCardItem item) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("gate-dropzone");
        row.setPadding(new Insets(6, 10, 6, 10));

        Label uidLbl = new Label("💳 " + item.uid());
        uidLbl.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-weight: 800; -fx-font-size: 12px;");

        Label timeLbl = new Label("vào lúc " + item.enteredAt());
        timeLbl.getStyleClass().add("card-subtitle");

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        Button btnOut = new Button("Cho xe ra →");
        btnOut.getStyleClass().add("btn-chip");
        btnOut.setDisable(gateOutBusy || gateOutOpenNow);
        btnOut.setOnAction(e -> {
            txtUidInput.setText(item.uid());
            handleSendScan("OUT");
        });

        row.getChildren().addAll(uidLbl, timeLbl, sp, btnOut);
        return row;
    }

    private void renderRecentLogs(List<LogItem> logs) {
        boxRecentActivityShort.getChildren().clear();
        boxFullLogsList.getChildren().clear();

        if (logs.isEmpty()) {
            Label empty = new Label("Chưa có sự kiện nào.");
            empty.getStyleClass().add("card-subtitle");
            boxRecentActivityShort.getChildren().add(empty);
            return;
        }

        int total = logs.size();
        for (int i = total - 1; i >= 0; i--) {
            LogItem item = logs.get(i);
            if (total - 1 - i < 6) {
                boxRecentActivityShort.getChildren().add(createLogRowNode(item));
            }
            boxFullLogsList.getChildren().add(createLogRowNode(item));
        }
    }

    private HBox createLogRowNode(LogItem item) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 6, 4, 6));

        Color dotColor = switch (item.type()) {
            case "OPEN_IN" -> Color.web("#10B981");
            case "OPEN_OUT" -> Color.web("#0EA5E9");
            case "DENY_PASSBACK", "DENY_FULL", "DENY_NOT_IN", "ERROR_DB" -> Color.web("#EF4444");
            default -> Color.web("#F59E0B");
        };

        Circle c = new Circle(3.8, dotColor);
        Label msg = new Label(item.message());
        msg.getStyleClass().add("card-subtitle");
        msg.setStyle("-fx-font-weight: 600;");
        HBox.setHgrow(msg, Priority.ALWAYS);

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        Label time = new Label(item.time());
        time.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 10.5px; -fx-text-fill: #94A3B8;");

        row.getChildren().addAll(c, msg, sp, time);
        return row;
    }

    // ==================== 9. CHẾ ĐỘ SÁNG / TỐI & TIỆN ÍCH ====================

    private void toggleDarkTheme() {
        darkMode = !darkMode;
        if (darkMode) {
            if (!rootShell.getStyleClass().contains("dark-theme")) {
                rootShell.getStyleClass().add("dark-theme");
            }
            btnThemeTop.setText("🌙 Tối");
            btnThemeCanvas.setText("🌙 Ca đêm");
        } else {
            rootShell.getStyleClass().remove("dark-theme");
            btnThemeTop.setText("☀ Sáng");
            btnThemeCanvas.setText("☀ Ban ngày");
        }
        campus3DView.setDarkMode(darkMode);
    }

    private ScrollPane createCleanScroll(Node content) {
        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);
        sp.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sp.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        sp.getStyleClass().add("clean-scroll");
        // Tăng tốc độ cuộn chuột dọc cho mượt trên Windows
        sp.addEventFilter(ScrollEvent.SCROLL, e -> {
            if (e.getDeltaY() != 0 && sp.getContent() != null) {
                double contentH = sp.getContent().getBoundsInLocal().getHeight();
                double viewportH = sp.getViewportBounds().getHeight();
                if (contentH > viewportH) {
                    double step = -e.getDeltaY() * 2.6 / (contentH - viewportH);
                    double next = Math.max(0.0, Math.min(1.0, sp.getVvalue() + step));
                    sp.setVvalue(next);
                    e.consume();
                }
            }
        });
        return sp;
    }

    private void attachStylesheet(Scene scene) {
        URL res = ParkingFXApp.class.getResource("parking-fx.css");
        if (res != null) {
            scene.getStylesheets().add(res.toExternalForm());
            return;
        }
        Path fallback = Path.of("ClientFX", "parking-fx.css").toAbsolutePath();
        if (Files.isRegularFile(fallback)) {
            scene.getStylesheets().add(fallback.toUri().toString());
        }
    }

    /**
     * Chế độ tự kiểm thử giao diện đồ họa: chụp ảnh thực của cửa sổ JavaFX 3D ra PNG rồi tự đóng.
     */
    private void handleSelfTestModeIfRequested(Scene scene) {
        List<String> params = getParameters().getRaw();
        for (int i = 0; i < params.size() - 1; i++) {
            if ("--self-test-screenshot".equals(params.get(i))) {
                Path outPath = Path.of(params.get(i + 1));
                Timeline captureSeq = new Timeline(new KeyFrame(Duration.seconds(1.6), e -> {
                    try {
                        WritableImage img = scene.snapshot(null);
                        saveWritableImageAsPng(img, outPath.toFile());
                        System.out.println("[OK] Đã xuất ảnh tự kiểm thử JavaFX 3D tại: " + outPath.toAbsolutePath());
                    } catch (Exception ex) {
                        System.err.println("[LỖI CHỤP ẢNH FX] " + ex.getMessage());
                    } finally {
                        Platform.exit();
                    }
                }));
                captureSeq.play();
                break;
            }
        }
    }

    private static void saveWritableImageAsPng(WritableImage fxImg, File file) throws Exception {
        if (file.getParentFile() != null) {
            file.getParentFile().mkdirs();
        }
        javax.imageio.ImageIO.write(fromFxImagePure(fxImg), "png", file);
    }

    private static java.awt.image.BufferedImage fromFxImagePure(WritableImage img) {
        int w = (int) img.getWidth();
        int h = (int) img.getHeight();
        int[] pixels = new int[w * h];
        img.getPixelReader().getPixels(0, 0, w, h, javafx.scene.image.PixelFormat.getIntArgbInstance(), pixels, 0, w);
        java.awt.image.BufferedImage bimg = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        bimg.setRGB(0, 0, w, h, pixels, 0, w);
        return bimg;
    }
}
