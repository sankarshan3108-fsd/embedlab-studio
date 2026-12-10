package com.embedlab.content;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Loads all course content from classpath resources under {@code content/}.
 * <pre>
 * content/modules/index.json            ["m01-fundamentals", "m02-analog-digital", ...]
 * content/modules/&lt;id&gt;/module.json     module metadata + ordered topicIds
 * content/modules/&lt;id&gt;/&lt;topic&gt;.json   topic data
 * content/modules/&lt;id&gt;/&lt;topic&gt;.md     optional Markdown body
 * </pre>
 * Adding a topic means adding files and listing it in module.json; no code changes.
 */
public final class ContentRepository {

    private static final String ROOT = "content/modules/";

    private final ObjectMapper json = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();
    private final ClassLoader loader;
    private final List<CourseModule> modules = new ArrayList<>();
    private final Map<String, Topic> topicsById = new LinkedHashMap<>();
    private final List<String> problems = new ArrayList<>();
    private final List<Architecture> architectures = new ArrayList<>();
    private final Map<String, ComparisonTable> tables = new LinkedHashMap<>();
    private final List<HelpTopic> help = new ArrayList<>();

    public ContentRepository() { this(ContentRepository.class.getClassLoader()); }

    public ContentRepository(ClassLoader loader) {
        this.loader = loader;
        load();
        loadExtras();
    }

    private void load() {
        String[] ids;
        try {
            ids = json.readValue(read(ROOT + "index.json"), String[].class);
        } catch (IOException e) {
            throw new UncheckedIOException("Course content index is missing or invalid", e);
        }
        for (String id : ids) {
            try {
                CourseModule m = json.readValue(read(ROOT + id + "/module.json"), CourseModule.class);
                if (m.id == null) m.id = id;
                Map<String, Topic> bundled = bundle(id);
                for (String tid : m.topicIds) {
                    try {
                        Topic t = bundled.get(tid);
                        if (t == null) {
                            t = json.readValue(read(ROOT + id + "/" + tid + ".json"), Topic.class);
                            String md = readOptional(ROOT + id + "/" + tid + ".md");
                            if (md != null) t.body = md;
                        }
                        if (t.id == null) t.id = tid;
                        t.moduleId = m.id;
                        for (Topic.Diagram d : t.diagrams) {
                            if (d.svg != null && d.svg.endsWith(".svg")) {
                                String svg = readOptional(ROOT + id + "/" + d.svg);
                                d.svg = svg != null ? svg : "";
                            }
                        }
                        m.topics.add(t);
                        topicsById.put(t.id, t);
                    } catch (IOException e) {
                        problems.add("Topic " + id + "/" + tid + ": " + e.getMessage());
                    }
                }
                modules.add(m);
            } catch (IOException e) {
                problems.add("Module " + id + ": " + e.getMessage());
            }
        }
    }

    /** Architecture diagrams ({@code content/architecture/index.json}) and comparison tables ({@code content/tables/index.json}). */
    private void loadExtras() {
        for (String id : index("content/architecture/index.json")) {
            try {
                Architecture a = json.readValue(read("content/architecture/" + id + ".json"), Architecture.class);
                if (a.id == null) a.id = id;
                architectures.add(a);
            } catch (IOException e) {
                problems.add("Architecture " + id + ": " + e.getMessage());
            }
        }
        try {
            String h = readOptional("content/help/howto.json");
            if (h != null) help.addAll(List.of(json.readValue(h, HelpTopic[].class)));
        } catch (IOException e) {
            problems.add("Help: " + e.getMessage());
        }
        for (String id : index("content/tables/index.json")) {
            try {
                ComparisonTable t = json.readValue(read("content/tables/" + id + ".json"), ComparisonTable.class);
                if (t.id == null) t.id = id;
                tables.put(t.id, t);
            } catch (IOException e) {
                problems.add("Table " + id + ": " + e.getMessage());
            }
        }
    }

    private String[] index(String path) {
        try {
            String s = readOptional(path);
            return s == null ? new String[0] : json.readValue(s, String[].class);
        } catch (IOException e) {
            problems.add(path + ": " + e.getMessage());
            return new String[0];
        }
    }

    /**
     * Optional {@code topics.md} bundle: several topics in one file, each starting with a line {@code <!-- topic -->}
     * followed by a fenced {@code ```json} block (the topic data) and then its Markdown body.
     */
    private Map<String, Topic> bundle(String moduleId) {
        Map<String, Topic> out = new LinkedHashMap<>();
        String text;
        try {
            text = readOptional(ROOT + moduleId + "/topics.md");
        } catch (IOException e) {
            problems.add("Module " + moduleId + " topics.md: " + e.getMessage());
            return out;
        }
        if (text == null) return out;
        String[] parts = text.replace("\r\n", "\n").split("(?m)^<!-- topic -->\\s*$");
        for (int i = 1; i < parts.length; i++) {
            String part = parts[i];
            int start = part.indexOf("```json");
            int end = start < 0 ? -1 : part.indexOf("\n```", start + 7);
            if (start < 0 || end < 0) { problems.add("Module " + moduleId + " topics.md: section " + i + " has no ```json block"); continue; }
            try {
                Topic t = json.readValue(part.substring(start + 7, end), Topic.class);
                t.body = part.substring(end + 4).strip() + "\n";
                if (t.id == null) { problems.add("Module " + moduleId + " topics.md: section " + i + " has no id"); continue; }
                out.put(t.id, t);
            } catch (IOException e) {
                problems.add("Module " + moduleId + " topics.md section " + i + ": " + e.getMessage());
            }
        }
        return out;
    }

    private String read(String path) throws IOException {
        String s = readOptional(path);
        if (s == null) throw new IOException("Resource not found: " + path);
        return s;
    }

    private String readOptional(String path) throws IOException {
        try (InputStream in = loader.getResourceAsStream(path)) {
            if (in == null) return null;
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public List<CourseModule> modules() { return Collections.unmodifiableList(modules); }

    public Optional<CourseModule> module(String id) {
        return modules.stream().filter(m -> m.id.equals(id)).findFirst();
    }

    public Optional<Topic> topic(String id) { return Optional.ofNullable(topicsById.get(id)); }

    public List<Topic> allTopics() { return List.copyOf(topicsById.values()); }

    public List<Architecture> architectures() { return Collections.unmodifiableList(architectures); }

    public List<HelpTopic> help() { return Collections.unmodifiableList(help); }

    /** Help entries matching a search, best first (all when the query is blank). */
    public List<HelpTopic> searchHelp(String query) {
        return help.stream().filter(h -> h.score(query) > 0).sorted((a, b) -> b.score(query) - a.score(query)).toList();
    }

    public List<ComparisonTable> tables() { return List.copyOf(tables.values()); }

    public Optional<ComparisonTable> table(String id) { return Optional.ofNullable(tables.get(id)); }

    /** Content load problems (shown in the console so authors can fix broken files). */
    public List<String> problems() { return Collections.unmodifiableList(problems); }

    /** Topic whose tags contain the given tag (e.g. "component:LED"), for "Learn more" links. */
    public Optional<Topic> topicForTag(String tag) {
        String t = tag.toLowerCase(Locale.ROOT);
        return topicsById.values().stream()
                .filter(tp -> tp.tags.stream().anyMatch(x -> x.toLowerCase(Locale.ROOT).equals(t)))
                .findFirst();
    }

    /** Simple ranked search over titles, summaries, tags and key points. */
    public List<Topic> search(String query) {
        String q = query.toLowerCase(Locale.ROOT).trim();
        if (q.isEmpty()) return List.of();
        List<Map.Entry<Topic, Integer>> scored = new ArrayList<>();
        for (Topic t : topicsById.values()) {
            int s = 0;
            if (t.title.toLowerCase(Locale.ROOT).contains(q)) s += 10;
            if (t.title.toLowerCase(Locale.ROOT).startsWith(q)) s += 5;
            if (t.summary.toLowerCase(Locale.ROOT).contains(q)) s += 3;
            for (String tag : t.tags) if (tag.toLowerCase(Locale.ROOT).contains(q)) s += 2;
            for (String k : t.keyPoints) if (k.toLowerCase(Locale.ROOT).contains(q)) s += 1;
            if (s > 0) scored.add(Map.entry(t, s));
        }
        scored.sort((a, b) -> b.getValue() - a.getValue());
        return scored.stream().map(Map.Entry::getKey).toList();
    }
}
