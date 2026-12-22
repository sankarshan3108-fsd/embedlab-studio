package com.embedlab.assess.exam;

import java.util.List;
import java.util.Locale;

/** One assessment question: multiple choice (from the topic quizzes) or numerical (generated with real formulas). */
public sealed interface Question permits Question.Mcq, Question.Numeric {

    String id();
    String moduleId();
    String topicId();
    String text();
    int marks();
    /** Explanation shown in the review after submitting. */
    String explain();

    /** Correct when the answer matches (MCQ: option index as text; numeric: within tolerance). */
    boolean isCorrect(String answer);

    String correctAnswerText();

    record Mcq(String id, String moduleId, String topicId, String text, List<String> options, int answer, String explain)
            implements Question {
        @Override public int marks() { return 1; }
        @Override public boolean isCorrect(String a) {
            try { return a != null && Integer.parseInt(a.trim()) == answer; }
            catch (NumberFormatException e) { return false; }
        }
        @Override public String correctAnswerText() { return options.get(answer); }
    }

    /**
     * A numerical question; the answer is accepted within {@code tolerance} (relative, e.g. 0.02 = ±2 %) or exactly
     * for integer register values (tolerance 0). Answers may use engineering notation ("4.7k", "130", "0xFC18").
     */
    record Numeric(String id, String moduleId, String topicId, String text, double answer, String unit, double tolerance,
                   String explain) implements Question {
        @Override public int marks() { return 2; }
        @Override public boolean isCorrect(String a) {
            Double v = valueIn(a, unit);
            if (v == null) return false;
            if (tolerance == 0) return Math.abs(v - answer) < 1e-9;
            return Math.abs(v - answer) <= Math.abs(answer) * tolerance + 1e-12;
        }
        @Override public String correctAnswerText() {
            String n = answer == Math.rint(answer) && Math.abs(answer) < 1e12 ? String.valueOf((long) answer)
                    : String.format(Locale.ROOT, "%.4g", answer);
            return unit.isBlank() ? n : n + " " + unit;
        }

        /**
         * The answer expressed in the question's unit: "130" or "130 ms" for a ms question is 130; "0.13 s" is 130 too;
         * "4.7k" for an Ω question is 4700.
         */
        public static Double valueIn(String a, String unit) {
            if (a == null) return null;
            String s = a.trim().replaceAll("\\s+", "");
            String u = unit == null ? "" : unit.replaceAll("\\s+", "");
            if (!u.isEmpty() && s.endsWith(u)) {
                String num = s.substring(0, s.length() - u.length());
                try { return Double.parseDouble(num.replace(",", ".")); } catch (NumberFormatException ignored) { /* e.g. 4k7Ω */ }
            }
            Double base = parse(s);
            if (base == null) return null;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^-?\\d+(?:[.,]\\d+)?(?:[eE][-+]?\\d+)?(.*)$").matcher(s);
            boolean bare = !m.matches() || m.group(1).isEmpty();
            if (bare) return base;                               // a bare number (or hex) is already in the question's unit
            return base / unitMultiplier(u);                     // "0.13 s" or "130000u" for a ms question → 130
        }

        /** 1e-3 for "ms", "mA", "mV"; 1e3 for "kΩ"; 1 for base units. */
        static double unitMultiplier(String u) {
            if (u.length() < 2) return 1;
            String rest = u.substring(1);
            if (!List.of("s", "A", "V", "Ω", "Hz", "F", "W", "H").contains(rest)) return 1;
            return switch (u.charAt(0)) {
                case 'p' -> 1e-12; case 'n' -> 1e-9; case 'u', 'µ' -> 1e-6; case 'm' -> 1e-3;
                case 'k' -> 1e3; case 'M' -> 1e6; default -> 1;
            };
        }

        /** Parses "4.7k", "130 Ω", "0xFC18", "FC18H", "6.87 Hz" into base units; null when it is not a number. */
        public static Double parse(String a) {
            if (a == null) return null;
            String s = a.trim().replace(",", ".");
            if (s.isEmpty()) return null;
            try {
                if (s.matches("(?i)0x[0-9a-f]+")) return (double) Long.parseLong(s.substring(2), 16);
                if (s.matches("(?i)[0-9a-f]+h")) return (double) Long.parseLong(s.substring(0, s.length() - 1), 16);
            } catch (NumberFormatException e) { return null; }
            // drop a trailing unit word (Ω, V, A, Hz, s, F, %, rpm …) after the number and optional SI prefix
            s = s.replaceAll("\\s+", "");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(-?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?)([pnuµmkMG])?(\\d*)").matcher(s);
            if (!m.find()) return null;
            double v = Double.parseDouble(m.group(1));
            if (m.group(2) != null) {
                double mul = switch (m.group(2)) {
                    case "p" -> 1e-12; case "n" -> 1e-9; case "u", "µ" -> 1e-6; case "m" -> 1e-3;
                    case "k" -> 1e3; case "M" -> 1e6; case "G" -> 1e9; default -> 1;
                };
                if (!m.group(3).isEmpty() && !m.group(1).contains(".")) v = Double.parseDouble(m.group(1) + "." + m.group(3));  // 4k7
                v *= mul;
            }
            return v;
        }
    }
}
