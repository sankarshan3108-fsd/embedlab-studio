package com.embedlab.content.labmanual;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The 25CS211 lab manual: Modules I–V with experiments 1–15. {@code content/labmanual/index.json} lists the
 * experiments; each one may have a full guide in {@code expNN.json} that overrides the index entry.
 */
public final class LabManual {

    public record Module(String roman, String title, String co, List<Experiment> experiments) {}

    private static final String ROOT = "content/labmanual/";
    private static LabManual instance;

    private final ObjectMapper json = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
            .enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
    private final Map<String, Experiment> byId = new LinkedHashMap<>();
    private final List<Module> modules = new ArrayList<>();

    public static synchronized LabManual get() {
        if (instance == null) instance = new LabManual();
        return instance;
    }

    private LabManual() {
        ClassLoader cl = LabManual.class.getClassLoader();
        try (InputStream in = cl.getResourceAsStream(ROOT + "index.json")) {
            if (in == null) throw new IOException("content/labmanual/index.json missing");
            Experiment[] index = json.readValue(in, Experiment[].class);
            for (Experiment e : index) {
                Experiment full = e;
                try (InputStream g = cl.getResourceAsStream(ROOT + e.id + ".json")) {
                    if (g != null) full = json.readerForUpdating(e).readValue(g);
                }
                loadCode(cl, full.staticCode);
                loadCode(cl, full.dynamicCode);
                byId.put(full.id, full);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException("Lab manual content is invalid: " + ex.getMessage(), ex);
        }
        for (Experiment e : byId.values()) {
            Module m = modules.stream().filter(x -> x.roman().equals(e.module)).findFirst().orElse(null);
            if (m == null) {
                m = new Module(e.module, e.moduleTitle, e.co, new ArrayList<>());
                modules.add(m);
            }
            m.experiments().add(e);
        }
    }

    /** Program text lives in content/labmanual/code/<fileName> (exactly the manual's code, one file per program). */
    private static void loadCode(ClassLoader cl, Experiment.Code c) throws IOException {
        if (c == null) return;
        if (c.text == null && c.fileName != null) c.text = resource(cl, c.fileName);
        if (c.secondaryText == null && c.secondaryFileName != null) c.secondaryText = resource(cl, c.secondaryFileName);
    }

    private static String resource(ClassLoader cl, String name) throws IOException {
        try (InputStream in = cl.getResourceAsStream(ROOT + "code/" + name)) {
            if (in == null) throw new IOException("content/labmanual/code/" + name + " missing");
            return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }

    public List<Module> modules() { return modules; }
    public List<Experiment> experiments() { return List.copyOf(byId.values()); }
    public Optional<Experiment> experiment(String id) { return Optional.ofNullable(byId.get(id)); }

    public Optional<Experiment> byNumber(int n) {
        return byId.values().stream().filter(e -> e.number == n).findFirst();
    }
}
