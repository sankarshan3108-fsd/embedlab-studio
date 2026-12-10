package com.embedlab.app;

import com.embedlab.circuit.api.ComponentDefinition;
import com.embedlab.circuit.api.PropertyDef;
import com.embedlab.circuit.registry.ComponentRegistry;
import com.embedlab.clang.CompileException;
import com.embedlab.clang.Compiler;
import com.embedlab.content.ContentRepository;
import com.embedlab.content.Topic;
import com.embedlab.isa.asm.AsmResult;
import com.embedlab.isa.mcs51.Mcs51Asm;
import com.embedlab.isa.rv32.Rv32Asm;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Course content must match the simulator: every "Try it" part exists with valid properties, and every code example
 * and starter program compiles / assembles with EmbedLab's own tools.
 */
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

    private static String check(String topic, String name, String language, String code) {
        try {
            switch (language) {
                case "asm8051" -> {
                    AsmResult r = Mcs51Asm.assemble(name, code);
                    return r.ok() ? null : topic + "/" + name + ": " + r.errors();
                }
                case "rv32i" -> {
                    AsmResult r = Rv32Asm.assemble(name, code);
                    return r.ok() ? null : topic + "/" + name + ": " + r.errors();
                }
                default -> {
                    Compiler.compile(name, n -> n.equals(name) ? code : null, com.embedlab.clang.hal.VmcuHal.create(),
                            new Compiler.Options(16_000_000, 3.3));
                    return null;
                }
            }
        } catch (CompileException e) {
            return topic + "/" + name + ": " + e.diagnostics();
        }
    }

    @Test void everyProgramCompiles() {
        List<String> problems = new ArrayList<>();
        int n = 0;
        for (Topic t : repo.allTopics()) {
            for (Topic.CodeExample ex : t.examples) {
                String lang = ex.language == null ? "c" : ex.language;
                if (lang.equals("c") && !ex.code.contains("main") && !ex.code.contains("setup")) continue;   // fragments
                String p = check(t.id, ex.title, lang, ex.code);
                n++;
                if (p != null) problems.add(p);
            }
            if (t.tryIt != null) for (Topic.TryIt.Code c : t.tryIt.code) {
                String p = check(t.id, c.name, c.language, c.source);
                n++;
                if (p != null) problems.add(p);
            }
        }
        assertTrue(problems.isEmpty(), n + " programs checked:\n" + String.join("\n", problems));
    }

    @Test void bundleAndModuleListsAgree() {
        assertTrue(repo.problems().isEmpty(), String.join("\n", repo.problems()));
        assertTrue(repo.allTopics().size() >= 15, "topics: " + repo.allTopics().size());
    }

    @Test void examplesAndCalculatorsLinkToRealTopics() {
        for (var x : com.embedlab.workspace.examples.Examples.all())
            for (String t : x.topics()) assertTrue(repo.topic(t).isPresent(), "example " + x.id() + " → unknown topic " + t);
        for (var c : com.embedlab.core.calc.Calculators.all())
            assertTrue(repo.topic(c.topic()).isPresent(), "calculator " + c.id() + " → unknown topic " + c.topic());
        // every case study named in the case-studies topic has an example practical
        for (String id : List.of("traffic-light", "thermometer", "parking-sensor", "data-logger"))
            assertTrue(com.embedlab.workspace.examples.Examples.byId(id).topics().contains("case-studies"), id);
    }

    @Test void helpAndTourTargetsExist() {
        assertTrue(repo.help().size() >= 15, "help entries: " + repo.help().size());
        for (var h : repo.help()) {
            assertTrue(com.embedlab.app.ui.help.HowDoI.validTarget(h.go), h.q + " → " + h.go);
            assertFalse(h.steps.isEmpty(), h.q);
        }
        for (var s : com.embedlab.app.ui.help.Tour.steps())
            assertTrue(com.embedlab.app.ui.help.HowDoI.validTarget(s.go()), s.title() + " → " + s.go());
        assertFalse(com.embedlab.app.ui.help.HowDoI.validTarget("NOWHERE"));
        assertEquals("Decode UART, SPI, I2C or CAN with the logic analyzer", repo.searchHelp("decode i2c").get(0).q);
        assertEquals("Write and export my lab record (PDF)", repo.searchHelp("pdf").get(0).q);
        assertTrue(repo.searchHelp("xyzzy").isEmpty());
        assertEquals(repo.help().size(), repo.searchHelp("").size());
    }

    @Test void topicPagesShowTablesAndExamples() {
        var t = repo.topic("uart-serial").orElseThrow();
        var m = repo.module(t.moduleId).orElseThrow();
        String html = com.embedlab.app.ui.content.TopicHtml.topic(m, t, repo::table,
                List.of(new com.embedlab.app.ui.content.TopicHtml.ExampleLink("x", "Example X", "summary")));
        assertTrue(html.contains("class='sortable'") && html.contains("UART vs SPI vs I2C vs CAN"), "table rendered");
        assertFalse(html.contains("<!-- table:"), "marker replaced");
        assertTrue(html.contains("app.openPractical('x')"), "example button");
    }
}
