package ClientFX;

import ClientFX.ParkingNetworkController.GateContenderResult;
import ClientFX.ParkingNetworkController.MultiGateRaceReport;
import Server.ParkingSnapshot;
import javafx.animation.AnimationTimer;
import javafx.geometry.Pos;
import javafx.scene.AmbientLight;
import javafx.scene.Cursor;
import javafx.scene.Group;
import javafx.scene.PerspectiveCamera;
import javafx.scene.PointLight;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Box;
import javafx.scene.shape.Cylinder;
import javafx.scene.shape.Sphere;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Translate;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Khung mô hình Sa bàn 3D bằng JavaFX Native 3D Engine (SubScene + PerspectiveCamera).
 * Thiết kế theo phối cảnh khuôn viên đô thị sáng thoáng:
 *  - 3 Ô đỗ phía trên (A-01, A-02, A-03) kèm cảm biến siêu âm HC-SR04 (nhấp chuột để đảo trạng thái).
 *  - Dải phân cách vàng ở chính giữa chia Làn Phải = Cổng VÀO ↑, Làn Trái = Cổng RA ↓.
 *  - Hai dãy nhà điều hành / trạm chờ và hàng cây xanh hai bên khu đất.
 *  - Thanh chắn Barie xoay mượt 0° -> 82° và diễn hoạt đoàn xe đua tranh chấp CountDownLatch 60 FPS.
 */
public final class ParkingCampus3DView extends StackPane {
    public enum CameraPreset {
        OVERVIEW, GATE_IN, GATE_OUT, TOP_DOWN
    }

    private static final double[] SLOT_X = {-132.0, 0.0, 132.0};
    private static final String[] SLOT_CODES = {"A-01", "A-02", "A-03"};
    private static final Color[] PARKED_CAR_COLORS = {
            Color.web("#2563EB"),
            Color.web("#0EA5E9"),
            Color.web("#E11D48")
    };

    private final SubScene subScene;
    private final Group worldRoot = new Group();
    private final IntConsumer onSlotClicked;

    // Camera Orbit Rig
    private final Translate cameraTarget = new Translate(0, 0, -10);
    private final Rotate rotateY = new Rotate(0, Rotate.Y_AXIS);
    private final Rotate rotateX = new Rotate(-37, Rotate.X_AXIS);
    private final Translate cameraDistance = new Translate(0, 0, -800);

    private double targetYaw = 0;
    private double targetPitch = -37;
    private double targetDist = -800;
    private double targetPanX = 0;
    private double targetPanZ = -10;
    private double dragAnchorX;
    private double dragAnchorY;
    private double dragStartYaw;
    private double dragStartPitch;

    // Ánh sáng Ban ngày / Ban đêm
    private final AmbientLight ambientLight = new AmbientLight(Color.rgb(215, 224, 238));
    private final PointLight sunLight = new PointLight(Color.rgb(255, 252, 242));
    private final List<PointLight> streetPointLights = new ArrayList<>();
    private final List<PhongMaterial> lampBulbMaterials = new ArrayList<>();
    private PhongMaterial lawnMaterial;
    private PhongMaterial walkwayMaterial;
    private boolean darkMode = false;
    private boolean carMotionEnabled = true;

    // Trạng thái 3 ô đỗ & xe đỗ
    private final boolean[] slotOccupied = {false, false, false};
    private final Group[] parkedCars = new Group[3];
    private final PhongMaterial[] sensorLedMaterials = new PhongMaterial[3];
    private final PhongMaterial[] slotBorderMaterials = new PhongMaterial[3];
    private final PhongMaterial[] slotDecalMaterials = new PhongMaterial[3];

    // Bảng điện tử LED Cổng chào
    private final Canvas ledCanvas = new Canvas(640, 160);
    private final PhongMaterial ledScreenMaterial = new PhongMaterial();
    private int lastLedFree = -1;
    private int lastLedRmi = -1;

    // 2 Thanh chắn Barie (Làn Phải = IN, Làn Trái = OUT)
    private Rotate barrierInRotate;
    private Rotate barrierOutRotate;
    private PhongMaterial beaconInMat;
    private PhongMaterial beaconOutMat;
    private boolean gateInOpen = false;
    private boolean gateOutOpen = false;

    // Diễn hoạt Đua Tranh Chấp Đa Cổng (Race Arena)
    private final Group raceArenaGroup = new Group();
    private final List<RaceCarActor> raceActors = new ArrayList<>();
    private double raceElapsedSec = 999.0;
    private int raceTargetSlot = 2;
    private static final double RACE_TOTAL_SEC = 5.6;

    private static final class RaceCarActor {
        final Group carNode;
        final Cylinder denyShield;
        final boolean winner;
        final double laneX;
        final double startZ;

        RaceCarActor(Group carNode, Cylinder denyShield, boolean winner, double laneX, double startZ) {
            this.carNode = carNode;
            this.denyShield = denyShield;
            this.winner = winner;
            this.laneX = laneX;
            this.startZ = startZ;
        }
    }

    public ParkingCampus3DView(IntConsumer onSlotClicked) {
        this.onSlotClicked = onSlotClicked;
        setMinSize(380, 320);

        buildCampusWorld();

        PerspectiveCamera camera = new PerspectiveCamera(true);
        camera.setNearClip(5.0);
        camera.setFarClip(4500.0);
        camera.setFieldOfView(39.0);
        camera.getTransforms().addAll(cameraTarget, rotateY, rotateX, cameraDistance);
        worldRoot.getChildren().add(camera);

        Pane sizingHost = new Pane();
        subScene = new SubScene(worldRoot, 760, 440, true, SceneAntialiasing.BALANCED);
        subScene.setFill(Color.web("#E9EFF7"));
        subScene.setCamera(camera);
        subScene.widthProperty().bind(sizingHost.widthProperty());
        subScene.heightProperty().bind(sizingHost.heightProperty());
        sizingHost.getChildren().add(subScene);

        getChildren().add(sizingHost);
        StackPane.setAlignment(sizingHost, Pos.CENTER);

        installOrbitControls();
        startRenderLoop();
    }

    // ==================== CẬP NHẬT TRẠNG THÁI TỪ RMI SNAPSHOT ====================

    public void applySnapshot(ParkingSnapshot snap) {
        boolean[] slots = snap.physicalSlots();
        int occupiedCount = 0;
        for (int i = 0; i < 3; i++) {
            boolean occ = i < slots.length && slots[i];
            if (occ) {
                occupiedCount++;
            }
            if (slotOccupied[i] != occ) {
                slotOccupied[i] = occ;
                updateSlotVisualStyle(i, occ);
            }
        }

        long now = System.currentTimeMillis();
        this.gateInOpen = snap.gateInOpenUntilEpochMs() > now;
        this.gateOutOpen = snap.gateOutOpenUntilEpochMs() > now;

        int freeCount = Math.max(0, snap.capacity() - occupiedCount);
        if (freeCount != lastLedFree || snap.activeCardCount() != lastLedRmi) {
            lastLedFree = freeCount;
            lastLedRmi = snap.activeCardCount();
            redrawLedBillboard(freeCount, snap.capacity(), snap.activeCardCount());
        }
    }

    public void setDarkMode(boolean dark) {
        this.darkMode = dark;
        if (dark) {
            subScene.setFill(Color.web("#0A1222"));
            ambientLight.setColor(Color.rgb(98, 118, 155));
            sunLight.setColor(Color.rgb(150, 175, 225));
            lawnMaterial.setDiffuseColor(Color.web("#153524"));
            walkwayMaterial.setDiffuseColor(Color.web("#273449"));
            for (PointLight pl : streetPointLights) {
                pl.setLightOn(true);
            }
            for (PhongMaterial bulb : lampBulbMaterials) {
                bulb.setDiffuseColor(Color.web("#FDE047"));
                bulb.setSpecularColor(Color.WHITE);
            }
        } else {
            subScene.setFill(Color.web("#E9EFF7"));
            ambientLight.setColor(Color.rgb(212, 222, 236));
            sunLight.setColor(Color.rgb(255, 252, 242));
            lawnMaterial.setDiffuseColor(Color.web("#66C26B"));
            walkwayMaterial.setDiffuseColor(Color.web("#DCE3EC"));
            for (PointLight pl : streetPointLights) {
                pl.setLightOn(false);
            }
            for (PhongMaterial bulb : lampBulbMaterials) {
                bulb.setDiffuseColor(Color.web("#E2E8F0"));
            }
        }
    }

    public void setCarMotionEnabled(boolean enabled) {
        this.carMotionEnabled = enabled;
    }

    public void setCameraPreset(CameraPreset preset) {
        switch (preset) {
            case OVERVIEW -> {
                targetYaw = 0;
                targetPitch = -37;
                targetDist = -800;
                targetPanX = 0;
                targetPanZ = -10;
            }
            case GATE_IN -> {
                targetYaw = -16;
                targetPitch = -26;
                targetDist = -490;
                targetPanX = 72;
                targetPanZ = -125;
            }
            case GATE_OUT -> {
                targetYaw = 16;
                targetPitch = -26;
                targetDist = -490;
                targetPanX = -72;
                targetPanZ = -125;
            }
            case TOP_DOWN -> {
                targetYaw = 0;
                targetPitch = -83;
                targetDist = -860;
                targetPanX = 0;
                targetPanZ = 10;
            }
        }
    }

    /**
     * Kích hoạt hoạt ảnh N xe đua đồng thời tranh suất cuối cùng tại Làn Phải (Cổng VÀO).
     */
    public void playRaceAnimation(MultiGateRaceReport report) {
        raceArenaGroup.getChildren().clear();
        raceActors.clear();
        this.raceTargetSlot = Math.max(0, Math.min(2, report.targetSlotIndex()));

        List<GateContenderResult> contenders = report.results();
        GateContenderResult winner = contenders.stream()
                .filter(r -> "OPEN_IN".equals(r.tcpReply()))
                .findFirst()
                .orElse(null);
        List<GateContenderResult> losers = contenders.stream()
                .filter(r -> !"OPEN_IN".equals(r.tcpReply()))
                .limit(4)
                .toList();

        List<GateContenderResult> displayList = new ArrayList<>();
        if (winner != null) {
            displayList.add(winner);
        }
        displayList.addAll(losers);

        Color[] loserPalette = {
                Color.web("#F97316"),
                Color.web("#A855F7"),
                Color.web("#EC4899"),
                Color.web("#64748B")
        };

        for (int i = 0; i < displayList.size(); i++) {
            GateContenderResult item = displayList.get(i);
            boolean isWin = "OPEN_IN".equals(item.tcpReply());
            Color carColor = isWin ? Color.web("#10B981") : loserPalette[i % loserPalette.length];

            Group car = createCar3D(carColor);
            // Xe hướng mũi về +Z (tiến vào sân đỗ)
            double laneOffset = isWin
                    ? 82.0
                    : 82.0 + ((i % 2 == 1 ? -1 : 1) * (26.0 + (i / 2) * 18.0));
            double startZ = -315.0 - i * 32.0;
            car.setTranslateX(laneOffset);
            car.setTranslateZ(startZ);

            Cylinder shield = new Cylinder(24, 5);
            PhongMaterial shieldMat = new PhongMaterial(Color.rgb(239, 68, 68, 0.85));
            shieldMat.setSpecularColor(Color.WHITE);
            shield.setMaterial(shieldMat);
            shield.setTranslateY(-24);
            shield.setVisible(false);

            raceArenaGroup.getChildren().addAll(car, shield);
            raceActors.add(new RaceCarActor(car, shield, isWin, laneOffset, startZ));
        }

        this.raceElapsedSec = 0.0;
    }

    // ==================== VÒNG LẶP HOẠT ẢNH 60 FPS ====================

    private void startRenderLoop() {
        AnimationTimer timer = new AnimationTimer() {
            private long lastNs = 0L;

            @Override
            public void handle(long now) {
                if (lastNs == 0L) {
                    lastNs = now;
                    return;
                }
                double dt = Math.min(0.08, (now - lastNs) / 1_000_000_000.0);
                lastNs = now;
                stepAnimation(dt);
            }
        };
        timer.start();
    }

    private void stepAnimation(double dt) {
        double camSmooth = Math.min(1.0, dt * 8.5);
        rotateY.setAngle(lerp(rotateY.getAngle(), targetYaw, camSmooth));
        rotateX.setAngle(lerp(rotateX.getAngle(), targetPitch, camSmooth));
        cameraDistance.setZ(lerp(cameraDistance.getZ(), targetDist, camSmooth));
        cameraTarget.setX(lerp(cameraTarget.getX(), targetPanX, camSmooth));
        cameraTarget.setZ(lerp(cameraTarget.getZ(), targetPanZ, camSmooth));

        // Nâng / hạ mượt 2 thanh chắn Barie Servo SG90
        double gateSmooth = Math.min(1.0, dt * 9.0);
        // Cổng VÀO đặt bên phải làn phải, cần xoay ngược lên trời (+82 độ quanh trục Z)
        double targetInAngle = gateInOpen ? 82.0 : 0.0;
        // Cổng RA đặt bên trái làn trái, cần xoay ngược lên trời (-82 độ quanh trục Z)
        double targetOutAngle = gateOutOpen ? -82.0 : 0.0;
        barrierInRotate.setAngle(lerp(barrierInRotate.getAngle(), targetInAngle, gateSmooth));
        barrierOutRotate.setAngle(lerp(barrierOutRotate.getAngle(), targetOutAngle, gateSmooth));

        beaconInMat.setDiffuseColor(gateInOpen ? Color.web("#10B981") : Color.web("#EF4444"));
        beaconOutMat.setDiffuseColor(gateOutOpen ? Color.web("#0EA5E9") : Color.web("#EF4444"));

        // Trượt mượt 3 xe đang đỗ trong ô A-01..A-03
        double carSmooth = carMotionEnabled ? Math.min(1.0, dt * 7.5) : 1.0;
        for (int i = 0; i < 3; i++) {
            Group car = parkedCars[i];
            boolean occ = slotOccupied[i];
            double desiredZ = occ ? 112.0 : 40.0;
            double desiredScale = occ ? 1.0 : 0.01;
            car.setTranslateZ(lerp(car.getTranslateZ(), desiredZ, carSmooth));
            double nextS = lerp(car.getScaleX(), desiredScale, carSmooth);
            car.setScaleX(nextS);
            car.setScaleY(nextS);
            car.setScaleZ(nextS);
            car.setVisible(nextS > 0.06);
        }

        // Diễn hoạt đoàn xe đua tranh chấp CountDownLatch
        if (raceElapsedSec < RACE_TOTAL_SEC && !raceActors.isEmpty()) {
            raceElapsedSec += dt;
            double t = raceElapsedSec;
            double destSlotX = SLOT_X[raceTargetSlot];

            for (RaceCarActor actor : raceActors) {
                if (actor.winner) {
                    actor.denyShield.setVisible(false);
                    if (t < 1.25) {
                        double p = t / 1.25;
                        actor.carNode.setTranslateX(lerp(actor.laneX, 82.0, p));
                        actor.carNode.setTranslateZ(lerp(actor.startZ, -110.0, p));
                        actor.carNode.setRotate(0);
                    } else if (t < 2.55) {
                        double p = (t - 1.25) / 1.30;
                        actor.carNode.setTranslateX(82.0);
                        actor.carNode.setTranslateZ(lerp(-110.0, 15.0, p));
                    } else if (t < 4.25) {
                        double p = (t - 2.55) / 1.70;
                        double smooth = p * p * (3 - 2 * p);
                        actor.carNode.setTranslateX(lerp(82.0, destSlotX, smooth));
                        actor.carNode.setTranslateZ(lerp(15.0, 112.0, smooth));
                    } else {
                        actor.carNode.setTranslateX(destSlotX);
                        actor.carNode.setTranslateZ(112.0);
                    }
                } else {
                    double stopZ = -148.0;
                    if (t < 1.20) {
                        double p = t / 1.20;
                        actor.carNode.setTranslateX(actor.laneX);
                        actor.carNode.setTranslateZ(lerp(actor.startZ, stopZ, p));
                        actor.denyShield.setVisible(false);
                    } else if (t < 2.45) {
                        // Bị khóa synchronized RMI từ chối DENY_IN -> bật khiên đỏ & dội ngược
                        double p = (t - 1.20) / 1.25;
                        double shake = Math.sin(p * Math.PI * 4) * 5.5 * (1.0 - p);
                        double curZ = lerp(stopZ, stopZ - 65.0, p);
                        actor.carNode.setTranslateX(actor.laneX + shake);
                        actor.carNode.setTranslateZ(curZ);
                        actor.denyShield.setVisible(true);
                        actor.denyShield.setTranslateX(actor.laneX);
                        actor.denyShield.setTranslateZ(stopZ + 14.0);
                    } else {
                        actor.denyShield.setVisible(false);
                        double p = Math.min(1.0, (t - 2.45) / 1.8);
                        actor.carNode.setTranslateZ(lerp(stopZ - 65.0, actor.startZ - 40.0, p));
                    }
                }
            }

            if (raceElapsedSec >= RACE_TOTAL_SEC) {
                raceArenaGroup.getChildren().clear();
                raceActors.clear();
            }
        }
    }

    // ==================== XÂY DỰNG PHỐI CẢNH KHUÔN VIÊN 3D ====================

    private void buildCampusWorld() {
        sunLight.setTranslateX(-340);
        sunLight.setTranslateY(-560);
        sunLight.setTranslateZ(-380);
        worldRoot.getChildren().addAll(ambientLight, sunLight);

        // 1. Thảm cỏ khuôn viên xanh tươi (Y = 0)
        lawnMaterial = new PhongMaterial(Color.web("#66C26B"));
        Box lawn = new Box(820, 12, 620);
        lawn.setTranslateY(6);
        lawn.setMaterial(lawnMaterial);
        worldRoot.getChildren().add(lawn);

        // 2. Đường nội bộ / vỉa hè lát đá hai bên giống phối cảnh khu đô thị Bi Đậu Parking
        walkwayMaterial = new PhongMaterial(Color.web("#DCE3EC"));
        Box leftWalk = new Box(120, 4, 490);
        leftWalk.setTranslateX(-285);
        leftWalk.setTranslateY(-1);
        leftWalk.setTranslateZ(10);
        leftWalk.setMaterial(walkwayMaterial);

        Box rightWalk = new Box(120, 4, 490);
        rightWalk.setTranslateX(285);
        rightWalk.setTranslateY(-1);
        rightWalk.setTranslateZ(10);
        rightWalk.setMaterial(walkwayMaterial);

        Box backWalk = new Box(690, 4, 62);
        backWalk.setTranslateY(-1);
        backWalk.setTranslateZ(230);
        backWalk.setMaterial(walkwayMaterial);
        worldRoot.getChildren().addAll(leftWalk, rightWalk, backWalk);

        // 3. Mặt sân nhựa đường trung tâm & Đường dẫn 2 cổng
        PhongMaterial asphaltMat = new PhongMaterial(Color.web("#273446"));
        asphaltMat.setSpecularColor(Color.rgb(60, 72, 90));

        Box mainAsphalt = new Box(436, 5, 305);
        mainAsphalt.setTranslateY(-2);
        mainAsphalt.setTranslateZ(52);
        mainAsphalt.setMaterial(asphaltMat);

        Box gateRoad = new Box(265, 5, 195);
        gateRoad.setTranslateY(-2);
        gateRoad.setTranslateZ(-192);
        gateRoad.setMaterial(asphaltMat);
        worldRoot.getChildren().addAll(mainAsphalt, gateRoad);

        // 4. Dải phân cách bê tông màu VÀNG ở chính giữa lối vào/ra
        PhongMaterial medianYellowMat = new PhongMaterial(Color.web("#FACC15"));
        Box centerMedian = new Box(18, 12, 168);
        centerMedian.setTranslateY(-7);
        centerMedian.setTranslateZ(-168);
        centerMedian.setMaterial(medianYellowMat);
        worldRoot.getChildren().add(centerMedian);

        // Mũi tên mặt đường: Làn Phải = CỔNG VÀO (↑), Làn Trái = CỔNG RA (↓)
        worldRoot.getChildren().add(createLaneSignTile(82, -215, "↑", "CỔNG VÀO", Color.web("#34D399")));
        worldRoot.getChildren().add(createLaneSignTile(-82, -165, "↓", "CỔNG RA", Color.web("#FB7185")));

        // 5. Ba Ô đỗ xe (A-01, A-02, A-03) + Cảm biến HC-SR04 + Xe đỗ
        for (int i = 0; i < 3; i++) {
            worldRoot.getChildren().add(buildParkingSlot(i, SLOT_X[i], 115));
        }

        // 6. Cổng chào Bảng Điện Tử LED phía sau 3 ô đỗ
        worldRoot.getChildren().add(buildLedArchway(0, 224));
        redrawLedBillboard(3, 3, 0);

        // 7. Hai cụm Cổng Kiểm soát (Làn Phải = Gate IN, Làn Trái = Gate OUT)
        worldRoot.getChildren().add(buildGateStation(true, 82, -112));
        worldRoot.getChildren().add(buildGateStation(false, -82, -112));

        // 8. Kiến trúc khu nhà hai bên (Trái: Nhà điều hành & Cafe; Phải: Trạm đón mái hiên)
        worldRoot.getChildren().add(buildLeftServiceBuildings());
        worldRoot.getChildren().add(buildRightPavilion());

        // 9. Đèn đường cao áp & Cây xanh khuôn viên VKU
        double[][] lampCoords = {{-214, 185}, {214, 185}, {-214, -75}, {214, -75}};
        for (double[] lc : lampCoords) {
            worldRoot.getChildren().add(buildStreetLamp(lc[0], lc[1]));
        }

        double[][] treeCoords = {
                {-365, 235}, {-365, 70}, {-365, -145}, {-210, -245},
                {365, 235}, {365, 95}, {365, -135}, {215, -245},
                {-235, 248}, {235, 248}
        };
        for (int i = 0; i < treeCoords.length; i++) {
            worldRoot.getChildren().add(buildTree(treeCoords[i][0], treeCoords[i][1], i % 2 == 0));
        }

        worldRoot.getChildren().add(raceArenaGroup);
    }

    private Group buildParkingSlot(int index, double centerX, double centerZ) {
        Group slotGroup = new Group();
        slotGroup.setTranslateX(centerX);
        slotGroup.setTranslateZ(centerZ);
        slotGroup.setCursor(Cursor.HAND);
        slotGroup.setOnMouseClicked(e -> {
            if (e.isStillSincePress() && onSlotClicked != null) {
                onSlotClicked.accept(index);
            }
        });

        PhongMaterial whiteLine = new PhongMaterial(Color.web("#F8FAFC"));
        Box leftLine = new Box(5, 1.5, 126);
        leftLine.setTranslateX(-54);
        leftLine.setTranslateY(-5);
        leftLine.setMaterial(whiteLine);

        Box rightLine = new Box(5, 1.5, 126);
        rightLine.setTranslateX(54);
        rightLine.setTranslateY(-5);
        rightLine.setMaterial(whiteLine);

        PhongMaterial backLineMat = new PhongMaterial(Color.web("#10B981"));
        slotBorderMaterials[index] = backLineMat;
        Box backLine = new Box(113, 2.2, 6);
        backLine.setTranslateY(-5.2);
        backLine.setTranslateZ(62);
        backLine.setMaterial(backLineMat);

        // Nền decal mã ô đỗ (A-01 / A-02 / A-03)
        PhongMaterial decalMat = new PhongMaterial();
        decalMat.setDiffuseMap(renderSlotTileImage(SLOT_CODES[index], false));
        slotDecalMaterials[index] = decalMat;
        Box decalTile = new Box(96, 1.0, 110);
        decalTile.setTranslateY(-4.8);
        decalTile.setMaterial(decalMat);

        // Gờ chặn bánh xe vàng
        Box wheelStop = new Box(74, 6, 8);
        wheelStop.setTranslateY(-7);
        wheelStop.setTranslateZ(46);
        wheelStop.setMaterial(new PhongMaterial(Color.web("#FACC15")));

        // Trụ cảm biến siêu âm HC-SR04 + Đèn báo trạng thái
        Cylinder pole = new Cylinder(3, 46);
        pole.setTranslateY(-25);
        pole.setTranslateZ(68);
        pole.setMaterial(new PhongMaterial(Color.web("#64748B")));

        Box sensorHead = new Box(20, 9, 6);
        sensorHead.setTranslateY(-38);
        sensorHead.setTranslateZ(65);
        sensorHead.setMaterial(new PhongMaterial(Color.web("#1D4ED8")));

        Sphere statusOrb = new Sphere(6.5);
        statusOrb.setTranslateY(-51);
        statusOrb.setTranslateZ(68);
        PhongMaterial orbMat = new PhongMaterial(Color.web("#10B981"));
        orbMat.setSpecularColor(Color.WHITE);
        sensorLedMaterials[index] = orbMat;
        statusOrb.setMaterial(orbMat);

        // Mô hình ô tô đỗ trong ô
        Group car = createCar3D(PARKED_CAR_COLORS[index]);
        car.setTranslateZ(-4);
        car.setVisible(false);
        parkedCars[index] = car;

        slotGroup.getChildren().addAll(
                decalTile, leftLine, rightLine, backLine, wheelStop, pole, sensorHead, statusOrb);
        worldRoot.getChildren().add(car);
        car.setTranslateX(centerX);
        car.setTranslateZ(centerZ);
        return slotGroup;
    }

    private void updateSlotVisualStyle(int index, boolean occupied) {
        Color stateColor = occupied ? Color.web("#EF4444") : Color.web("#10B981");
        slotBorderMaterials[index].setDiffuseColor(stateColor);
        sensorLedMaterials[index].setDiffuseColor(stateColor);
        slotDecalMaterials[index].setDiffuseMap(renderSlotTileImage(SLOT_CODES[index], occupied));
    }

    private Group buildGateStation(boolean isEntryGate, double laneCenterX, double gateZ) {
        Group g = new Group();
        g.setTranslateZ(gateZ);

        // Cổng VÀO (Làn Phải, X=+82): đặt bốt & trụ Servo ở lề phải (+148), tay cần vươn sang trái (-X) chắn làn
        // Cổng RA (Làn Trái, X=-82): đặt bốt & trụ Servo ở lề trái (-148), tay cần vươn sang phải (+X) chắn làn
        double sideSign = isEntryGate ? 1.0 : -1.0;
        double postX = laneCenterX + sideSign * 56.0;
        double boothX = laneCenterX + sideSign * 98.0;

        // Bốt bảo vệ
        Group booth = new Group();
        booth.setTranslateX(boothX);
        Box cabin = new Box(46, 56, 52);
        cabin.setTranslateY(-30);
        cabin.setMaterial(new PhongMaterial(Color.web("#F8FAFC")));

        Box roof = new Box(56, 7, 62);
        roof.setTranslateY(-61);
        roof.setMaterial(new PhongMaterial(isEntryGate ? Color.web("#1D4ED8") : Color.web("#0F766E")));

        Box glass = new Box(48, 24, 38);
        glass.setTranslateY(-36);
        glass.setMaterial(new PhongMaterial(Color.web("#38BDF8")));
        booth.getChildren().addAll(cabin, glass, roof);

        // Trụ đọc thẻ RFID RC522
        Group rfidPost = new Group();
        rfidPost.setTranslateX(postX);
        rfidPost.setTranslateZ(isEntryGate ? -34 : 34);
        Box readerStand = new Box(11, 36, 11);
        readerStand.setTranslateY(-20);
        readerStand.setMaterial(new PhongMaterial(Color.web("#334155")));
        Box readerPad = new Box(13, 14, 4);
        readerPad.setTranslateY(-31);
        readerPad.setTranslateZ(isEntryGate ? -6 : 6);
        readerPad.setMaterial(new PhongMaterial(Color.web("#0EA5E9")));
        rfidPost.getChildren().addAll(readerStand, readerPad);

        // Trụ động cơ Servo SG90 + Đèn hiệu + Tay cần Barie sọc Đỏ-Trắng
        Group servoHousing = new Group();
        servoHousing.setTranslateX(postX);
        Box motorBox = new Box(16, 40, 16);
        motorBox.setTranslateY(-22);
        motorBox.setMaterial(new PhongMaterial(Color.web("#F59E0B")));

        Sphere beacon = new Sphere(5.5);
        beacon.setTranslateY(-46);
        PhongMaterial beaconMat = new PhongMaterial(Color.web("#EF4444"));
        beacon.setMaterial(beaconMat);
        if (isEntryGate) {
            beaconInMat = beaconMat;
        } else {
            beaconOutMat = beaconMat;
        }

        Group armPivot = new Group();
        armPivot.setTranslateY(-34);
        Rotate armRot = new Rotate(0, Rotate.Z_AXIS);
        armPivot.getTransforms().add(armRot);
        if (isEntryGate) {
            barrierInRotate = armRot;
        } else {
            barrierOutRotate = armRot;
        }

        // 5 đoạn sọc Đỏ - Trắng nối thành thanh chắn dài 102 đơn vị
        PhongMaterial redMat = new PhongMaterial(Color.web("#EF4444"));
        PhongMaterial whiteMat = new PhongMaterial(Color.web("#FFFFFF"));
        for (int s = 0; s < 5; s++) {
            Box seg = new Box(20.5, 4.5, 4.5);
            double offset = (10.25 + s * 20.5) * (-sideSign);
            seg.setTranslateX(offset);
            seg.setMaterial(s % 2 == 0 ? redMat : whiteMat);
            armPivot.getChildren().add(seg);
        }

        servoHousing.getChildren().addAll(motorBox, beacon, armPivot);
        g.getChildren().addAll(booth, rfidPost, servoHousing);
        return g;
    }

    private Group buildLedArchway(double x, double z) {
        Group arch = new Group();
        arch.setTranslateX(x);
        arch.setTranslateZ(z);

        PhongMaterial pillarMat = new PhongMaterial(Color.web("#1E293B"));
        Cylinder leftPillar = new Cylinder(6, 108);
        leftPillar.setTranslateX(-142);
        leftPillar.setTranslateY(-54);
        leftPillar.setMaterial(pillarMat);

        Cylinder rightPillar = new Cylinder(6, 108);
        rightPillar.setTranslateX(142);
        rightPillar.setTranslateY(-54);
        rightPillar.setMaterial(pillarMat);

        Box cabinet = new Box(308, 56, 14);
        cabinet.setTranslateY(-92);
        cabinet.setMaterial(new PhongMaterial(Color.web("#0F172A")));

        Box screen = new Box(294, 46, 2);
        screen.setTranslateY(-92);
        screen.setTranslateZ(-7.5);
        screen.setMaterial(ledScreenMaterial);

        arch.getChildren().addAll(leftPillar, rightPillar, cabinet, screen);
        return arch;
    }

    private Group buildLeftServiceBuildings() {
        Group leftCluster = new Group();

        // Tòa nhà Cafe / Điều hành mái hiên gỗ (giống góc trên trái của Bi Đậu Parking)
        Group cafe = new Group();
        cafe.setTranslateX(-295);
        cafe.setTranslateZ(105);

        Box body = new Box(76, 58, 128);
        body.setTranslateY(-29);
        body.setMaterial(new PhongMaterial(Color.web("#F8FAFC")));

        Box roof = new Box(88, 10, 140);
        roof.setTranslateY(-63);
        roof.setMaterial(new PhongMaterial(Color.web("#1E293B")));

        Box awning = new Box(22, 5, 116);
        awning.setTranslateX(42);
        awning.setTranslateY(-42);
        awning.setMaterial(new PhongMaterial(Color.web("#D97706")));

        Box glassFront = new Box(4, 34, 96);
        glassFront.setTranslateX(37);
        glassFront.setTranslateY(-24);
        glassFront.setMaterial(new PhongMaterial(Color.web("#38BDF8")));
        cafe.getChildren().addAll(body, roof, awning, glassFront);

        // Cụm ki-ốt xanh dương góc dưới trái
        Group kiosk = new Group();
        kiosk.setTranslateX(-295);
        kiosk.setTranslateZ(-75);

        Box kBody = new Box(68, 52, 92);
        kBody.setTranslateY(-26);
        kBody.setMaterial(new PhongMaterial(Color.web("#0284C7")));

        Box kRoof = new Box(78, 8, 102);
        kRoof.setTranslateY(-56);
        kRoof.setMaterial(new PhongMaterial(Color.web("#0F172A")));

        Box kWindow = new Box(4, 26, 66);
        kWindow.setTranslateX(33);
        kWindow.setTranslateY(-25);
        kWindow.setMaterial(new PhongMaterial(Color.web("#BAE6FD")));
        kiosk.getChildren().addAll(kBody, kRoof, kWindow);

        leftCluster.getChildren().addAll(cafe, kiosk);
        return leftCluster;
    }

    private Group buildRightPavilion() {
        Group pavilion = new Group();
        pavilion.setTranslateX(300);
        pavilion.setTranslateZ(25);

        // Bệ đá
        Box platform = new Box(86, 6, 178);
        platform.setTranslateY(-3);
        platform.setMaterial(new PhongMaterial(Color.web("#CBD5E1")));

        // Mái vòm hiện đại đen viền xanh ngọc (giống trạm bên phải trong ảnh Bi Đậu Parking)
        Box canopy = new Box(92, 10, 186);
        canopy.setTranslateY(-64);
        canopy.setMaterial(new PhongMaterial(Color.web("#0F172A")));

        Box neonStrip = new Box(6, 5, 170);
        neonStrip.setTranslateX(-44);
        neonStrip.setTranslateY(-64);
        neonStrip.setMaterial(new PhongMaterial(Color.web("#10B981")));

        PhongMaterial colMat = new PhongMaterial(Color.web("#475569"));
        for (double cz : new double[]{-68, 0, 68}) {
            Cylinder c1 = new Cylinder(3.5, 58);
            c1.setTranslateX(-32);
            c1.setTranslateY(-32);
            c1.setTranslateZ(cz);
            c1.setMaterial(colMat);

            Cylinder c2 = new Cylinder(3.5, 58);
            c2.setTranslateX(30);
            c2.setTranslateY(-32);
            c2.setTranslateZ(cz);
            c2.setMaterial(colMat);
            pavilion.getChildren().addAll(c1, c2);
        }

        Box loungeRoom = new Box(46, 46, 110);
        loungeRoom.setTranslateX(10);
        loungeRoom.setTranslateY(-26);
        loungeRoom.setMaterial(new PhongMaterial(Color.web("#E2E8F0")));

        pavilion.getChildren().addAll(platform, loungeRoom, canopy, neonStrip);
        return pavilion;
    }

    private Group buildStreetLamp(double x, double z) {
        Group lamp = new Group();
        lamp.setTranslateX(x);
        lamp.setTranslateZ(z);

        Cylinder post = new Cylinder(2.4, 88);
        post.setTranslateY(-44);
        post.setMaterial(new PhongMaterial(Color.web("#334155")));

        Box arm = new Box(16, 3, 4);
        arm.setTranslateX(x < 0 ? 7 : -7);
        arm.setTranslateY(-88);
        arm.setMaterial(new PhongMaterial(Color.web("#1E293B")));

        Sphere bulb = new Sphere(4.5);
        bulb.setTranslateX(x < 0 ? 13 : -13);
        bulb.setTranslateY(-85);
        PhongMaterial bulbMat = new PhongMaterial(Color.web("#E2E8F0"));
        lampBulbMaterials.add(bulbMat);
        bulb.setMaterial(bulbMat);

        PointLight nightLight = new PointLight(Color.web("#FDE68A"));
        nightLight.setTranslateX(x < 0 ? 15 : -15);
        nightLight.setTranslateY(-82);
        nightLight.setLightOn(false);
        streetPointLights.add(nightLight);

        lamp.getChildren().addAll(post, arm, bulb, nightLight);
        return lamp;
    }

    private Group buildTree(double x, double z, boolean roundCrown) {
        Group tree = new Group();
        tree.setTranslateX(x);
        tree.setTranslateZ(z);

        Cylinder trunk = new Cylinder(4.2, 28);
        trunk.setTranslateY(-14);
        trunk.setMaterial(new PhongMaterial(Color.web("#78350F")));

        PhongMaterial leaf1 = new PhongMaterial(Color.web("#16A34A"));
        PhongMaterial leaf2 = new PhongMaterial(Color.web("#22C55E"));

        if (roundCrown) {
            Sphere c1 = new Sphere(20);
            c1.setTranslateY(-38);
            c1.setMaterial(leaf1);
            Sphere c2 = new Sphere(14);
            c2.setTranslateY(-54);
            c2.setMaterial(leaf2);
            tree.getChildren().addAll(trunk, c1, c2);
        } else {
            Box b1 = new Box(30, 22, 30);
            b1.setTranslateY(-35);
            b1.setMaterial(leaf1);
            Box b2 = new Box(21, 18, 21);
            b2.setTranslateY(-52);
            b2.setMaterial(leaf2);
            tree.getChildren().addAll(trunk, b1, b2);
        }
        return tree;
    }

    private Group createCar3D(Color bodyColor) {
        Group car = new Group();
        PhongMaterial paint = new PhongMaterial(bodyColor);
        paint.setSpecularColor(Color.WHITE);
        paint.setSpecularPower(42);

        PhongMaterial cabinGlass = new PhongMaterial(Color.web("#1E293B"));
        cabinGlass.setSpecularColor(Color.LIGHTCYAN);

        PhongMaterial tireMat = new PhongMaterial(Color.web("#0F172A"));

        // Thân xe dưới
        Box chassis = new Box(46, 13, 84);
        chassis.setTranslateY(-11);
        chassis.setMaterial(paint);

        // Khoang kính & nóc xe
        Box cabin = new Box(38, 12, 46);
        cabin.setTranslateY(-23);
        cabin.setTranslateZ(-3);
        cabin.setMaterial(cabinGlass);

        Box roofTop = new Box(36, 2.5, 40);
        roofTop.setTranslateY(-29.5);
        roofTop.setTranslateZ(-3);
        roofTop.setMaterial(paint);

        // 4 Bánh xe
        double[][] wheelPos = {{-23, -10, 25}, {23, -10, 25}, {-23, -10, -25}, {23, -10, -25}};
        for (double[] wp : wheelPos) {
            Cylinder wheel = new Cylinder(7.5, 6);
            wheel.setRotationAxis(Rotate.Z_AXIS);
            wheel.setRotate(90);
            wheel.setTranslateX(wp[0]);
            wheel.setTranslateY(-7.5);
            wheel.setTranslateZ(wp[2]);
            wheel.setMaterial(tireMat);
            car.getChildren().add(wheel);
        }

        // Đèn pha (+Z) và đèn hậu (-Z)
        PhongMaterial headMat = new PhongMaterial(Color.web("#FEF08A"));
        PhongMaterial tailMat = new PhongMaterial(Color.web("#EF4444"));
        for (double lx : new double[]{-15, 15}) {
            Box head = new Box(8, 4, 2);
            head.setTranslateX(lx);
            head.setTranslateY(-12);
            head.setTranslateZ(42.2);
            head.setMaterial(headMat);

            Box tail = new Box(8, 4, 2);
            tail.setTranslateX(lx);
            tail.setTranslateY(-12);
            tail.setTranslateZ(-42.2);
            tail.setMaterial(tailMat);
            car.getChildren().addAll(head, tail);
        }

        car.getChildren().addAll(chassis, cabin, roofTop);
        return car;
    }

    // ==================== KẾT XUẤT TEXTURE CANVAS 2D -> 3D ====================

    private WritableImage renderSlotTileImage(String code, boolean occupied) {
        Canvas c = new Canvas(220, 256);
        GraphicsContext g = c.getGraphicsContext2D();

        g.setFill(occupied ? Color.web("#3B1D2A") : Color.web("#1E3338"));
        g.fillRect(0, 0, 220, 256);

        g.setStroke(occupied ? Color.web("#F43F5E") : Color.web("#10B981"));
        g.setLineWidth(6);
        g.strokeRoundRect(12, 12, 196, 232, 22, 22);

        g.setFill(Color.web("#F8FAFC"));
        g.setFont(Font.font("Segoe UI", FontWeight.EXTRA_BOLD, 44));
        g.setTextAlign(TextAlignment.CENTER);
        g.fillText(code, 110, 142);

        g.setFill(occupied ? Color.web("#FDA4AF") : Color.web("#6EE7B7"));
        g.setFont(Font.font("Segoe UI", FontWeight.BOLD, 24));
        g.fillText(occupied ? "CÓ XE" : "TRỐNG", 110, 186);

        WritableImage img = new WritableImage(220, 256);
        c.snapshot(null, img);
        return img;
    }

    private Box createLaneSignTile(double x, double z, String arrow, String label, Color accent) {
        Canvas c = new Canvas(180, 180);
        GraphicsContext g = c.getGraphicsContext2D();

        g.setFill(Color.web("#273446"));
        g.fillRect(0, 0, 180, 180);

        g.setFill(accent);
        g.setTextAlign(TextAlignment.CENTER);
        g.setFont(Font.font("Segoe UI", FontWeight.EXTRA_BOLD, 72));
        g.fillText(arrow, 90, 92);

        g.setFill(Color.web("#E2E8F0"));
        g.setFont(Font.font("Segoe UI", FontWeight.BOLD, 24));
        g.fillText(label, 90, 146);

        WritableImage img = new WritableImage(180, 180);
        c.snapshot(null, img);
        PhongMaterial mat = new PhongMaterial();
        mat.setDiffuseMap(img);

        Box tile = new Box(76, 0.8, 76);
        tile.setTranslateX(x);
        tile.setTranslateY(-4.7);
        tile.setTranslateZ(z);
        tile.setMaterial(mat);
        return tile;
    }

    private void redrawLedBillboard(int freeSensorSlots, int capacity, int activeCards) {
        GraphicsContext g = ledCanvas.getGraphicsContext2D();
        g.setFill(Color.web("#090F1D"));
        g.fillRect(0, 0, 640, 160);

        g.setStroke(Color.web("#38BDF8"));
        g.setLineWidth(5);
        g.strokeRoundRect(8, 8, 624, 144, 18, 18);

        g.setTextAlign(TextAlignment.CENTER);
        g.setFill(Color.web("#7DD3FC"));
        g.setFont(Font.font("Segoe UI", FontWeight.BOLD, 24));
        g.fillText("VKU SMART PARKING • JAVA RMI & TCP SOCKET", 320, 48);

        g.setFill(freeSensorSlots > 0 ? Color.web("#34D399") : Color.web("#F87171"));
        g.setFont(Font.font("Consolas", FontWeight.EXTRA_BOLD, 38));
        g.fillText(
                String.format("TRỐNG: %d/%d  |  THẺ RMI: %d/%d",
                        freeSensorSlots, capacity, activeCards, capacity),
                320, 114);

        WritableImage img = new WritableImage(640, 160);
        ledCanvas.snapshot(null, img);
        ledScreenMaterial.setDiffuseMap(img);
    }

    // ==================== ĐIỀU KHIỂN CHUỘT XOAY 360° & THU PHÓNG ====================

    private void installOrbitControls() {
        subScene.setOnMousePressed(e -> {
            dragAnchorX = e.getSceneX();
            dragAnchorY = e.getSceneY();
            dragStartYaw = targetYaw;
            dragStartPitch = targetPitch;
        });

        subScene.setOnMouseDragged(e -> {
            double dx = e.getSceneX() - dragAnchorX;
            double dy = e.getSceneY() - dragAnchorY;
            targetYaw = dragStartYaw + dx * 0.35;
            targetPitch = Math.max(-86.0, Math.min(-16.0, dragStartPitch - dy * 0.28));
        });

        subScene.setOnScroll(e -> {
            double next = targetDist + e.getDeltaY() * 0.85;
            targetDist = Math.max(-1300.0, Math.min(-380.0, next));
        });
    }

    private static double lerp(double current, double target, double alpha) {
        return current + (target - current) * alpha;
    }
}
