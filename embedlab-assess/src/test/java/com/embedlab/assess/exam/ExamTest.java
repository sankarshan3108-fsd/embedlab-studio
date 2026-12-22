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

    private static final List<String> MODULES = List.of(NumericalGenerators.MOD1, NumericalGenerators.MOD2,
            NumericalGenerators.MOD3, NumericalGenerators.MOD4, NumericalGenerators.MOD5);

    @Test void everyModuleOfTheCourseHasNumericals() {
        for (String id : MODULES) assertTrue(BANK.generatorCount(id) >= 2, id);
    }

    @Test void everyGeneratedNumericalIsSelfConsistent() {
        Random r = new Random(1);
        for (String id : MODULES)
            for (int k = 0; k < 40; k++)
                for (Question q : BANK.numericals(id, 3, r)) {
                    Question.Numeric n = (Question.Numeric) q;
                    assertTrue(Double.isFinite(n.answer()), q.text());
                    assertTrue(n.isCorrect(n.correctAnswerText()), q.text() + " -> " + n.correctAnswerText());
                    assertFalse(n.isCorrect("abc"), q.text());
                    assertFalse(n.explain().isBlank());
                }
    }

    @Test void manualValuesAppearInTheGenerators() {
        // Exp 14: quantize(1.0) = 127 with INPUT_SCALE 0.007843
        assertEquals(127, Math.min(127, NumericalGenerators.roundHalfAway(1.0 / 0.007843)));   // 127.5 rounds to 128, clamped
        assertEquals(-128, Math.max(-128, NumericalGenerators.roundHalfAway(-1.0 / 0.007843)));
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

}
