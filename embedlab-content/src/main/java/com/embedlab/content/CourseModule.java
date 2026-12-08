package com.embedlab.content;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/** A course module (e.g. "Embedded C Programming"), loaded from {@code content/modules/<id>/module.json}. */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CourseModule {
    public String id;
    public int number;
    public String title;
    public String summary = "";
    /** Topic ids in display order; each has a {@code <id>.json} file next to module.json. */
    public List<String> topicIds = new ArrayList<>();
    /** Revision flashcards for the module. */
    public List<Flashcard> flashcards = new ArrayList<>();

    public transient List<Topic> topics = new ArrayList<>();

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Flashcard {
        public String front;
        public String back;
    }

    @Override public String toString() { return number + ". " + title; }
}
