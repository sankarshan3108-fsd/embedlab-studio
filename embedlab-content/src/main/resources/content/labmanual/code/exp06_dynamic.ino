#include <WiFi.h>
#include <PubSubClient.h>
const char* SSID = "LAB_WIFI";
const char* PASS = "LAB_PASSWORD";
const char* BROKER = "broker.hivemq.com";
WiFiClient espClient;
PubSubClient mqtt(espClient);
const int LINK_LED = 2;
void reconnectMQTT() {
  while (!mqtt.connected()) {
    digitalWrite(LINK_LED, LOW);
    if (mqtt.connect("ESP32_AssetTracker_01")) {
      digitalWrite(LINK_LED, HIGH);
      mqtt.subscribe("fleet/asset_01/cmd");
    } else {
      delay(2000);
    }
  }
}
void setup() {
  Serial.begin(115200);
  pinMode(LINK_LED, OUTPUT);
  WiFi.begin(SSID, PASS);
  while (WiFi.status() != WL_CONNECTED) delay(500);
  mqtt.setServer(BROKER, 1883);
}
void loop() {
  if (!mqtt.connected()) reconnectMQTT();
  mqtt.loop();
  int batRaw = analogRead(34);
  char msg[64];
  snprintf(msg, sizeof(msg), "{\"bat_adc\":%d,\"uptime_s\":%lu}", batRaw, millis() / 1000);
  mqtt.publish("fleet/asset_01/telemetry", msg);
  Serial.println(msg);
  delay(3000);
}
