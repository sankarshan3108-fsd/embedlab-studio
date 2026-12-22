package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.content.labmanual.Experiment;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

/** One experiment guide page. */
public final class GuidePage {
    private final VBox page = new VBox();

    public GuidePage(AppContext ctx, MainWindow window, Experiment e) {
        page.getStyleClass().add("page");
        Label eyebrow = new Label("MODULE " + e.module + " · EXPERIMENT " + e.number + " · " + e.co);
        eyebrow.getStyleClass().add("eyebrow");
        Label title = new Label(e.title);
        title.getStyleClass().add("page-title");
        title.setWrapText(true);
        FlowPane tags = new FlowPane(6, 6);
        for (String b : e.boards) {
            Label t = new Label(boardName(b));
            t.getStyleClass().add("tag");
            tags.getChildren().add(t);
        }
        page.getChildren().addAll(eyebrow, title, tags);
        if (e.description != null) {
            Label d = new Label(e.description);
            d.setWrapText(true);
            page.getChildren().add(d);
        }
    }

    public Node node() { return page; }

    static String boardName(String id) {
        return switch (id) {
            case "ESP32" -> "ESP32 DevKit V1";
            case "UNO" -> "Arduino Uno";
            case "LPC2148" -> "LPC2148 (ARM7TDMI-S)";
            case "ARM7" -> "ARM7TDMI core";
            case "FPGA" -> "FPGA board";
            default -> id;
        };
    }
}
