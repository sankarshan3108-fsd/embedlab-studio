package com.embedlab.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One "How do I…" entry ({@code content/help/howto.json}): a task, its steps and where the app should take you. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class HelpTopic {
    public String q;
    public String keywords = "";
    public List<String> steps = new ArrayList<>();
    /** A sidebar view (e.g. "WORKBENCH"), "dock:&lt;tab&gt;", or "tool:calc" / "tool:rtos" / "tool:example"; may be empty. */
    public String go = "";

    /** Relevance for a search text: 0 = no match. */
    public int score(String query) {
        String s = query == null ? "" : query.toLowerCase(Locale.ROOT).trim();
        if (s.isEmpty()) return 1;
        int score = 0;
        String title = q.toLowerCase(Locale.ROOT), kw = keywords.toLowerCase(Locale.ROOT);
        for (String w : s.split("\\s+")) {
            if (title.contains(w)) score += 3;
            else if (kw.contains(w)) score += 2;
            else if (String.join(" ", steps).toLowerCase(Locale.ROOT).contains(w)) score += 1;
            else return 0;                                   // every word must match somewhere
        }
        return score;
    }

    @Override public String toString() { return q; }
}
