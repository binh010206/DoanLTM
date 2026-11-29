#include <WiFi.h>
#include <SPI.h>
#include <MFRC522.h>
#include <ESP32Servo.h>

// --- CẤU HÌNH MẠNG ---
const char* ssid = "TEN_WIFI"; 
const char* password = "MAT_KHAU_WIFI"; 
const char* serverIP = "192.168.1.100";
const int serverPort = 8080;
WiFiClient client;

// --- CẤU HÌNH RFID RC522 ---
#define SS_IN_PIN   5   // SDA Cổng VÀO
#define RST_IN_PIN  22  // RST Cổng VÀO

#define SS_OUT_PIN  4   // SDA Cổng RA
#define RST_OUT_PIN 27  // RST Cổng RA (Đã tách độc lập)

MFRC522 mfrc522_IN(SS_IN_PIN, RST_IN_PIN);
MFRC522 mfrc522_OUT(SS_OUT_PIN, RST_OUT_PIN);

// --- CẤU HÌNH SERVO ---
#define SERVO_IN_PIN  25 
#define SERVO_OUT_PIN 26 
Servo servoIn;
Servo servoOut;


// Cấu hình 3 cảm biến siêu âm
const int trigPins[3] = {32, 33, 13};
const int echoPins[3] = {35, 34, 14};
const int DISTANCE_THRESHOLD = 10; // ngưỡng khoảng cách để xác định chỗ đậu xe (cm)

bool lastSlotStatus[3] = {false, false, false}; // lưu trạng thái chỗ đậu xe trước đó
unsigned long lastUpdateTime = 0; // thời gian cập nhật trạng thái chỗ đậu xe lần cuối
const unsigned long STATUS_INTERVAL_MS = 5000;
const unsigned long REPLY_TIMEOUT_MS = 3000;

// hàm đo khoảng cách
long getDistance(int trigPin, int echoPin) {
  digitalWrite(trigPin, LOW);
  delayMicroseconds(2);
  digitalWrite(trigPin, HIGH);
  delayMicroseconds(10);
  digitalWrite(trigPin, LOW);

  long duration = pulseIn(echoPin, HIGH, 20000); // thời gian phản hồi (micro giây)
  if (duration == 0) return 999;
  return duration * 0.034 / 2; // tính khoảng cách (cm)
}

bool sendSlotStatus(bool force) {
  lastUpdateTime = millis();
  bool changed = false;
  for (int i = 0; i < 3; i++) {
    bool occupied = getDistance(trigPins[i], echoPins[i]) < DISTANCE_THRESHOLD;
    changed |= occupied != lastSlotStatus[i];
    lastSlotStatus[i] = occupied;
    delay(50);
  }
  if (!force && !changed) return true;

  String packet = "STATUS|" + String(lastSlotStatus[0]) + "|" + String(lastSlotStatus[1]) + "|" + String(lastSlotStatus[2]) + "\n";
  if (client.print(packet) != packet.length()) {
    client.stop();
    return false;
  }
  Serial.print("[*] Trang thai o do: " + packet);
  return true;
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
      return true;
    } else if (reply.length() < 32) {
      reply += static_cast<char>(next);
    } else {
      return false;
    }
  }
  return false;
}


void setup() {
  Serial.begin(115200);
  delay(1000);

  // khởi tạo SPI và RFID
  SPI.begin();
  mfrc522_IN.PCD_Init(SS_IN_PIN, RST_IN_PIN);
  delay(50);
  mfrc522_OUT.PCD_Init(SS_OUT_PIN, RST_OUT_PIN);
  delay(50);

  // khởi tạo servo
  servoIn.attach(SERVO_IN_PIN);
  servoOut.attach(SERVO_OUT_PIN);
  servoIn.write(0);
  servoOut.write(0);

  // khởi tạo cảm biến siêu âm
  for (int i = 0; i < 3; i++) {
    pinMode(trigPins[i], OUTPUT);
    pinMode(echoPins[i], INPUT);
  }
  // kết nối WiFi
  Serial.print("[*] Dang ket noi vao WiFi: ");
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(ssid, password);
}

void loop() {
  if (WiFi.status() != WL_CONNECTED) {
    client.stop();
    delay(100);
    return;
  }
  if (!client.connected()) {
    client.stop();
    if (!client.connect(serverIP, serverPort)) {
      delay(2000);
      return;
    }
    Serial.println("[+] Da ket noi TCP Gateway!");
    if (!sendSlotStatus(true)) return;
  } else if (millis() - lastUpdateTime >= STATUS_INTERVAL_MS) {
    if (!sendSlotStatus(false)) return;
  }

  String cardID = "";
  String action = "";

  // LUỒNG 1: QUÉT CỔNG VÀO
  if (mfrc522_IN.PICC_IsNewCardPresent() && mfrc522_IN.PICC_ReadCardSerial()) {
    action = "IN";
    for (byte i = 0; i < mfrc522_IN.uid.size; i++) {
      cardID += String(mfrc522_IN.uid.uidByte[i] < 0x10 ? "0" : "");
      cardID += String(mfrc522_IN.uid.uidByte[i], HEX);
    }
    mfrc522_IN.PICC_HaltA(); // Dừng đọc thẻ hiện tại
    mfrc522_IN.PCD_StopCrypto1(); // Dừng mã hóa
  } 
  // LUỒNG 2: QUÉT CỔNG RA
  else if (mfrc522_OUT.PICC_IsNewCardPresent() && mfrc522_OUT.PICC_ReadCardSerial()) {
    action = "OUT";
    for (byte i = 0; i < mfrc522_OUT.uid.size; i++) {
      cardID += String(mfrc522_OUT.uid.uidByte[i] < 0x10 ? "0" : "");
      cardID += String(mfrc522_OUT.uid.uidByte[i], HEX);
    }
    mfrc522_OUT.PICC_HaltA(); // Dừng đọc thẻ hiện tại
    mfrc522_OUT.PCD_StopCrypto1(); // Dừng mã hóa
  }

  // Nếu không có thẻ nào quẹt thì lặp lại vòng lặp
  if (cardID == "") {
    delay(50);
    return;
  }

  cardID.toUpperCase(); 
  String packet = action + "|" + cardID + "\n";
  if (client.print(packet) != packet.length()) {
    client.stop();
    return;
  }
  Serial.print("[*] Da gui yeu cau: " + packet);

  String response;
  if (!readReply(response)) {
    // Bỏ socket để một phản hồi đến muộn không được dùng cho lần quẹt sau.
    client.stop();
    Serial.println("[!] Khong nhan duoc mot dong phan hoi hoan chinh!");
    return;
  }
  Serial.println("[*] Phan hoi tu server: " + response);

  if (action == "IN" && response == "OPEN_IN") {
    Serial.println("-> MO BARIE VAO...");
    servoIn.write(90); delay(3000); servoIn.write(0);
  } else if (action == "OUT" && response == "OPEN_OUT") {
    Serial.println("-> MO BARIE RA...");
    servoOut.write(90); delay(3000); servoOut.write(0);
  }
  Serial.println("-------------------------");
}
