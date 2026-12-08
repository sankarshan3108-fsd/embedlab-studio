package com.embedlab.app.ui.practical;

/** Creates the content for each practical tab. */
final class PracticalTabs {
    private PracticalTabs() {}

    static PracticalTab create(String name, PracticalContext ctx) {
        return switch (name) {
            case PracticalView.CIRCUIT -> new com.embedlab.app.ui.workbench.WorkbenchTab(ctx);
            case PracticalView.RECORD -> new RecordHeaderTab(ctx);
            default -> null;
        };
    }
}
