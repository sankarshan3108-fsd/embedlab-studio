package com.embedlab.core.rtos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tick-by-tick simulation of periodic real-time tasks on one CPU, for teaching scheduling. Supports rate-monotonic,
 * fixed (given) priorities and earliest-deadline-first; one critical section per task on a named mutex, with or without
 * the priority-inheritance protocol. Time is in abstract ticks (e.g. ms).
 */
public final class RtosSim {

    public enum Policy {
        RATE_MONOTONIC("Rate-monotonic (shorter period = higher priority)"),
        FIXED_PRIORITY("Fixed priority (as given, 1 = highest)"),
        EDF("Earliest deadline first");
        public final String label;
        Policy(String l) { label = l; }
        @Override public String toString() { return label; }
    }

    public enum Protocol {
        NONE("Plain mutex (priority inversion possible)"),
        PRIORITY_INHERITANCE("Priority inheritance");
        public final String label;
        Protocol(String l) { label = l; }
        @Override public String toString() { return label; }
    }

    /**
     * A periodic task. {@code csStart}/{@code csLength}: the job locks {@code mutex} after csStart ticks of execution
     * and unlocks it csLength ticks later (no critical section when mutex is blank or csLength is 0).
     */
    public record Task(String name, int priority, int offset, int wcet, int period, int deadline,
                       String mutex, int csStart, int csLength) {
        public Task {
            if (wcet <= 0) throw new IllegalArgumentException(name + ": execution time C must be at least 1.");
            if (period <= 0) throw new IllegalArgumentException(name + ": period T must be at least 1.");
            if (deadline <= 0) deadline = period;
            if (offset < 0) throw new IllegalArgumentException(name + ": offset must not be negative.");
            if (mutex == null) mutex = "";
            // (fields are assigned after this body, so use the parameters, not hasCs())
            if (!mutex.isBlank() && csLength > 0 && (csStart < 0 || csStart + csLength > wcet))
                throw new IllegalArgumentException(name + ": the critical section must lie inside the execution time.");
        }
        public static Task of(String name, int priority, int wcet, int period) { return new Task(name, priority, 0, wcet, period, period, "", 0, 0); }
        public boolean hasCs() { return !mutex.isBlank() && csLength > 0; }
        public double utilisation() { return (double) wcet / period; }
    }

    /** What a task did in one tick. */
    public enum State { IDLE, READY, RUNNING, CRITICAL, BLOCKED }

    public record Event(int time, String text) {}

    public record Result(List<Task> tasks, int horizon, State[][] timeline, List<int[]> releases, List<int[]> misses,
                         int[] worstResponse, int[] jobsDone, List<Event> events) {
        /** Fraction of ticks the CPU was busy. */
        public double busy() {
            int b = 0;
            for (int t = 0; t < horizon; t++)
                for (State[] row : timeline) if (row[t] == State.RUNNING || row[t] == State.CRITICAL) { b++; break; }
            return (double) b / horizon;
        }
        public boolean anyMiss() { return !misses.isEmpty(); }
    }

    private static final class Job {
        final int task, release, absDeadline;
        int executed;
        boolean holds, missed;
        Job(int task, int release, int absDeadline) { this.task = task; this.release = release; this.absDeadline = absDeadline; }
    }

    private RtosSim() {}

    public static Result run(List<Task> tasks, Policy policy, Protocol protocol, int horizon) {
        int n = tasks.size();
        if (n == 0) throw new IllegalArgumentException("Add at least one task.");
        if (horizon <= 0 || horizon > 2000) throw new IllegalArgumentException("Horizon must be 1–2000 ticks.");
        State[][] tl = new State[n][horizon];
        List<int[]> releases = new ArrayList<>(), misses = new ArrayList<>();
        int[] worst = new int[n], done = new int[n];
        List<Event> events = new ArrayList<>();
        List<List<Job>> queues = new ArrayList<>();
        for (int i = 0; i < n; i++) queues.add(new ArrayList<>());
        Map<String, Job> owner = new LinkedHashMap<>();
        int[] rmRank = rmRanks(tasks);
        int lastRunning = -1;

        for (int t = 0; t < horizon; t++) {
            // releases and deadline misses
            for (int i = 0; i < n; i++) {
                Task k = tasks.get(i);
                if (t >= k.offset() && (t - k.offset()) % k.period() == 0) {
                    queues.get(i).add(new Job(i, t, t + k.deadline()));
                    releases.add(new int[]{i, t});
                }
                for (Job j : queues.get(i))
                    if (!j.missed && t >= j.absDeadline) {
                        j.missed = true;
                        misses.add(new int[]{i, j.absDeadline});
                        events.add(new Event(t, k.name() + " MISSED its deadline (released at " + j.release + ")"));
                    }
            }
            // the head job of each task competes; decide who is blocked and the effective priorities
            Job[] head = new Job[n];
            for (int i = 0; i < n; i++) head[i] = queues.get(i).isEmpty() ? null : queues.get(i).get(0);
            boolean[] blocked = new boolean[n];
            long[] key = new long[n];
            for (int i = 0; i < n; i++) if (head[i] != null) key[i] = baseKey(tasks, policy, rmRank, head[i]);
            for (int i = 0; i < n; i++) {
                Job j = head[i];
                if (j == null) continue;
                Task k = tasks.get(i);
                if (k.hasCs() && !j.holds && j.executed == k.csStart()) {
                    Job o = owner.get(k.mutex());
                    if (o != null && o != j) blocked[i] = true;
                }
            }
            if (protocol == Protocol.PRIORITY_INHERITANCE) {
                boolean changed = true;
                while (changed) {                       // transitive inheritance
                    changed = false;
                    for (int i = 0; i < n; i++) {
                        if (!blocked[i]) continue;
                        Job o = owner.get(tasks.get(i).mutex());
                        if (o != null && key[i] < key[o.task]) { key[o.task] = key[i]; changed = true; }
                    }
                }
            }
            int run = -1;
            for (int i = 0; i < n; i++)
                if (head[i] != null && !blocked[i] && (run < 0 || key[i] < key[run] || key[i] == key[run] && i < run)) run = i;

            // execute one tick
            for (int i = 0; i < n; i++) tl[i][t] = head[i] == null ? State.IDLE : blocked[i] ? State.BLOCKED : State.READY;
            if (run >= 0) {
                Job j = head[run];
                Task k = tasks.get(run);
                if (run != lastRunning) {
                    String inh = key[run] < baseKey(tasks, policy, rmRank, j) ? " (inherited priority)" : "";
                    events.add(new Event(t, k.name() + " runs" + inh));
                }
                if (k.hasCs() && !j.holds && j.executed == k.csStart()) {
                    j.holds = true;
                    owner.put(k.mutex(), j);
                    events.add(new Event(t, k.name() + " locks " + k.mutex()));
                }
                tl[run][t] = j.holds ? State.CRITICAL : State.RUNNING;
                j.executed++;
                if (j.holds && j.executed == k.csStart() + k.csLength()) {
                    j.holds = false;
                    owner.remove(k.mutex());
                    events.add(new Event(t + 1, k.name() + " unlocks " + k.mutex()));
                }
                if (j.executed == k.wcet()) {
                    queues.get(run).remove(0);
                    done[run]++;
                    worst[run] = Math.max(worst[run], t + 1 - j.release);
                    events.add(new Event(t + 1, k.name() + " finished (response " + (t + 1 - j.release) + ")"));
                }
            }
            for (int i = 0; i < n; i++)
                if (blocked[i] && (t == 0 || tl[i][t - 1] != State.BLOCKED))
                    events.add(new Event(t, tasks.get(i).name() + " blocked on " + tasks.get(i).mutex() + " (held by "
                            + tasks.get(owner.get(tasks.get(i).mutex()).task).name() + ")"));
            lastRunning = run;
        }
        events.sort(Comparator.comparingInt(Event::time));
        return new Result(List.copyOf(tasks), horizon, tl, releases, misses, worst, done, events);
    }

    /** Smaller = more urgent. */
    private static long baseKey(List<Task> tasks, Policy p, int[] rmRank, Job j) {
        return switch (p) {
            case RATE_MONOTONIC -> rmRank[j.task];
            case FIXED_PRIORITY -> tasks.get(j.task).priority();
            case EDF -> j.absDeadline;
        };
    }

    /** Rank by period (ties by list order): 1 = shortest period. */
    static int[] rmRanks(List<Task> tasks) {
        Integer[] idx = new Integer[tasks.size()];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        java.util.Arrays.sort(idx, Comparator.comparingInt((Integer i) -> tasks.get(i).period()).thenComparingInt(i -> i));
        int[] rank = new int[idx.length];
        for (int r = 0; r < idx.length; r++) rank[idx[r]] = r + 1;
        return rank;
    }

    // ------------------------------------------------------------------ analysis

    public static double utilisation(List<Task> tasks) {
        double u = 0;
        for (Task t : tasks) u += t.utilisation();
        return u;
    }

    /** Least common multiple of the periods (capped at {@code cap}). */
    public static int hyperperiod(List<Task> tasks, int cap) {
        long l = 1;
        for (Task t : tasks) {
            l = l / gcd(l, t.period()) * t.period();
            if (l > cap) return cap;
        }
        return (int) l;
    }

    private static long gcd(long a, long b) { return b == 0 ? a : gcd(b, a % b); }

    /**
     * Exact response-time analysis for fixed priorities (RM or given): R = C + B + Σ⌈R/Tj⌉·Cj over higher-priority j,
     * where B (blocking) is the longest critical section of a lower-priority task on a mutex this task also uses —
     * valid with priority inheritance. Returns -1 when R exceeds the deadline.
     */
    public static int[] responseTimes(List<Task> tasks, Policy policy, Protocol protocol) {
        int n = tasks.size();
        int[] rank = policy == Policy.RATE_MONOTONIC ? rmRanks(tasks) : tasks.stream().mapToInt(Task::priority).toArray();
        int[] r = new int[n];
        for (int i = 0; i < n; i++) {
            Task ti = tasks.get(i);
            // Blocking: a lower-priority task's critical section on a mutex that this task, or (push-through
            // blocking under inheritance) any task of at least this priority, also uses.
            int b = 0;
            for (int j = 0; j < n; j++) {
                Task tj = tasks.get(j);
                if (j == i || !higher(rank, i, j) || !tj.hasCs()) continue;
                boolean shared = false;
                for (int k = 0; k < n; k++)
                    if (k != j && (k == i || higher(rank, k, i)) && tasks.get(k).hasCs() && tasks.get(k).mutex().equals(tj.mutex())) shared = true;
                if (shared) b = Math.max(b, tj.csLength());
            }
            if (protocol == Protocol.NONE && b > 0 && ti.hasCs()) b = Integer.MAX_VALUE / 4;   // unbounded without inheritance
            else if (protocol == Protocol.NONE && !ti.hasCs()) b = 0;                         // no push-through without inheritance
            long resp = ti.wcet() + (long) b, prev = -1;
            while (resp != prev && resp <= ti.deadline()) {
                prev = resp;
                long sum = ti.wcet() + (long) b;
                for (int j = 0; j < n; j++)
                    if (j != i && higher(rank, j, i)) sum += (long) Math.ceil((double) prev / tasks.get(j).period()) * tasks.get(j).wcet();
                resp = sum;
            }
            r[i] = resp <= ti.deadline() ? (int) resp : -1;
        }
        return r;
    }

    /** True when task a has higher priority than task b (ties: earlier in the list wins). */
    private static boolean higher(int[] rank, int a, int b) { return rank[a] < rank[b] || rank[a] == rank[b] && a < b; }

    public static String analysis(List<Task> tasks, Policy policy, Protocol protocol) {
        StringBuilder s = new StringBuilder();
        double u = utilisation(tasks);
        int n = tasks.size();
        double bound = n * (Math.pow(2, 1.0 / n) - 1);
        s.append(String.format(Locale.ROOT, "Utilisation U = Σ C/T = %.3f%n", u));
        if (policy == Policy.EDF) {
            s.append(u <= 1 ? "EDF: U ≤ 1 → schedulable (deadlines = periods, no blocking).\n" : "EDF: U > 1 → overloaded, deadlines will be missed.\n");
        } else {
            boolean sharing = tasks.stream().anyMatch(Task::hasCs);
            s.append(String.format(Locale.ROOT, "RM bound n(2^(1/n) − 1) = %.3f for n = %d → %s%n", bound, n,
                    u > 1 ? "U > 1: overloaded."
                            : u > bound ? "U > bound: test inconclusive — see response times."
                            : sharing ? "U ≤ bound, but the bound assumes independent tasks — with shared mutexes the response times decide."
                            : "U ≤ bound: schedulable (sufficient test)."));
            int[] r = responseTimes(tasks, policy, protocol);
            s.append("Response-time analysis (worst case):\n");
            for (int i = 0; i < n; i++)
                s.append(String.format(Locale.ROOT, "  %s: %s (deadline %d)%n", tasks.get(i).name(),
                        r[i] < 0 ? "misses its deadline" : "R = " + r[i], tasks.get(i).deadline()));
            if (protocol == Protocol.NONE && tasks.stream().anyMatch(Task::hasCs))
                s.append("Without priority inheritance the blocking time is unbounded (medium-priority tasks can prolong it).\n");
        }
        return s.toString();
    }

    // ------------------------------------------------------------------ presets

    public record Preset(String name, Policy policy, Protocol protocol, int horizon, List<Task> tasks, String explanation) {
        @Override public String toString() { return name; }
    }

    public static List<Preset> presets() {
        return List.of(
                new Preset("RM schedulable set (U = 0.70)", Policy.RATE_MONOTONIC, Protocol.NONE, 40,
                        List.of(Task.of("T1", 1, 1, 4), Task.of("T2", 2, 2, 8), Task.of("T3", 3, 2, 10)),
                        "U = 0.25 + 0.25 + 0.2 = 0.70 ≤ 0.780 (n = 3): rate-monotonic guarantees every deadline."),
                new Preset("RM misses, EDF succeeds (U = 0.97)", Policy.RATE_MONOTONIC, Protocol.NONE, 35,
                        List.of(Task.of("T1", 1, 2, 5), Task.of("T2", 2, 4, 7)),
                        "U = 2/5 + 4/7 = 0.971 > 0.828: RM misses T2's first deadline at t = 7. Switch the policy to EDF: no misses."),
                new Preset("Priority inversion (plain mutex)", Policy.FIXED_PRIORITY, Protocol.NONE, 20,
                        List.of(new Task("High", 1, 2, 3, 30, 10, "M", 1, 1),
                                new Task("Medium", 2, 3, 6, 30, 30, "", 0, 0),
                                new Task("Low", 3, 0, 5, 30, 30, "M", 1, 3)),
                        "Low locks M at t = 1. High needs M at t = 3 and blocks; Medium then pre-empts Low, so High waits for "
                                + "Medium too (unbounded inversion) and misses its deadline. Switch on priority inheritance to fix it."),
                new Preset("Priority inheritance fixes it", Policy.FIXED_PRIORITY, Protocol.PRIORITY_INHERITANCE, 20,
                        List.of(new Task("High", 1, 2, 3, 30, 10, "M", 1, 1),
                                new Task("Medium", 2, 3, 6, 30, 30, "", 0, 0),
                                new Task("Low", 3, 0, 5, 30, 30, "M", 1, 3)),
                        "When High blocks on M, Low inherits High's priority, finishes its critical section quickly and "
                                + "releases M; High then runs before Medium and meets its deadline."));
    }
}
