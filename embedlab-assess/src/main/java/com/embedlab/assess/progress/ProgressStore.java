package com.embedlab.assess.progress;

import com.embedlab.core.Platform;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Topic-wise progress in ~/.embedlab/progress.json. Practicals are NOT tracked here beyond the
 * recent-files list; the app never grades or numbers practicals.
 */
public final class ProgressStore {

    public enum Status { NOT_STARTED, IN_PROGRESS, COMPLETED }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class TopicProgress {
        public Status status = Status.NOT_STARTED;
        /** Best quick-check score in percent, -1 if never attempted. */
        public int bestQuizPercent = -1;
        public int attempts;
        public long lastVisited;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Activity {
        public long time;
        public String text;
        public Activity() {}
        public Activity(long time, String text) { this.time = time; this.text = text; }
    }

    /** The six steps tracked for every lab-manual experiment. */
    public enum Step {
        GUIDE_VIEWED("Guide viewed"), PRACTICAL_BUILT("Practical built"), CIRCUIT_CHECKED("Circuit checked"),
        STATIC_RUN("Static run"), DYNAMIC_RUN("Dynamic run"), RECORD_EXPORTED("Record exported");
        public final String label;
        Step(String l) { label = l; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ExperimentProgress {
        /** Step → time it was first reached (ms). */
        public Map<Step, Long> steps = new LinkedHashMap<>();
        public boolean has(Step s) { return steps.containsKey(s); }
        public int doneCount() { return steps.size(); }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Data {
        public Map<String, TopicProgress> topics = new LinkedHashMap<>();
        /** Lab-manual experiment id ("exp01") → steps reached. */
        public Map<String, ExperimentProgress> experiments = new LinkedHashMap<>();
        /** Module/mock exam results: key → best percent. */
        public Map<String, Integer> tests = new LinkedHashMap<>();
        /** Viva self-ratings: question hash → rating 1..3. */
        public Map<String, Integer> viva = new LinkedHashMap<>();
        public List<Activity> recent = new ArrayList<>();
    }

    private static final ObjectMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(SerializationFeature.INDENT_OUTPUT).build();

    private final Path file;
    private Data data;

    public ProgressStore() { this(Platform.appDataDir().resolve("progress.json")); }

    public ProgressStore(Path file) {
        this.file = file;
        this.data = readOrNew(file);
    }

    private static Data readOrNew(Path f) {
        try {
            if (Files.exists(f)) return JSON.readValue(f.toFile(), Data.class);
        } catch (IOException ignored) { /* corrupted: start fresh */ }
        return new Data();
    }

    public synchronized TopicProgress topic(String topicId) {
        return data.topics.computeIfAbsent(topicId, k -> new TopicProgress());
    }

    public synchronized Status status(String topicId) {
        TopicProgress p = data.topics.get(topicId);
        return p == null ? Status.NOT_STARTED : p.status;
    }

    public synchronized void visited(String topicId, String title) {
        TopicProgress p = topic(topicId);
        p.lastVisited = System.currentTimeMillis();
        if (p.status == Status.NOT_STARTED) p.status = Status.IN_PROGRESS;
        activity("Opened topic: " + title);
        save();
    }

    public synchronized void markCompleted(String topicId, String title) {
        topic(topicId).status = Status.COMPLETED;
        activity("Completed topic: " + title);
        save();
    }

    /** Record a quick-check result; a score ≥ 60 % marks the topic completed. */
    public synchronized void quizResult(String topicId, String title, int correct, int total) {
        TopicProgress p = topic(topicId);
        int pct = total == 0 ? 0 : Math.round(100f * correct / total);
        p.attempts++;
        p.bestQuizPercent = Math.max(p.bestQuizPercent, pct);
        if (pct >= 60) p.status = Status.COMPLETED;
        else if (p.status == Status.NOT_STARTED) p.status = Status.IN_PROGRESS;
        activity("Quick check '" + title + "': " + correct + "/" + total);
        save();
    }

    public synchronized void testResult(String key, String label, int percent) {
        data.tests.merge(key, percent, Math::max);
        activity(label + ": " + percent + " %");
        save();
    }

    public synchronized void vivaRating(String key, int rating) {
        data.viva.put(key, rating);
        save();
    }

    /** Progress of a lab-manual experiment, or null if nothing was done yet. */
    public synchronized ExperimentProgress experiment(String id) { return data.experiments.get(id); }

    /** Mark a step of an experiment as reached (first time only); returns true if it was new. */
    public synchronized boolean experimentStep(String id, Step step, String title) {
        ExperimentProgress p = data.experiments.computeIfAbsent(id, k -> new ExperimentProgress());
        if (p.steps.containsKey(step)) return false;
        p.steps.put(step, System.currentTimeMillis());
        activity(title + ": " + step.label.toLowerCase(java.util.Locale.ROOT));
        save();
        return true;
    }

    public synchronized Map<String, Integer> tests() { return Map.copyOf(data.tests); }
    public synchronized Map<String, Integer> vivaRatings() { return Map.copyOf(data.viva); }

    public synchronized void activity(String text) {
        data.recent.add(0, new Activity(System.currentTimeMillis(), text));
        while (data.recent.size() > 50) data.recent.remove(data.recent.size() - 1);
    }

    public synchronized List<Activity> recent() { return List.copyOf(data.recent); }

    /** Topics attempted with a best quiz score below 60 %, worst first. */
    public synchronized List<String> weakTopics() {
        return data.topics.entrySet().stream()
                .filter(e -> e.getValue().bestQuizPercent >= 0 && e.getValue().bestQuizPercent < 60)
                .sorted((a, b) -> a.getValue().bestQuizPercent - b.getValue().bestQuizPercent)
                .map(Map.Entry::getKey).toList();
    }

    public synchronized void save() {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            JSON.writeValue(tmp.toFile(), data);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) { /* best effort */ }
    }

    public synchronized void exportTo(Path target) throws IOException {
        JSON.writeValue(target.toFile(), data);
    }

    /** Import replaces current progress with the file's contents (after validating it parses). */
    public synchronized void importFrom(Path source) throws IOException {
        data = JSON.readValue(source.toFile(), Data.class);
        save();
    }
}
