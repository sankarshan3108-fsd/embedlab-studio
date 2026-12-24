package com.embedlab.app.ui.views;

import com.embedlab.app.AppContext;
import com.embedlab.app.session.PracticalSession;
import com.embedlab.app.ui.MainWindow;
import com.embedlab.app.ui.View;
import com.embedlab.app.ui.practical.PracticalView;
import com.embedlab.workspace.io.PracticalIO;
import com.embedlab.workspace.io.RecentFiles;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Workspace: when no practical is open, shows only the student's own recent practicals plus
 * "New Practical" and "Open…". Otherwise shows the open practical's tabs.
 */
public final class WorkspaceView implements View {
    private final AppContext ctx;
    private final MainWindow window;
    private final StackPane root = new StackPane();
    private PracticalView practicalView;
    private MainWindow.Nav pendingTab;

    public WorkspaceView(AppContext ctx, MainWindow window) {
        this.ctx = ctx;
        this.window = window;
        ctx.sessionProperty().addListener((o, a, b) -> sessionChanged(b));
        // a practical may already be open (opened from Home, a file argument, or crash recovery)
        if (ctx.session() != null) sessionChanged(ctx.session());
    }

    private void sessionChanged(PracticalSession b) {
        if (practicalView != null) practicalView.dispose();
        practicalView = b == null ? null : new PracticalView(ctx, window, b);
        if (practicalView != null && pendingTab != null) practicalView.showTab(pendingTab);
        refresh();
    }

    @Override public Node node() { return root; }

    @Override public void onShow() { refresh(); }

    public PracticalView practicalView() { return practicalView; }

    /** The practical was changed from outside (a guide copied a program into it): rebuild its views. */
    public void reload() {
        sessionChanged(ctx.session());                     // dispose() of the old view stops its simulation
    }

    /** Workbench / Code / Instruments / Compare sidebar entries select a tab of the open practical. */
    public void showTab(MainWindow.Nav nav) {
        pendingTab = nav;
        if (practicalView != null) practicalView.showTab(nav);
    }

    private void refresh() {
        if (practicalView != null) {
            root.getChildren().setAll(practicalView.node());
        } else {
            root.getChildren().setAll(buildHome());
        }
    }

    private Node buildHome() {
        VBox page = new VBox();
        page.getStyleClass().add("page");
        Label title = new Label("My Practicals");
        title.getStyleClass().add("page-title");
        Label sub = new Label("Your practicals are files you own (.embl). Create a new one or open one from anywhere on your computer.");
        sub.getStyleClass().add("page-subtitle");
        sub.setWrapText(true);
        Button n = com.embedlab.app.ui.Icons.on(new Button("New practical"), com.embedlab.app.ui.Icons.NEW);
        n.getStyleClass().addAll("big-action", "accent");
        n.setOnAction(e -> window.fileActions().newPractical());
        Button o = com.embedlab.app.ui.Icons.on(new Button("Open…"), com.embedlab.app.ui.Icons.OPEN);
        o.getStyleClass().add("big-action");
        o.setOnAction(e -> window.fileActions().open());
        page.getChildren().addAll(title, sub, new HBox(10, n, o));

        if (pendingTab != null && pendingTab != MainWindow.Nav.WORKSPACE) {
            Label hint = new Label("The " + pendingTab.label + " belongs to a practical — create or open one first.");
            hint.getStyleClass().add("hint");
            page.getChildren().add(hint);
        }

        Label recentTitle = new Label("Recent practicals");
        recentTitle.getStyleClass().add("section-title");
        page.getChildren().add(recentTitle);
        FlowPane cards = new FlowPane(12, 12);
        SimpleDateFormat fmt = new SimpleDateFormat("dd MMM yyyy, HH:mm");
        for (RecentFiles.Entry e : ctx.recent().entries()) {
            cards.getChildren().add(card(e, fmt));
        }
        if (cards.getChildren().isEmpty()) {
            Label none = new Label("No practicals yet. Start from an experiment in the Lab Manual, or press \"New practical\" for a blank workspace.");
            none.getStyleClass().add("muted");
            page.getChildren().add(none);
        } else {
            page.getChildren().add(cards);
        }
        ScrollPane sp = new ScrollPane(page);
        sp.setFitToWidth(true);
        return sp;
    }

    private Node card(RecentFiles.Entry e, SimpleDateFormat fmt) {
        Path p = Path.of(e.path);
        boolean exists = e.exists();
        StackPane thumbBox = new StackPane();
        thumbBox.setPrefSize(220, 130);
        thumbBox.setMinSize(220, 130);
        thumbBox.setStyle("-fx-background-color: -el-canvas; -fx-background-radius: 3; -fx-border-color: -el-border; -fx-border-radius: 3;");
        if (exists) {
            byte[] png = PracticalIO.readThumbnail(p);
            if (png != null) {
                ImageView iv = new ImageView(new Image(new ByteArrayInputStream(png)));
                iv.setFitWidth(216);
                iv.setFitHeight(126);
                iv.setPreserveRatio(true);
                thumbBox.getChildren().add(iv);
            } else thumbBox.getChildren().add(com.embedlab.app.ui.Icons.of(com.embedlab.app.ui.Icons.CIRCUIT, 28));
        } else {
            thumbBox.getChildren().add(new Label("File missing"));
        }
        Label t = new Label(e.title == null ? p.getFileName().toString() : e.title);
        t.getStyleClass().add("card-title");
        t.setMaxWidth(220);
        String modified;
        try {
            modified = exists ? "Modified " + fmt.format(new Date(java.nio.file.Files.getLastModifiedTime(p).toMillis())) : "Not found";
        } catch (Exception ex) {
            modified = "";
        }
        Label m = new Label(modified);
        m.getStyleClass().add("muted");
        Label path = new Label(e.path);
        path.getStyleClass().add("muted");
        path.setMaxWidth(220);
        path.setWrapText(true);
        VBox card = new VBox(6, thumbBox, t, m, path);
        card.setAlignment(Pos.TOP_LEFT);
        card.getStyleClass().addAll("card", "clickable");
        card.setPrefWidth(250);
        card.setOpacity(exists ? 1 : 0.55);
        card.setOnMouseClicked(ev -> {
            if (ev.getButton() == javafx.scene.input.MouseButton.PRIMARY) window.fileActions().open(p);
        });
        ContextMenu cm = new ContextMenu();
        MenuItem open = new MenuItem("Open");
        open.setOnAction(a -> window.fileActions().open(p));
        MenuItem reveal = new MenuItem("Show folder");
        reveal.setOnAction(a -> {
            Path parent = p.toAbsolutePath().getParent();
            if (parent != null) ctx.hostServices().showDocument(parent.toUri().toString());
        });
        MenuItem remove = new MenuItem("Remove from list");
        remove.setOnAction(a -> { ctx.recent().remove(e.path); refresh(); });
        cm.getItems().addAll(open, reveal, remove);
        card.setOnContextMenuRequested(ev -> cm.show(card, ev.getScreenX(), ev.getScreenY()));
        return card;
    }

    @SuppressWarnings("unused")
    private PracticalSession session() { return ctx.session(); }
}
