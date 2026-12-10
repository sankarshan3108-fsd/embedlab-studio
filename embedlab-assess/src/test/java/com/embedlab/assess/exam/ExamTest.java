package com.embedlab.assess.exam;

import com.embedlab.content.ContentRepository;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ExamTest {

    private static final QuestionBank BANK = new QuestionBank(new ContentRepository());

    /** The answer a perfect student would type. */
    private static String perfect(Question q) {
        return switch (q) {
            case Question.Mcq m -> String.valueOf(m.answer());
            case Question.Numeric n -> n.correctAnswerText();
        };
    }

    @Test void bankCoversEveryModule() {
        int mcqs = 0;
        for (var m : BANK.modules()) {
            assertTrue(BANK.mcqs(m.id).size() >= 15, m.id + " has " + BANK.mcqs(m.id).size() + " MCQs");
            mcqs += BANK.mcqs(m.id).size();
        }
        assertEquals(290, mcqs, "58 topics × 5 quick-check questions");
        for (String id : List.of("m01-fundamentals", "m02-analog-digital", "m04-mcu-architecture", "m06-embedded-c",
                "m07-peripherals", "m08-computer-organization", "m09-realtime-applications"))
            assertTrue(BANK.generatorCount(id) >= 2, id);
    }

    @Test void everyGeneratedNumericalIsSelfConsistent() {
        Random r = new Random(1);
        for (var m : BANK.modules())
            for (int k = 0; k < 40; k++)
                for (Question q : BANK.numericals(m.id, 3, r)) {
                    Question.Numeric n = (Question.Numeric) q;
                    assertTrue(Double.isFinite(n.answer()) && n.answer() >= 0, q.text());
                    assertTrue(n.isCorrect(n.correctAnswerText()), q.text() + " → " + n.correctAnswerText());
                    assertFalse(n.isCorrect("abc"), q.text());
                    assertFalse(n.explain().isBlank());
                }
    }

    @Test void numericAnswersAcceptUnitsAndNotation() {
        var led = new Question.Numeric("x", "m", "t", "?", 130, "Ω", 0.02, "");
        assertTrue(led.isCorrect("130"));
        assertTrue(led.isCorrect("130 Ω"));
        assertTrue(led.isCorrect("0.13k"));
        assertTrue(led.isCorrect("131"));
        assertFalse(led.isCorrect("150"));
        var ms = new Question.Numeric("x", "m", "t", "?", 1.0, "ms", 0.01, "");
        assertTrue(ms.isCorrect("1 ms"));
        assertTrue(ms.isCorrect("1"));
        assertTrue(ms.isCorrect("1000u"));
        assertTrue(ms.isCorrect("0.001s"));
        assertFalse(ms.isCorrect("1 s"));
        var reload = new Question.Numeric("x", "m", "t", "?", 64536, "", 0, "");
        assertTrue(reload.isCorrect("FC18H"));
        assertTrue(reload.isCorrect("0xFC18"));
        assertTrue(reload.isCorrect("64536"));
        assertFalse(reload.isCorrect("64535"));
        var r47 = new Question.Numeric("x", "m", "t", "?", 4700, "Ω", 0.01, "");
        assertTrue(r47.isCorrect("4k7"));
        assertTrue(r47.isCorrect("4.7k"));
    }

    @Test void moduleTestGradesAndIsReproducible() {
        Exam a = Exam.moduleTest(BANK, "m07-peripherals", 8, 2, 42);
        Exam b = Exam.moduleTest(BANK, "m07-peripherals", 8, 2, 42);
        assertEquals(a.questions.stream().map(Question::text).toList(), b.questions.stream().map(Question::text).toList());
        assertEquals(10, a.questions.size());
        assertEquals(8 + 2 * 2, a.totalMarks());
        assertEquals(18, a.minutes);

        List<String> right = a.questions.stream().map(ExamTest::perfect).toList();
        Exam.Result full = a.grade(right, 300);
        assertEquals(100, full.percent());
        assertEquals("Distinction", full.grade());
        assertTrue(full.weakModules().isEmpty());

        List<String> blank = new ArrayList<>();
        Exam.Result none = a.grade(blank, a.minutes * 60L);
        assertEquals(0, none.marks());
        assertTrue(none.timedOut());
        assertEquals(List.of("m07-peripherals"), none.weakModules());
    }

    @Test void vivaDeckPutsWeakCardsFirst() {
        ContentRepository repo = new ContentRepository();
        var all = VivaDeck.cards(repo, null);
        assertTrue(all.size() >= 100, "viva cards: " + all.size());
        var m09 = VivaDeck.cards(repo, "m09-realtime-applications");
        String good = m09.get(0).key(), again = m09.get(1).key();
        var session = VivaDeck.session(repo, "m09-realtime-applications", java.util.Map.of(good, VivaDeck.GOOD, again, VivaDeck.AGAIN), 3);
        assertEquals(m09.size(), session.size());
        assertEquals(good, session.get(session.size() - 1).key(), "good cards come last");
        assertTrue(session.indexOf(session.stream().filter(c -> c.key().equals(again)).findFirst().orElseThrow()) < session.size() - 1);
        assertEquals(List.of(again), VivaDeck.weak(repo, java.util.Map.of(good, 3, again, 1)).stream().map(VivaDeck.Card::key).toList());
    }

    @Test void mockExamSpansAllModules() {
        Exam m = Exam.mockExam(BANK, 7);
        assertEquals(60, m.minutes);
        assertEquals(11, m.questions.stream().map(Question::moduleId).distinct().count());
        assertTrue(m.questions.stream().anyMatch(q -> q instanceof Question.Numeric));
        assertEquals(m.questions.size(), m.questions.stream().map(Question::id).distinct().count(), "no duplicate questions");
        Exam.Result r = m.grade(m.questions.stream().map(ExamTest::perfect).toList(), 100);
        assertEquals(m.totalMarks(), r.marks());
        assertEquals(11, r.byModule().size());
    }
}
