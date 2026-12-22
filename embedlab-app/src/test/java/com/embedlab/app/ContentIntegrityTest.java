package com.embedlab.app;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.content.ContentRepository;
import com.embedlab.content.Topic;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Course and help content must match the app: parts exist, links resolve, help targets are real places. */
class ContentIntegrityTest {

    private final ContentRepository repo = new ContentRepository();
    private final ComponentRegistry reg = ComponentRegistry.loadDefault();

    @Test void tryItPartsExist() {
        List<String> problems = new ArrayList<>();
        for (Topic t : repo.allTopics()) {
            if (t.tryIt == null) continue;
            for (Topic.TryIt.Part p : t.tryIt.components) {
                ComponentDefinition d = reg.find(p.type).orElse(null);
                if (d == null) { problems.add(t.id + ": unknown part type " + p.type); continue; }
                Set<String> keys = d.properties().stream().map(PropertyDef::key).collect(Collectors.toSet());
                for (String k : p.props.keySet()) if (!keys.contains(k)) problems.add(t.id + ": " + p.type + " has no property '" + k + "'");
            }
        }
        assertTrue(problems.isEmpty(), String.join("\n", problems));
    }

    @Test void calculatorsLinkToRealTopics() {
        if (repo.allTopics().isEmpty()) return;          // the Modules I–V course arrives in Phase 9
        for (var c : com.embedlab.core.calc.Calculators.all())
            assertTrue(repo.topic(c.topic()).isPresent(), "calculator " + c.id() + " → unknown topic " + c.topic());
    }

    @Test void helpAndTourTargetsExist() {
        assertTrue(repo.help().size() >= 15, "help entries: " + repo.help().size());
        for (var h : repo.help()) {
            assertTrue(com.embedlab.app.ui.help.HowDoI.validTarget(h.go), h.q + " → " + h.go);
            assertFalse(h.steps.isEmpty(), h.q);
        }
        assertEquals(5, com.embedlab.app.ui.help.Tour.steps().size(), "first-run tour has 5 steps");
        for (var s : com.embedlab.app.ui.help.Tour.steps())
            assertTrue(com.embedlab.app.ui.help.HowDoI.validTarget(s.go()), s.title() + " → " + s.go());
        assertFalse(com.embedlab.app.ui.help.HowDoI.validTarget("NOWHERE"));
        assertEquals("Decode I2C or UART (logic analyzer)", repo.searchHelp("decode i2c").get(0).q);
        assertEquals("Write and export the practicum record (OBCFC format)", repo.searchHelp("pdf").get(0).q);
        assertTrue(repo.searchHelp("xyzzy").isEmpty());
        assertEquals(repo.help().size(), repo.searchHelp("").size());
        // removed features are gone from the help
        for (var h : repo.help()) {
            String all = (h.q + " " + h.keywords + " " + String.join(" ", h.steps)).toLowerCase();
            for (String gone : List.of("8051", "rv32", "vmcu", "compare runs", "rtos", "example practical"))
                assertFalse(all.contains(gone), h.q + " still mentions " + gone);
        }
    }
}
