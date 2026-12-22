package com.embedlab.assess.exam;

import com.embedlab.content.ContentRepository;
import com.embedlab.content.CourseModule;
import com.embedlab.content.Topic;
import com.embedlab.core.calc.Formulas;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

/**
 * All assessment questions: every quick-check MCQ of the course topics, plus numerical questions generated from the
 * course formulas with random but realistic values (a seed makes a test reproducible). Numerical answers are computed
 * with {@link Formulas}, the same tested code the calculators use.
 */
public final class QuestionBank {

    private final ContentRepository content;
    private final Map<String, List<Question>> mcqByModule = new LinkedHashMap<>();
    private final Map<String, List<Function<Random, Question>>> generators = new LinkedHashMap<>();

    public QuestionBank(ContentRepository content) {
        this.content = content;
        for (CourseModule m : content.modules()) {
            List<Question> l = new ArrayList<>();
            for (Topic t : m.topics)
                for (int i = 0; i < t.quiz.size(); i++) {
                    Topic.Mcq q = t.quiz.get(i);
                    l.add(new Question.Mcq(t.id + "#" + i, m.id, t.id, q.q, List.copyOf(q.options), q.answer,
                            q.explain == null || q.explain.isBlank() ? "" : q.explain));
                }
            mcqByModule.put(m.id, l);
        }
        registerGenerators();
    }

    public List<CourseModule> modules() { return content.modules(); }

    public List<Question> mcqs(String moduleId) { return mcqByModule.getOrDefault(moduleId, List.of()); }

    public int generatorCount(String moduleId) { return generators.getOrDefault(moduleId, List.of()).size(); }

    /** {@code count} numerical questions for a module (cycling through its generators), or none if it has none. */
    public List<Question> numericals(String moduleId, int count, Random rnd) {
        List<Function<Random, Question>> g = generators.getOrDefault(moduleId, List.of());
        List<Question> out = new ArrayList<>();
        if (g.isEmpty()) return out;
        List<Function<Random, Question>> order = new ArrayList<>(g);
        java.util.Collections.shuffle(order, rnd);
        for (int i = 0; i < count; i++) out.add(order.get(i % order.size()).apply(rnd));
        return out;
    }

    // ------------------------------------------------------------------ generators

    private void gen(String module, Function<Random, Question> f) {
        generators.computeIfAbsent(module, k -> new ArrayList<>()).add(f);
    }

    private static <T> T pick(Random r, List<T> l) { return l.get(r.nextInt(l.size())); }
    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.3g", v);
    }
    private static String uid(String kind, Random r) { return kind + "-" + Integer.toHexString(r.nextInt(1 << 24)); }

    private void registerGenerators() {
        // Numerical generators are registered per 25CS211 module by the course content (Phase 9).
        NumericalGenerators.register(this::gen);
    }
}
