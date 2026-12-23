package com.embedlab.clang.hal;

import com.embedlab.clang.ast.Ast;
import com.embedlab.clang.ast.CType;
import com.embedlab.clang.rt.Builtin;
import com.embedlab.clang.rt.Builtins;
import com.embedlab.clang.rt.Runtime;
import com.embedlab.clang.rt.Val;
import com.embedlab.core.SimEvent;
import com.embedlab.mcu.ArduinoMcu;
import com.embedlab.mcu.net.VirtualNetwork;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.embedlab.clang.ast.CType.*;

/**
 * ESP32 WiFi (station) and the PubSubClient MQTT library on the simulated network: WiFi.begin connects to a built-in
 * access point after ≈ 1.2 s; every broker host name resolves to the built-in broker.
 */
public final class NetLib {
    private NetLib() {}

    public static final int WL_IDLE_STATUS = 0, WL_CONNECTED = 3, WL_CONNECT_FAILED = 4, WL_DISCONNECTED = 6;
    public static final int MQTT_CONNECTION_TIMEOUT = -4, MQTT_CONNECTION_LOST = -3, MQTT_CONNECT_FAILED = -2, MQTT_DISCONNECTED = -1, MQTT_CONNECTED = 0;

    /** Constants for WiFi.h and PubSubClient.h. */
    public static final String WIFI_DEFINES = """
            #define WL_IDLE_STATUS 0
            #define WL_NO_SSID_AVAIL 1
            #define WL_SCAN_COMPLETED 2
            #define WL_CONNECTED 3
            #define WL_CONNECT_FAILED 4
            #define WL_CONNECTION_LOST 5
            #define WL_DISCONNECTED 6
            #define WIFI_OFF 0
            #define WIFI_STA 1
            #define WIFI_AP 2
            #define WIFI_AP_STA 3
            """;
    public static final String MQTT_DEFINES = """
            #define MQTT_CONNECTION_TIMEOUT -4
            #define MQTT_CONNECTION_LOST -3
            #define MQTT_CONNECT_FAILED -2
            #define MQTT_DISCONNECTED -1
            #define MQTT_CONNECTED 0
            #define MQTT_MAX_PACKET_SIZE 256
            #define MQTT_KEEPALIVE 15
            """;

    /** Per-run state: Wi-Fi of this board and one entry per PubSubClient object. */
    public static final class State {
        public State() {}
        long wifiBeginNs = -1;
        String ssid = "";
        boolean failReported, connectReported;
        final Map<String, Client> clients = new HashMap<>();
    }

    static final class Client {
        String host = "";
        int port;
        String clientId = "";
        VirtualNetwork.Session session;
        int state = MQTT_DISCONNECTED;
        Ast.Function callback;
        int bufferSize = 256;
    }

    private static ArduinoMcu mcu(Runtime rt) { return (ArduinoMcu) rt.mcu(); }
    private static VirtualNetwork net(Runtime rt) { return mcu(rt).network(); }
    private static long now(Runtime rt) { long t = rt.mcu().timeNs(); net(rt).touch(t); return t; }

    private static Client client(Runtime rt) { return rt.state(State.class).clients.computeIfAbsent(rt.self(), k -> new Client()); }

    /** Wi-Fi status at the current time (connects after WIFI_CONNECT_NS; a rejected password fails after WIFI_FAIL_NS). */
    static int wifiStatus(Runtime rt) {
        State s = rt.state(State.class);
        if (s.wifiBeginNs < 0) return WL_IDLE_STATUS;
        long el = now(rt) - s.wifiBeginNs;
        VirtualNetwork n = net(rt);
        ArduinoMcu m = mcu(rt);
        if (n.rejectPassword()) {
            if (el < VirtualNetwork.WIFI_FAIL_NS) return WL_DISCONNECTED;
            if (!s.failReported) {
                s.failReported = true;
                n.wifiEvent(now(rt), m.name(), "Wi-Fi \"" + s.ssid + "\": authentication failed (wrong password)");
                m.log().add(now(rt), m.name(), SimEvent.Kind.PERIPHERAL, "Wi-Fi: wrong password for \"" + s.ssid + "\" (AUTH_FAIL)");
                m.wifiStatus = "wrong password";
            }
            return WL_CONNECT_FAILED;
        }
        if (el < VirtualNetwork.WIFI_CONNECT_NS) return WL_DISCONNECTED;
        if (!s.connectReported) {
            s.connectReported = true;
            n.wifiEvent(s.wifiBeginNs + VirtualNetwork.WIFI_CONNECT_NS, m.name(), "Wi-Fi \"" + s.ssid + "\" connected, IP " + ip(m));
            m.log().add(s.wifiBeginNs + VirtualNetwork.WIFI_CONNECT_NS, m.name(), SimEvent.Kind.PERIPHERAL,
                    "Wi-Fi connected to \"" + s.ssid + "\" (IP " + ip(m) + ")");
            m.wifiStatus = "connected to " + s.ssid;
        }
        return WL_CONNECTED;
    }

    private static String ip(ArduinoMcu m) { return "192.168.4." + (2 + Math.floorMod(m.name().hashCode(), 200)); }

    private static Val str(Runtime rt, String s) {
        long a = rt.scratch();
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < b.length && i < 63; i++) rt.store(a + i, 1, b[i]);
        rt.store(a + Math.min(b.length, 63), 1, 0);
        return Val.ofInt(new CType.Ptr(CHAR), a);
    }

    static void install(Builtins b) {
        CType charPtr = new CType.Ptr(CHAR);
        // ---------------------------------------------------------------- WiFi
        b.addObject("WiFi");
        b.add(new Builtin("WiFi", "begin", INT, List.of(charPtr), true, 2000,
                "WiFi.begin(ssid, password): starts joining the access point; poll WiFi.status() until WL_CONNECTED (≈ 1.2 s in EmbedLab).",
                (rt, a) -> {
                    State s = rt.state(State.class);
                    s.ssid = rt.readString(a[0].i);
                    s.wifiBeginNs = now(rt);
                    s.failReported = s.connectReported = false;
                    mcu(rt).wifiStatus = "connecting to " + s.ssid;
                    net(rt).wifiEvent(s.wifiBeginNs, mcu(rt).name(), "WiFi.begin(\"" + s.ssid + "\")");
                    return Val.ofInt(WL_DISCONNECTED);
                }));
        b.method("WiFi", "status", INT, List.of(), false, 120, "WL_CONNECTED (3) once joined; WL_DISCONNECTED (6) while joining; WL_CONNECT_FAILED (4) for a wrong password.",
                (rt, a) -> Val.ofInt(wifiStatus(rt)));
        b.add(new Builtin("WiFi", "mode", BOOL, List.of(INT), false, 200, "WIFI_STA: station mode (the default).", (rt, a) -> Val.ofInt(BOOL, 1)));
        b.add(new Builtin("WiFi", "disconnect", BOOL, List.of(), true, 400, "Leaves the access point.", (rt, a) -> {
            State s = rt.state(State.class);
            s.wifiBeginNs = -1;
            mcu(rt).wifiStatus = "disconnected";
            for (Client c : s.clients.values()) { net(rt).disconnect(now(rt), c.session); c.session = null; c.state = MQTT_DISCONNECTED; }
            return Val.ofInt(BOOL, 1);
        }));
        b.method("WiFi", "isConnected", BOOL, List.of(), false, 120, "True when WiFi.status() == WL_CONNECTED.",
                (rt, a) -> Val.ofInt(BOOL, wifiStatus(rt) == WL_CONNECTED ? 1 : 0));
        b.method("WiFi", "RSSI", INT, List.of(), false, 200, "Signal strength in dBm (simulated: −58 dBm).",
                (rt, a) -> Val.ofInt(wifiStatus(rt) == WL_CONNECTED ? -58 : 0));
        b.method("WiFi", "localIP", charPtr, List.of(), false, 100, "The board's IP address as text (simulated network 192.168.4.x).",
                (rt, a) -> str(rt, wifiStatus(rt) == WL_CONNECTED ? ip(mcu(rt)) : "0.0.0.0"));
        b.method("WiFi", "SSID", charPtr, List.of(), false, 100, "Name of the joined network.", (rt, a) -> str(rt, rt.state(State.class).ssid));

        // ---------------------------------------------------------------- WiFiClient (TCP socket used by PubSubClient)
        b.addClass("WiFiClient");
        b.method("WiFiClient", "connected", BOOL, List.of(), false, 40, "True while the TCP connection is open.",
                (rt, a) -> Val.ofInt(BOOL, wifiStatus(rt) == WL_CONNECTED ? 1 : 0));

        // ---------------------------------------------------------------- PubSubClient
        String c = "PubSubClient";
        b.addClass(c);
        b.add(new Builtin(c, "<init>", VOID, List.of(), true, 0, "PubSubClient mqtt(espClient);", (rt, a) -> Val.VOID));
        b.method(c, "setServer", VOID, List.of(charPtr, INT), false, 60,
                "Broker host and port (EmbedLab: every host resolves to the built-in broker; port 1883).", (rt, a) -> {
                    Client cl = client(rt);
                    cl.host = rt.readString(a[0].i);
                    cl.port = (int) a[1].i;
                    if (cl.port != 1883) rt.warn(rt.self() + ".setServer(\"" + cl.host + "\", " + cl.port + "): the built-in broker listens on 1883 (plain MQTT); "
                            + "EmbedLab connects there anyway.");
                    return Val.VOID;
                });
        b.method(c, "setCallback", VOID, List.of(Builtin.FUNCTION), false, 20,
                "void callback(char* topic, byte* payload, unsigned int length) — runs inside mqtt.loop() for each message on a subscribed topic.",
                (rt, a) -> { client(rt).callback = (Ast.Function) a[0].obj; return Val.VOID; });
        b.add(new Builtin(c, "connect", BOOL, List.of(charPtr), true, 2000,
                "connect(clientId[, user, password]): opens the MQTT session. Needs Wi-Fi; blocks ≈ 40 ms, or ≈ 3 s and returns false if the broker is unreachable.",
                (rt, a) -> {
                    Client cl = client(rt);
                    ArduinoMcu m = mcu(rt);
                    cl.clientId = rt.readString(a[0].i);
                    if (cl.host.isEmpty()) {
                        rt.warn(rt.self() + ".connect() before " + rt.self() + ".setServer(broker, 1883) — no broker to connect to.");
                        cl.state = MQTT_CONNECT_FAILED;
                        return Val.ofInt(BOOL, 0);
                    }
                    if (wifiStatus(rt) != WL_CONNECTED) {
                        rt.warn(rt.self() + ".connect(): Wi-Fi is not connected — wait for WiFi.status() == WL_CONNECTED first.");
                        cl.state = MQTT_CONNECT_FAILED;
                        return Val.ofInt(BOOL, 0);
                    }
                    VirtualNetwork n = net(rt);
                    if (!n.linkUp()) {
                        rt.idle(m.nsToCycles(VirtualNetwork.MQTT_TIMEOUT_NS));
                        cl.state = MQTT_CONNECTION_TIMEOUT;
                        cl.session = null;
                        m.mqttStatus = "broker unreachable";
                        m.log().add(now(rt), m.name(), SimEvent.Kind.PERIPHERAL, "MQTT connect to " + cl.host + " timed out (link down)");
                        return Val.ofInt(BOOL, 0);
                    }
                    rt.idle(m.nsToCycles(VirtualNetwork.MQTT_CONNECT_NS));
                    cl.session = n.connect(now(rt), cl.clientId);
                    if (cl.session == null) { cl.state = MQTT_CONNECTION_TIMEOUT; return Val.ofInt(BOOL, 0); }
                    cl.state = MQTT_CONNECTED;
                    m.mqttStatus = "connected to " + cl.host + " as " + cl.clientId;
                    m.log().add(now(rt), m.name(), SimEvent.Kind.PERIPHERAL, "MQTT connected to " + cl.host + ":" + cl.port + " as " + cl.clientId);
                    return Val.ofInt(BOOL, 1);
                }));
        b.method(c, "connected", BOOL, List.of(), false, 60, "True while the MQTT session is open (false after the link drops).", (rt, a) -> {
            Client cl = client(rt);
            if (cl.session != null && !cl.session.open()) {
                ArduinoMcu m = mcu(rt);
                m.log().add(now(rt), m.name(), SimEvent.Kind.PERIPHERAL, "MQTT connection lost (" + cl.session.closeReason() + ")");
                m.mqttStatus = "connection lost";
                cl.session = null;
                cl.state = MQTT_CONNECTION_LOST;
            }
            return Val.ofInt(BOOL, cl.session != null ? 1 : 0);
        });
        b.method(c, "state", INT, List.of(), false, 10, "0 connected, −1 disconnected, −2 connect failed, −3 connection lost, −4 timeout.",
                (rt, a) -> Val.ofInt(client(rt).state));
        b.add(new Builtin(c, "publish", BOOL, List.of(charPtr, charPtr), true, 800,
                "publish(topic, payload[, retained]): sends a message; false if not connected or the packet exceeds the buffer (256 bytes).",
                (rt, a) -> {
                    Client cl = client(rt);
                    String topic = rt.readString(a[0].i);
                    byte[] payload = rt.readString(a[1].i).getBytes(StandardCharsets.UTF_8);
                    boolean retain = a.length > 2 && a[2].i != 0;
                    if (cl.session == null || !cl.session.open()) return Val.ofInt(BOOL, 0);
                    int packet = 5 + 2 + topic.length() + payload.length;
                    if (packet > cl.bufferSize) {
                        rt.warn(rt.self() + ".publish(\"" + topic + "\"): the packet (" + packet + " bytes) is larger than the client buffer ("
                                + cl.bufferSize + " bytes) — nothing is sent. Call " + rt.self() + ".setBufferSize(512) in setup().");
                        return Val.ofInt(BOOL, 0);
                    }
                    rt.work(payload.length * 20L);
                    return Val.ofInt(BOOL, net(rt).publish(now(rt), cl.session, topic, payload, retain) ? 1 : 0);
                }));
        b.add(new Builtin(c, "subscribe", BOOL, List.of(charPtr), true, 600, "Subscribes to a topic filter (+ one level, # the rest).", (rt, a) -> {
            Client cl = client(rt);
            return Val.ofInt(BOOL, cl.session != null && net(rt).subscribe(now(rt), cl.session, rt.readString(a[0].i)) ? 1 : 0);
        }));
        b.method(c, "unsubscribe", BOOL, List.of(charPtr), false, 400, "Stops a subscription.", (rt, a) -> {
            Client cl = client(rt);
            return Val.ofInt(BOOL, cl.session != null && net(rt).unsubscribe(now(rt), cl.session, rt.readString(a[0].i)) ? 1 : 0);
        });
        b.method(c, "loop", BOOL, List.of(), false, 300,
                "Call often: keeps the session alive and delivers received messages to the callback. Returns false if not connected.", (rt, a) -> {
                    Client cl = client(rt);
                    if (cl.session == null || !cl.session.open()) return Val.ofInt(BOOL, 0);
                    VirtualNetwork.Message msg;
                    while ((msg = cl.session.poll()) != null) {
                        net(rt).delivered(now(rt), cl.session, msg);
                        if (cl.callback == null) continue;
                        byte[] t = msg.topic().getBytes(StandardCharsets.UTF_8);
                        byte[] tz = java.util.Arrays.copyOf(t, t.length + 1);
                        rt.callWith(cl.callback, tz, msg.payload(), (long) msg.payload().length);
                    }
                    return Val.ofInt(BOOL, 1);
                });
        b.method(c, "disconnect", VOID, List.of(), false, 200, "Closes the MQTT session.", (rt, a) -> {
            Client cl = client(rt);
            net(rt).disconnect(now(rt), cl.session);
            cl.session = null;
            cl.state = MQTT_DISCONNECTED;
            mcu(rt).mqttStatus = "disconnected";
            return Val.VOID;
        });
        b.method(c, "setBufferSize", BOOL, List.of(UINT), false, 40, "Maximum packet size (default 256 bytes).", (rt, a) -> {
            client(rt).bufferSize = (int) Math.max(32, a[0].i);
            return Val.ofInt(BOOL, 1);
        });
        b.method(c, "setKeepAlive", VOID, List.of(UINT), false, 10, "Keep-alive interval in seconds (default 15).", (rt, a) -> Val.VOID);
    }
}
