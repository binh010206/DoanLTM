// 1 = dùng 3 cảm biến HC-SR04 thật (mặc định khi chạy trên sa bàn).
// 0 = test bàn chưa gắn HC-SR04: luôn báo STATUS|0|0|0 để server không chặn nhầm DENY_FULL.
#define ENABLE_ULTRASONIC 1

#include <WiFi.h>
#include <SPI.h>
#include <MFRC522.h>

// --- CẤU HÌNH MẠNG ---
const char* ssid = "TEN_WIFI";
const char* password = "MAT_KHAU_WIFI";
const char* serverIP = "192.168.1.100";
const int serverPort = 8080;
WiFiClient client;

// --- CẤU HÌNH BUS SPI DÙNG CHUNG ---
#define SPI_SCK_PIN  18
#define SPI_MISO_PIN 19
#define SPI_MOSI_PIN 23

// --- CẤU HÌNH RFID RC522 ---
#define SS_IN_PIN   5   // SDA Cổng VÀO
#define RST_IN_PIN  22  // RST Cổng VÀO

#define SS_OUT_PIN  4   // SDA Cổng RA
#define RST_OUT_PIN 27  // RST Cổng RA (Đã tách độc lập)

MFRC522 mfrc522_IN(SS_IN_PIN, RST_IN_PIN);
MFRC522 mfrc522_OUT(SS_OUT_PIN, RST_OUT_PIN);

// --- CẤU HÌNH SERVO (LEDC 14-bit gốc cho ESP32 Core 3/4, tránh lỗi ESP32Servo) ---
#define SERVO_IN_PIN  25
#define SERVO_OUT_PIN 26
const int SERVO_IN_CLOSE_DEG  = 10;   // Cổng VÀO đóng ngang ở 10°
const int SERVO_IN_OPEN_DEG   = 90;   // Cổng VÀO mở thẳng đứng ở 90°
const int SERVO_OUT_CLOSE_DEG = 90;   // Cổng RA đóng ngang ở 90°
const int SERVO_OUT_OPEN_DEG  = 180;  // Cổng RA mở thẳng đứng ở 180°

class NativeLedcServo {
 private:
  int pin_ = -1;
 public:
  bool attach(int pin) {
    pin_ = pin;
    return ledcAttach(pin_, 50, 14);
  }
  void write(int angle) {
    if (pin_ < 0) return;
    if (angle < 0) angle = 0;
    if (angle > 180) angle = 180;
    const uint32_t pulseUs = 544UL + (static_cast<uint32_t>(angle) * 1856UL) / 180UL;
    const uint32_t duty = (pulseUs * 16384UL) / 20000UL;
    ledcWrite(pin_, duty);
  }
};

NativeLedcServo servoIn;
NativeLedcServo servoOut;

// --- CẤU HÌNH 3 CẢM BIẾN SIÊU ÂM HC-SR04 ---
// Lưu ý: GPIO 34 và GPIO 35 là chân Input-only, KHÔNG có điện trở kéo nội -> giữ INPUT chuẩn.
const int trigPins[3] = {32, 33, 13};
const int echoPins[3] = {35, 34, 14};
const int DISTANCE_THRESHOLD = 10;             // ngưỡng khoảng cách xác định có xe trong ô (cm)
const int MIN_VALID_DISTANCE_CM = 2;           // lọc bỏ vùng mù / xung nhiễu ngắn < 2 cm
const long NO_ECHO_DISTANCE = 999;             // giá trị quy ước khi không có phản xạ hợp lệ
const unsigned long ECHO_TIMEOUT_US = 6000;    // ~102 cm, đủ xa cho sa bàn và không làm trễ quét thẻ
const unsigned long PING_GAP_MS = 6;           // khoảng nghỉ ngắn giữa 3 mẫu liên tiếp

bool lastSlotStatus[3] = {false, false, false};
long lastDistance[3] = {NO_ECHO_DISTANCE, NO_ECHO_DISTANCE, NO_ECHO_DISTANCE};
unsigned long lastUpdateTime = 0;
unsigned long lastHeartbeatTime = 0;
const unsigned long STATUS_INTERVAL_MS = 400;     // Quét cảm biến mỗi 400 ms (nhạy tức thì như DACS4)
const unsigned long STATUS_HEARTBEAT_MS = 8000;   // Gửi nhắc trạng thái định kỳ mỗi 8s dù không đổi
const unsigned long REPLY_TIMEOUT_MS = 3000;
const unsigned long BARRIER_OPEN_MS = 1500;
const unsigned long WIFI_RETRY_INTERVAL_MS = 10000;

bool wifiWasConnected = false;
unsigned long lastWifiAttemptTime = 0;

// Đo khoảng cách 1 lần (cm), lọc bỏ vùng mù nhiễu xung ngắn < 2 cm.
long getDistance(int trigPin, int echoPin) {
  digitalWrite(trigPin, LOW);
  delayMicroseconds(2);
  digitalWrite(trigPin, HIGH);
  delayMicroseconds(10);
  digitalWrite(trigPin, LOW);

  unsigned long duration = pulseIn(echoPin, HIGH, ECHO_TIMEOUT_US);
  if (duration == 0) return NO_ECHO_DISTANCE;

  long distance = static_cast<long>(duration * 0.034 / 2);
  if (distance < MIN_VALID_DISTANCE_CM) return NO_ECHO_DISTANCE;
  return distance;
}

// Trung vị của 3 mẫu đo để khử gai nhiễu siêu âm đơn lẻ.
long medianOf3(long a, long b, long c) {
  return max(min(a, b), min(max(a, b), c));
}

// Đo 3 lần ngắn liên tiếp và trả về trung vị khoảng cách (cm).
long getMedianDistance(int trigPin, int echoPin) {
  long d1 = getDistance(trigPin, echoPin);
  delay(PING_GAP_MS);
  long d2 = getDistance(trigPin, echoPin);
  delay(PING_GAP_MS);
  long d3 = getDistance(trigPin, echoPin);
  return medianOf3(d1, d2, d3);
}

// Kiểm tra trạng thái 1 ô đỗ và lưu khoảng cách trung vị phục vụ chẩn đoán.
bool readSlotOccupied(int index) {
#if ENABLE_ULTRASONIC
  long distance = getMedianDistance(trigPins[index], echoPins[index]);
  lastDistance[index] = distance;
  return distance >= 2 && distance < DISTANCE_THRESHOLD;
#else
  lastDistance[index] = NO_ECHO_DISTANCE;
  return false;
#endif
}

bool sendSlotStatus(bool force) {
  lastUpdateTime = millis();
  bool changed = false;
  for (int i = 0; i < 3; i++) {
    bool occupied = readSlotOccupied(i);
    changed |= (occupied != lastSlotStatus[i]);
    lastSlotStatus[i] = occupied;
#if ENABLE_ULTRASONIC
    delay(PING_GAP_MS); // tránh nhiễu giao thoa siêu âm giữa các ô kề nhau
#endif
  }
  const bool heartbeatDue = (millis() - lastHeartbeatTime >= STATUS_HEARTBEAT_MS);
  if (!force && !changed && !heartbeatDue) return true;
  lastHeartbeatTime = millis();

  String packet = "STATUS|"
                  + String(lastSlotStatus[0] ? "1" : "0") + "|"
                  + String(lastSlotStatus[1] ? "1" : "0") + "|"
                  + String(lastSlotStatus[2] ? "1" : "0") + "\n";
  if (client.print(packet) != packet.length()) {
    Serial.println("[TCP] Loi gui goi STATUS -> client.stop()");
    client.stop();
    return false;
  }
#if ENABLE_ULTRASONIC
  Serial.printf("[SENSOR] Trung vi HC-SR04 (cm): O1=%ld | O2=%ld | O3=%ld\n",
                lastDistance[0], lastDistance[1], lastDistance[2]);
#else
  Serial.println("[SENSOR] ENABLE_ULTRASONIC=0 -> gia lap co dinh 0|0|0");
#endif
  Serial.print("[SENSOR] Da gui: " + packet);
  return true;
}

void openGateInBarrier(const char* sourceTag) {
  Serial.printf("%s -> MO BARIE VAO (Servo %d do trong %lu ms, tam khoa quet the)\n", sourceTag, SERVO_IN_OPEN_DEG, BARRIER_OPEN_MS);
  servoIn.write(SERVO_IN_OPEN_DEG);
  delay(BARRIER_OPEN_MS);
  servoIn.write(SERVO_IN_CLOSE_DEG);
  Serial.printf("%s -> Da dong barie VAO (%d do)\n", sourceTag, SERVO_IN_CLOSE_DEG);
  ensureRfidAntennaAlive();
}

void openGateOutBarrier(const char* sourceTag) {
  Serial.printf("%s -> MO BARIE RA (Servo %d do trong %lu ms, tam khoa quet the)\n", sourceTag, SERVO_OUT_OPEN_DEG, BARRIER_OPEN_MS);
  servoOut.write(SERVO_OUT_OPEN_DEG);
  delay(BARRIER_OPEN_MS);
  servoOut.write(SERVO_OUT_CLOSE_DEG);
  Serial.printf("%s -> Da dong barie RA (%d do)\n", sourceTag, SERVO_OUT_CLOSE_DEG);
  ensureRfidAntennaAlive();
}

// Lắng nghe lệnh đồng bộ barie 2 chiều từ App JavaFX/Swing qua TCPGateway (CMD_OPEN_IN / CMD_OPEN_OUT).
void handleRemoteCommands() {
  while (client.available() > 0) {
    String cmd = client.readStringUntil('\n');
    cmd.trim();
    if (cmd == "CMD_OPEN_IN") {
      openGateInBarrier("[APP SYNC IN]");
    } else if (cmd == "CMD_OPEN_OUT") {
      openGateOutBarrier("[APP SYNC OUT]");
    }
  }
}

bool readReply(String& reply) {
  const unsigned long start = millis();
  while (millis() - start < REPLY_TIMEOUT_MS) {
    int next = client.read();
    if (next < 0) {
      if (!client.connected()) return false;
      delay(5);
    } else if (next == '\n') {
      reply.trim();
      if (reply.startsWith("CMD_")) {
        reply = "";
        continue; // Bỏ qua lệnh đẩy bất đồng bộ trùng thời điểm để đọc đúng phản hồi của thẻ đang quẹt
      }
      return true;
    } else if (reply.length() < 32) {
      reply += static_cast<char>(next);
    } else {
      // Dòng phản hồi vượt quá 32 ký tự trước khi gặp '\n' -> coi là lỗi khung tin.
      return false;
    }
  }
  return false;
}

// In mã hex thanh ghi VersionReg để chẩn đoán đấu nối SPI của RC522.
void printRfidVersion(const char* gateLabel, byte version) {
  Serial.printf("[RFID %s] RC522 VersionReg = 0x%02X", gateLabel, version);
  if (version == 0x91) {
    Serial.println(" (MFRC522 v1.0 - OK)");
  } else if (version == 0x92) {
    Serial.println(" (MFRC522 v2.0 - OK)");
  } else if (version == 0x00 || version == 0xFF) {
    Serial.println(" -> CANH BAO: Khong giao tiep duoc SPI! Kiem tra day SCK/MISO/MOSI/SS/RST/3.3V");
  } else {
    Serial.println(" (Chip tuong thich - OK)");
  }
}

// Tự phục hồi ăng-ten RC522 nếu sụt áp thoáng qua khi kéo Servo làm chip reset mềm.
void ensureRfidAntennaAlive() {
  byte txIn = mfrc522_IN.PCD_ReadRegister(MFRC522::TxControlReg);
  if (txIn != 0x00 && txIn != 0xFF && (txIn & 0x03) != 0x03) {
    mfrc522_IN.PCD_Init(SS_IN_PIN, RST_IN_PIN);
    Serial.println("[RFID IN] Da khoi phuc lai ang-ten RC522 sau nhieu nguon");
  }
  byte txOut = mfrc522_OUT.PCD_ReadRegister(MFRC522::TxControlReg);
  if (txOut != 0x00 && txOut != 0xFF && (txOut & 0x03) != 0x03) {
    mfrc522_OUT.PCD_Init(SS_OUT_PIN, RST_OUT_PIN);
    Serial.println("[RFID OUT] Da khoi phuc lai ang-ten RC522 sau nhieu nguon");
  }
}

// Quét UID thẻ ở định dạng HEX chữ hoa; nhả phiên đọc ngay để chống treo bus SPI.
bool readCardUid(MFRC522& reader, String& cardID) {
  if (!reader.PICC_IsNewCardPresent() || !reader.PICC_ReadCardSerial()) return false;
  for (byte i = 0; i < reader.uid.size; i++) {
    cardID += String(reader.uid.uidByte[i] < 0x10 ? "0" : "");
    cardID += String(reader.uid.uidByte[i], HEX);
  }
  reader.PICC_HaltA();       // Dừng đọc thẻ hiện tại
  reader.PCD_StopCrypto1();  // Dừng mã hóa trên PCD
  cardID.toUpperCase();
  return true;
}

void setup() {
  Serial.begin(115200);
  delay(1000);
  Serial.println();
  Serial.println("===== ESP32 Parking Edge (3 Slots - 2 Gates) =====");

  // Đưa cả 2 chân SS lên HIGH trước khi khởi tạo SPI để tránh xung đột 2 slave trên đường MISO.
  pinMode(SS_IN_PIN, OUTPUT);
  digitalWrite(SS_IN_PIN, HIGH);
  pinMode(SS_OUT_PIN, OUTPUT);
  digitalWrite(SS_OUT_PIN, HIGH);

  // Hard-reset độc lập 2 module RC522 trước khi cấu hình thanh ghi.
  pinMode(RST_IN_PIN, OUTPUT);
  pinMode(RST_OUT_PIN, OUTPUT);
  digitalWrite(RST_IN_PIN, LOW);
  digitalWrite(RST_OUT_PIN, LOW);
  delay(10);
  digitalWrite(RST_IN_PIN, HIGH);
  digitalWrite(RST_OUT_PIN, HIGH);
  delay(50);

  // Khởi tạo SPI cố định (SCK=18, MISO=19, MOSI=23) và 2 đầu đọc RC522.
  SPI.begin(SPI_SCK_PIN, SPI_MISO_PIN, SPI_MOSI_PIN);
  mfrc522_IN.PCD_Init(SS_IN_PIN, RST_IN_PIN);
  delay(50);
  mfrc522_OUT.PCD_Init(SS_OUT_PIN, RST_OUT_PIN);
  delay(50);

  // Chẩn đoán nhanh đấu nối phần cứng SPI của cả 2 đầu đọc ngay khi cấp nguồn.
  byte verIn = mfrc522_IN.PCD_ReadRegister(MFRC522::VersionReg);
  printRfidVersion("IN", verIn);
  byte verOut = mfrc522_OUT.PCD_ReadRegister(MFRC522::VersionReg);
  printRfidVersion("OUT", verOut);

  // Khởi tạo 2 Servo SG90 ở trạng thái đóng barie và in kết quả gắn kênh LEDC.
  bool okIn = servoIn.attach(SERVO_IN_PIN);
  bool okOut = servoOut.attach(SERVO_OUT_PIN);
  servoIn.write(SERVO_IN_CLOSE_DEG);
  servoOut.write(SERVO_OUT_CLOSE_DEG);
  Serial.printf("[SERVO] attach IN(GPIO%d)=%s | OUT(GPIO%d)=%s\n",
                SERVO_IN_PIN, okIn ? "OK" : "FAIL",
                SERVO_OUT_PIN, okOut ? "OK" : "FAIL");

  // Khởi tạo 3 cảm biến siêu âm HC-SR04 (GPIO 34, 35 chỉ hỗ trợ INPUT chuẩn).
  for (int i = 0; i < 3; i++) {
    pinMode(trigPins[i], OUTPUT);
    digitalWrite(trigPins[i], LOW);
    pinMode(echoPins[i], INPUT);
  }
#if ENABLE_ULTRASONIC
  Serial.println("[SENSOR] ENABLE_ULTRASONIC=1 (median-of-3, loc vung mu <2cm, nguong <10cm)");
#else
  Serial.println("[SENSOR] ENABLE_ULTRASONIC=0 (che do test ban chua gan HC-SR04 -> bao 0|0|0)");
#endif

  // Kết nối Wi-Fi và in rõ tên SSID.
  Serial.print("[WiFi] Dang ket noi vao SSID: ");
  Serial.println(ssid);
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(ssid, password);
  lastWifiAttemptTime = millis();
}

void loop() {
  if (WiFi.status() != WL_CONNECTED) {
    if (wifiWasConnected) {
      Serial.println("[WiFi] Mat ket noi Wi-Fi -> dong TCP socket");
      wifiWasConnected = false;
      lastWifiAttemptTime = millis();
    } else if (millis() - lastWifiAttemptTime >= WIFI_RETRY_INTERVAL_MS) {
      Serial.print("[WiFi] Thu ket noi lai SSID: ");
      Serial.println(ssid);
      WiFi.disconnect();
      WiFi.begin(ssid, password);
      lastWifiAttemptTime = millis();
    }
    client.stop();
    delay(100);
    return;
  }

  if (!wifiWasConnected) {
    wifiWasConnected = true;
    Serial.print("[WiFi] IP ESP32: ");
    Serial.println(WiFi.localIP());
  }

  if (!client.connected()) {
    client.stop();
    if (!client.connect(serverIP, serverPort)) {
      Serial.printf("[TCP] Khong ket noi duoc Gateway %s:%d -> thu lai sau 2s\n", serverIP, serverPort);
      delay(2000);
      return;
    }
    client.setNoDelay(true); // tắt thuật toán Nagle để gửi gói IN/OUT/STATUS tức thì
    Serial.printf("[TCP] Da ket noi Gateway %s:%d\n", serverIP, serverPort);
    client.print("HELLO|ESP32\n"); // Đăng ký nhận lệnh đồng bộ barie 2 chiều từ App
    if (!sendSlotStatus(true)) return;
  } else {
    handleRemoteCommands();
    if (millis() - lastUpdateTime >= STATUS_INTERVAL_MS) {
      ensureRfidAntennaAlive();
      if (!sendSlotStatus(false)) return;
    }
  }

  String cardID = "";
  String action = "";

  // LUỒNG 1: QUÉT CỔNG VÀO
  if (readCardUid(mfrc522_IN, cardID)) {
    action = "IN";
  }
  // LUỒNG 2: QUÉT CỔNG RA
  else if (readCardUid(mfrc522_OUT, cardID)) {
    action = "OUT";
  }

  // Không có thẻ mới thì nghỉ ngắn rồi lặp lại.
  if (cardID == "") {
    delay(50);
    return;
  }

  // Xả bỏ dữ liệu tồn đọng bất thường (nếu có) trước khi gửi yêu cầu mới để chống lệch dòng đọc.
  while (client.available() > 0) {
    client.read();
  }

  String tag = "[RFID " + action + "]";
  Serial.println(tag + " Phat hien the UID=" + cardID);

  String packet = action + "|" + cardID + "\n";
  if (client.print(packet) != packet.length()) {
    Serial.println(tag + " Loi gui goi TCP -> client.stop()");
    client.stop();
    return;
  }
  Serial.print(tag + " Da gui goi: " + packet);

  String response;
  if (!readReply(response)) {
    // Hủy socket ngay để gói phản hồi trễ hoặc quá dài không làm lệch lần quẹt thẻ kế tiếp.
    client.stop();
    Serial.println(tag + " Khong nhan duoc phan hoi hop le (timeout 3000ms / >32 ky tu / dong ket noi) -> client.stop()");
    return;
  }
  Serial.println(tag + " Phan hoi Gateway: " + response);

  if (action == "IN" && response == "OPEN_IN") {
    openGateInBarrier(tag.c_str());
  } else if (action == "OUT" && response == "OPEN_OUT") {
    openGateOutBarrier(tag.c_str());
  } else {
    Serial.println(tag + " -> Tu choi mo cong, giu barie DONG (" + response + ")");
  }
  Serial.println("-------------------------");
}
