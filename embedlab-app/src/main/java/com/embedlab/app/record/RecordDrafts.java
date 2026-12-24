package com.embedlab.app.record;

import com.embedlab.content.labmanual.Experiment;
import com.embedlab.workspace.model.PracticumRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pre-fills the practicum record (sections I–X, XVII–XVIII and the assessment scheme) from a Lab Manual guide, using the
 * manual's CO mapping. Everything stays editable; sections XI–XVI are left for the student.
 */
public final class RecordDrafts {
    private RecordDrafts() {}

    /** Course outcome statements per CO (drafts — the course structure's own wording can be pasted over them). */
    public static final Map<String, String> CO = Map.of(
            "CO1", "CO1. Explain the characteristics of embedded and real-time systems and apply PWM, interrupts and non-volatile memory in microcontroller applications.",
            "CO2", "CO2. Design interfaces between microcontrollers and sensors, actuators, serial buses and networks using timers, ADCs, I2C and MQTT.",
            "CO3", "CO3. Analyse the architecture, instruction set, addressing modes, processor modes and exception handling of the ARM7TDMI processor.",
            "CO4", "CO4. Develop programmable-logic designs in VHDL and register-level peripheral programs, and integrate FPGAs with microcontrollers.",
            "CO5", "CO5. Apply sensor preprocessing, int8 quantization and on-device inference to integrate AI into embedded systems.");

    private static final Map<String, String> COMPETENCY = Map.of(
            "I", "Apply the foundations of embedded systems to build microcontroller applications that meet real-time requirements.",
            "II", "Design hardware and software interfaces between microcontrollers, sensors, actuators, buses and networks.",
            "III", "Apply knowledge of embedded processor architecture to write, run and debug low-level ARM programs.",
            "IV", "Develop programmable logic and register-level peripheral solutions for embedded systems.",
            "V", "Apply TinyML techniques to integrate machine-learning inference into embedded devices.");

    public static final List<String> ADO = List.of(
            "Follow responsible laboratory practices (correct supply voltages, safe wiring, saving work regularly)",
            "Practice teamwork and documentation discipline",
            "Comply with ethical engineering conventions and institutional IT policies");

    public static List<PracticumRecord.Rubric> process(Experiment e) {
        String build = e.connections.isEmpty() ? "Setting up the board and tools correctly (board selection, program files, inputs, saving the practical)."
                : "Correctly building the circuit (component selection, wiring, checking the connections, saving the practical).";
        return new ArrayList<>(List.of(
                new PracticumRecord.Rubric(build, 6),
                new PracticumRecord.Rubric("Writing, building and running the Static and Dynamic programs.", 5),
                new PracticumRecord.Rubric("Following safety, ethics and good laboratory practices.", 4),
                new PracticumRecord.Rubric("Contribution as a team member (peer collaboration, sharing results, troubleshooting).", 3)));
    }

    public static List<PracticumRecord.Rubric> product(Experiment e) {
        return new ArrayList<>(List.of(
                new PracticumRecord.Rubric("Producing correct outputs and measurements for both programs.", 3),
                new PracticumRecord.Rubric("Correct interpretation of the observed behaviour (waveforms, registers or serial output).", 2),
                new PracticumRecord.Rubric("Interpretation of results (clarity, technical validity).", 3),
                new PracticumRecord.Rubric("Drawing meaningful conclusions using NEP-aligned verbs (justify, determine, generate).", 2),
                new PracticumRecord.Rubric("Ability to answer practicum-related higher-order questions.", 1),
                new PracticumRecord.Rubric("Submitting the record on time with screenshots and code.", 1)));
    }

    /** Fill the drafted sections; the student's own entries (number, date, XI–XVI) are kept. */
    public static void fill(PracticumRecord r, Experiment e) {
        Experiment.RecordDraft d = e.record;
        r.draftFrom = e.id;
        r.title = e.title;
        r.significance = nz(d.significance, e.description);
        r.competency = nz(d.competency, COMPETENCY.getOrDefault(e.module, ""));
        r.skills = new ArrayList<>(d.skills);
        r.coText = nz(d.coText, CO.getOrDefault(e.co, e.co));
        r.practicalOutcome = nz(d.practicalOutcome, "");
        r.ado = new ArrayList<>(d.ado.isEmpty() ? ADO : d.ado);
        r.theory = nz(d.theory, "");
        r.figureCaption = e.figureCaption == null ? "" : e.figureCaption.replaceFirst("^Figure \\d+:\\s*", "");
        r.safety = new ArrayList<>(d.safety);
        r.procedure = new ArrayList<>(d.procedure);
        r.questions = new ArrayList<>(d.questions);
        r.references = new ArrayList<>(d.references);
        r.process = d.process.isEmpty() ? process(e) : rubric(d.process);
        r.product = d.product.isEmpty() ? product(e) : rubric(d.product);
    }

    private static List<PracticumRecord.Rubric> rubric(List<Experiment.Rubric> src) {
        List<PracticumRecord.Rubric> out = new ArrayList<>();
        for (Experiment.Rubric x : src) out.add(new PracticumRecord.Rubric(x.text, x.marks));
        return out;
    }

    private static String nz(String a, String b) { return a == null || a.isBlank() ? (b == null ? "" : b) : a; }

    /** "ES PR-01 URK25CS1001" (prefix, two-digit practicum number when it is numeric, register number). */
    public static String fileBase(String prefix, String practicumNo, String registerNo) {
        String no = practicumNo == null ? "" : practicumNo.strip();
        if (no.matches("\\d")) no = "0" + no;
        String base = (prefix == null || prefix.isBlank() ? "ES PR" : prefix.strip()) + "-" + (no.isEmpty() ? "XX" : no);
        if (registerNo != null && !registerNo.isBlank()) base += " " + registerNo.strip();
        return base.replaceAll("[\\\\/:*?\"<>|]", "_");
    }
}
