package com.embedlab.app.ui.views;

import com.embedlab.workspace.model.Practical;

/** Test access to GuideActions.put. */
public final class GuideActionsAccess {
    private GuideActionsAccess() {}
    public static String put(Practical p, String board, String which, String file, String text, String language) {
        return GuideActions.put(p, board, which, file, text, language);
    }
}
