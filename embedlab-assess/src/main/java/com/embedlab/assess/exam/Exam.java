package com.embedlab.assess.exam;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * A module test or the mock exam: a fixed list of questions, a time limit and grading with per-module breakdown.
 * MCQs carry 1 mark, numericals 2. A seed makes the same paper reproducible.
 */
public final class Exam {

    public enum Kind { MODULE_TEST, MOCK_EXAM }

    public final Kind kind;
    public final String title;
    public final String key;              // progress key, e.g. "test:m07-peripherals" or "mock"
    public final List<Question> questions;
    public final int minutes;

    private Exam(Kind kind, String title, String key, List<Question> questions, int minutes) {
        this.kind = kind; this.title = title; this.key = key; this.questions = List.copyOf(questions); this.minutes = minutes;
    }

    public int totalMarks() { return questions.stream().mapToInt(Question::marks).sum(); }

    /** A module test: {@code mcqs} random quick-check questions plus up to {@code numericals} calculations; 1.5 min per mark. */
    public static Exam moduleTest(QuestionBank bank, String moduleId, int mcqs, int numericals, long seed) {
        Random r = new Random(seed);
        List<Question> pool = new ArrayList<>(bank.mcqs(moduleId));
        if (pool.isEmpty()) throw new IllegalArgumentException("Module " + moduleId + " has no questions.");
        Collections.shuffle(pool, r);
        List<Question> qs = new ArrayList<>(pool.subList(0, Math.min(mcqs, pool.size())));
        qs.addAll(bank.numericals(moduleId, numericals, r));
        String name = bank.modules().stream().filter(m -> m.id.equals(moduleId)).map(m -> "Module " + m.number + " test — " + m.title)
                .findFirst().orElse(moduleId);
        int marks = qs.stream().mapToInt(Question::marks).sum();
        return new Exam(Kind.MODULE_TEST, name, "test:" + moduleId, qs, Math.max(5, (int) Math.ceil(marks * 1.5)));
    }

    /**
     * The mock exam: questions from every module (two quick-check questions each, more from the core modules 4–9),
     * plus one numerical from each module that has numericals. 60 minutes.
     */
    public static Exam mockExam(QuestionBank bank, long seed) {
        Random r = new Random(seed);
        List<Question> qs = new ArrayList<>();
        for (var m : bank.modules()) {
            List<Question> pool = new ArrayList<>(bank.mcqs(m.id));
            Collections.shuffle(pool, r);
            int n = m.number >= 4 && m.number <= 9 ? 3 : 2;
            qs.addAll(pool.subList(0, Math.min(n, pool.size())));
            qs.addAll(bank.numericals(m.id, 1, r));
        }
        Collections.shuffle(qs, r);
        return new Exam(Kind.MOCK_EXAM, "Mock exam — all modules", "mock", qs, 60);
    }

    // ------------------------------------------------------------------ grading

    public record ModuleScore(String moduleId, int marks, int total) {
        public int percent() { return total == 0 ? 0 : Math.round(100f * marks / total); }
    }

    public record Result(int marks, int total, boolean[] correct, Map<String, ModuleScore> byModule, long secondsUsed, boolean timedOut) {
        public int percent() { return total == 0 ? 0 : Math.round(100f * marks / total); }
        /** Common grade bands: ≥ 85 % distinction, ≥ 60 % first class, ≥ 40 % pass. */
        public String grade() {
            int p = percent();
            return p >= 85 ? "Distinction" : p >= 60 ? "First class" : p >= 40 ? "Pass" : "Needs more practice";
        }
        /** Modules below 60 %, weakest first. */
        public List<String> weakModules() {
            return byModule.values().stream().filter(s -> s.percent() < 60).sorted((a, b) -> a.percent() - b.percent())
                    .map(ModuleScore::moduleId).toList();
        }
    }

    /** Grades the answers (index-aligned with {@link #questions}; null or blank = not answered). */
    public Result grade(List<String> answers, long secondsUsed) {
        int marks = 0;
        boolean[] ok = new boolean[questions.size()];
        Map<String, int[]> mod = new LinkedHashMap<>();
        for (int i = 0; i < questions.size(); i++) {
            Question q = questions.get(i);
            String a = i < answers.size() ? answers.get(i) : null;
            ok[i] = a != null && !a.isBlank() && q.isCorrect(a);
            if (ok[i]) marks += q.marks();
            int[] m = mod.computeIfAbsent(q.moduleId(), k -> new int[2]);
            if (ok[i]) m[0] += q.marks();
            m[1] += q.marks();
        }
        Map<String, ModuleScore> by = new LinkedHashMap<>();
        mod.forEach((k, v) -> by.put(k, new ModuleScore(k, v[0], v[1])));
        return new Result(marks, totalMarks(), ok, by, secondsUsed, secondsUsed >= minutes * 60L);
    }
}
