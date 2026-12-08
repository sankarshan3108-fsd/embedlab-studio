package com.embedlab.content;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ContentRepositoryTest {

    @Test void loadsAllElevenModulesWithoutProblems() {
        ContentRepository repo = new ContentRepository();
        assertTrue(repo.problems().isEmpty(), () -> String.join("\n", repo.problems()));
        assertEquals(11, repo.modules().size());
        for (int i = 0; i < 11; i++) assertEquals(i + 1, repo.modules().get(i).number);
        // there is no separate RISC/CISC module
        assertTrue(repo.modules().stream().noneMatch(m -> m.title.toLowerCase().contains("risc")));
    }

    @Test void everyTopicFollowsTheTemplate() {
        ContentRepository repo = new ContentRepository();
        for (Topic t : repo.allTopics()) {
            assertNotNull(t.title, t.id);
            assertFalse(t.body.isBlank(), t.id + " has no body");
            assertFalse(t.objectives.isEmpty(), t.id + " has no objectives");
            assertFalse(t.keyPoints.isEmpty(), t.id + " has no key points");
            assertEquals(5, t.quiz.size(), t.id + " must have 5 quick-check MCQs");
            assertFalse(t.viva.isEmpty(), t.id + " has no viva questions");
            for (Topic.Mcq q : t.quiz) assertTrue(q.answer >= 0 && q.answer < q.options.size(), t.id + ": " + q.q);
        }
    }

    @Test void searchAndTags() {
        ContentRepository repo = new ContentRepository();
        assertFalse(repo.search("ohm").isEmpty());
        assertTrue(repo.topicForTag("component:LED").isPresent());
    }
}
