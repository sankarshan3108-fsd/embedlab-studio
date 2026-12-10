package com.embedlab.assess.exam;

import com.embedlab.content.ContentRepository;
import com.embedlab.content.CourseModule;
import com.embedlab.content.Topic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Viva practice: the viva questions of the course topics as cards. The student answers aloud, reveals the model answer
 * and rates themselves (1 = again, 2 = hard, 3 = good). Cards rated low or never seen come first next time.
 */
public final class VivaDeck {
    private VivaDeck() {}

    public static final int AGAIN = 1, HARD = 2, GOOD = 3;

    public record Card(String key, String moduleId, String topicId, String topicTitle, String question, String answer) {}

    /** All viva cards of a module ({@code null} = all modules). */
    public static List<Card> cards(ContentRepository content, String moduleId) {
        List<Card> out = new ArrayList<>();
        for (CourseModule m : content.modules()) {
            if (moduleId != null && !m.id.equals(moduleId)) continue;
            for (Topic t : m.topics)
                for (int i = 0; i < t.viva.size(); i++)
                    out.add(new Card("viva:" + t.id + "#" + i, m.id, t.id, t.title, t.viva.get(i).q, t.viva.get(i).a));
        }
        return out;
    }

    /** A practice order: unseen and "again" cards first, then "hard", then "good"; shuffled within each group. */
    public static List<Card> session(ContentRepository content, String moduleId, Map<String, Integer> ratings, long seed) {
        List<Card> c = new ArrayList<>(cards(content, moduleId));
        Collections.shuffle(c, new Random(seed));
        c.sort(Comparator.comparingInt(card -> {
            Integer r = ratings.get(card.key());
            return r == null ? 0 : r;                      // unseen (0) and AGAIN (1) first
        }));
        return c;
    }

    /** Cards currently rated "again" — the student's weak viva questions. */
    public static List<Card> weak(ContentRepository content, Map<String, Integer> ratings) {
        return cards(content, null).stream().filter(c -> Integer.valueOf(AGAIN).equals(ratings.get(c.key()))).toList();
    }
}
