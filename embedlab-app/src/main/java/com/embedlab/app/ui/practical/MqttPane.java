package com.embedlab.app.ui.practical;

import com.embedlab.app.ui.Icons;
import com.embedlab.mcu.net.VirtualNetwork;
import javafx.animation.AnimationTimer;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * MQTT panel: the built-in broker's topic tree and live message log, a publish box (e.g. fleet/asset_01/cmd), the
 * "Drop link" toggle to test reconnect recovery and the access point's password setting.
 */
final class MqttPane extends BorderPane {

    record Row(String time, String event, String client, String topic, String payload) {}

    private final PracticalContext ctx;
    private final TreeView<String> tree = new TreeView<>(new TreeItem<>("broker"));
    private final TableView<Row> log = new TableView<>();
    private final Label status = new Label();
    private final ToggleButton drop = new ToggleButton("Drop link");
    private final Map<String, TreeItem<String>> nodes = new HashMap<>();
    private VirtualNetwork shown;
    private int shownSize;
    private long lastRefresh;

    MqttPane(PracticalContext ctx) {
        this.ctx = ctx;
        CheckBox reject = new CheckBox("Access point rejects the password");
        reject.setSelected(ctx.practical().network.rejectPassword);
        reject.setTooltip(new Tooltip("Test what your program does when Wi-Fi fails: WiFi.status() reports WL_CONNECT_FAILED after 3 s."));
        reject.selectedProperty().addListener((o, a, v) -> {
            ctx.practical().network.rejectPassword = v;
            ctx.changed();
            VirtualNetwork n = network();
            if (n != null) n.setRejectPassword(v);
        });
        Icons.on(drop, Icons.WIFI_OFF);
        drop.setTooltip(new Tooltip("Cut the connection to the broker (Wi-Fi stays up). connected() turns false; the program must reconnect."));
        drop.selectedProperty().addListener((o, a, v) -> {
            VirtualNetwork n = network();
            if (n != null) n.setLinkUp(!v);
        });
        status.getStyleClass().add("muted");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox top = new HBox(10, status, sp, reject, drop);
        top.setAlignment(Pos.CENTER_LEFT);
        top.setPadding(new Insets(4));

        tree.setShowRoot(true);
        tree.getRoot().setExpanded(true);
        tree.setMinWidth(180);
        log.getColumns().add(col("Time (s)", Row::time, 80));
        log.getColumns().add(col("Event", Row::event, 90));
        log.getColumns().add(col("Client", Row::client, 170));
        log.getColumns().add(col("Topic", Row::topic, 200));
        log.getColumns().add(col("Payload", Row::payload, 320));
        log.getStyleClass().add("mono");
        log.setPlaceholder(new Label("No traffic yet. Run a program that calls WiFi.begin(), mqtt.setServer(\"broker.hivemq.com\", 1883) and mqtt.connect()."));
        SplitPane split = new SplitPane(tree, log);
        split.setDividerPositions(0.24);

        TextField topic = new TextField("fleet/asset_01/cmd");
        topic.setPrefColumnCount(18);
        TextField payload = new TextField();
        payload.setPromptText("payload, e.g. LOCK");
        HBox.setHgrow(payload, Priority.ALWAYS);
        CheckBox retain = new CheckBox("Retain");
        Button publish = Icons.on(new Button("Publish"), Icons.SEND);
        publish.setDefaultButton(false);
        Runnable doPublish = () -> {
            VirtualNetwork n = network();
            if (n == null) { status.setText("Press Run first — the broker exists while the simulation runs."); return; }
            if (!n.publish(0, null, topic.getText().trim(), payload.getText().getBytes(StandardCharsets.UTF_8), retain.isSelected()))
                status.setText(n.linkUp() ? "Not published: the topic must not be empty or contain + / #." : "Not published: the link is dropped.");
        };
        publish.setOnAction(e -> doPublish.run());
        payload.setOnAction(e -> doPublish.run());
        HBox bottom = new HBox(8, new Label("Topic"), topic, new Label("Payload"), payload, retain, publish);
        bottom.setAlignment(Pos.CENTER_LEFT);
        bottom.setPadding(new Insets(4));

        setTop(top);
        setCenter(split);
        setBottom(bottom);
        new AnimationTimer() {
            @Override public void handle(long t) { refresh(); }
        }.start();
    }

    private static TableColumn<Row, String> col(String title, Function<Row, String> f, double w) {
        TableColumn<Row, String> c = new TableColumn<>(title);
        c.setCellValueFactory(cd -> new SimpleStringProperty(f.apply(cd.getValue())));
        c.setPrefWidth(w);
        return c;
    }

    private VirtualNetwork network() {
        var r = ctx.sim().runner();
        return r == null ? null : r.environment().network();
    }

    private void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastRefresh < 250 || getScene() == null) return;
        lastRefresh = now;
        VirtualNetwork n = network();
        if (n != shown) {
            shown = n;
            shownSize = 0;
            log.getItems().clear();
            nodes.clear();
            tree.getRoot().getChildren().clear();
            if (n != null) {
                n.setRejectPassword(ctx.practical().network.rejectPassword);
                n.setLinkUp(!drop.isSelected());
            }
        }
        if (n == null) {
            status.setText("Broker: broker.hivemq.com:1883 (every host name reaches the built-in broker) — starts when you press Run.");
            return;
        }
        List<VirtualNetwork.Entry> fresh = n.logFrom(shownSize);
        shownSize = n.logSize();
        for (VirtualNetwork.Entry e : fresh) {
            log.getItems().add(new Row(String.format("%.3f", e.timeNs() / 1e9), label(e), e.client(), e.topic(),
                    e.payload() + (e.retained() ? "  (retained)" : "")));
            if (e.kind() == VirtualNetwork.Kind.PUBLISH) put(e.topic(), e.payload());
        }
        if (log.getItems().size() > 3000) log.getItems().remove(0, 500);
        if (!fresh.isEmpty()) log.scrollTo(log.getItems().size() - 1);
        List<String> clients = n.connectedClients();
        status.setText((n.linkUp() ? "Broker up" : "Link DROPPED") + " · " + clients.size() + " client(s)"
                + (clients.isEmpty() ? "" : ": " + String.join(", ", clients)) + " · " + n.topics().size() + " topic(s)");
    }

    private static String label(VirtualNetwork.Entry e) {
        return switch (e.kind()) {
            case WIFI -> "Wi-Fi";
            case CONNECT -> "connect";
            case DISCONNECT -> "disconnect";
            case SUBSCRIBE -> "subscribe";
            case PUBLISH -> "publish";
            case DELIVER -> "→ delivered";
            case LINK -> "link";
        };
    }

    /** Topic tree: one node per level; a leaf shows the last payload. */
    private void put(String topic, String payload) {
        String[] parts = topic.split("/");
        TreeItem<String> parent = tree.getRoot();
        StringBuilder path = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) path.append('/');
            path.append(parts[i]);
            TreeItem<String> node = nodes.get(path.toString());
            if (node == null) {
                node = new TreeItem<>(parts[i]);
                node.setExpanded(true);
                parent.getChildren().add(node);
                nodes.put(path.toString(), node);
            }
            if (i == parts.length - 1) {
                String p = payload.length() > 40 ? payload.substring(0, 40) + "…" : payload;
                node.setValue(parts[i] + "  =  " + p);
            }
            parent = node;
        }
    }
}
