package ink.windlively.dataflow.monitor;

import ink.windlively.dataflow.core.FlowExecution;
import ink.windlively.dataflow.core.FlowExecution.Outcome;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Per-instance, fixed-size diagnostics. Trend data outlives individual rows. */
public final class ExecutionJournal implements FlowExecution.Listener {
    static final int CAPACITY = 1_000;
    private static final int WINDOW = 900;
    private final Clock clock;
    private final long started;
    private final ArrayDeque<FlowExecution> recent = new ArrayDeque<>(CAPACITY);
    private final Bucket[] seconds = new Bucket[WINDOW + 1];

    public record Sample(long timestamp, long success, long filtered, long failed, long durationMicros) {}
    public record Overview(long timestamp, List<Sample> samples, Map<String, Long> flows, List<FlowExecution> recent) {}
    public record Results(long timestamp, int retained, int matches, List<FlowExecution> items) {}

    private static final class Bucket {
        final long second;
        long success, filtered, failed, durationMicros;
        final Map<String, Long> flows = new HashMap<>();

        Bucket(long second) {
            this.second = second;
        }

        Sample snapshot() {
            return new Sample(second * 1000, success, filtered, failed, durationMicros);
        }
    }

    public ExecutionJournal() {
        this(Clock.systemUTC());
    }

    ExecutionJournal(Clock clock) {
        this.clock = clock;
        started = clock.millis() / 1000;
    }

    @Override
    public synchronized void completed(FlowExecution execution) {
        if (recent.size() == CAPACITY) recent.removeLast();
        recent.addFirst(execution);
        long second = clock.millis() / 1000;
        int index = Math.floorMod(second, seconds.length);
        Bucket bucket = seconds[index];
        if (bucket == null || bucket.second != second) seconds[index] = bucket = new Bucket(second);
        switch (execution.outcome()) {
            case SUCCESS, SKIPPED -> bucket.success++;
            case FILTERED -> bucket.filtered++;
            case FAILED -> bucket.failed++;
        }
        bucket.durationMicros += execution.durationMicros();
        increment(bucket.flows, execution.flow(), 1);
    }

    private static void increment(Map<String, Long> counts, String name, long amount) {
        String group = counts.size() >= 100 && !counts.containsKey(name) ? "其他" : name;
        counts.merge(group, amount, Long::sum);
    }

    // Count complete seconds so a partial last sample never looks like a sudden traffic drop.
    public Overview overview(int window) {
        long now;
        List<FlowExecution> rows;
        List<Sample> samples = new ArrayList<>();
        List<Map<String, Long>> groups = new ArrayList<>();
        synchronized (this) {
            now = clock.millis();
            rows = recent.stream().limit(6).toList();
            long end = now / 1000;
            long begin = Math.max(started, end - Math.clamp(window, 1, WINDOW));
            for (long second = begin; second < end; second++) {
                Bucket bucket = seconds[Math.floorMod(second, seconds.length)];
                if (bucket == null || bucket.second != second) {
                    samples.add(new Sample(second * 1000, 0, 0, 0, 0));
                } else {
                    samples.add(bucket.snapshot());
                    groups.add(Map.copyOf(bucket.flows));
                }
            }
        }
        Map<String, Long> flows = new HashMap<>();
        groups.forEach(group -> group.forEach((name, count) -> increment(flows, name, count)));
        return new Overview(now, samples, flows, rows);
    }

    public Results search(String query, String flow, Outcome outcome, int limit) {
        List<FlowExecution> snapshot;
        synchronized (this) {
            snapshot = List.copyOf(recent);
        }
        String term = query.strip().toLowerCase(Locale.ROOT);
        List<FlowExecution> matches = snapshot.stream()
                .filter(row -> flow.isBlank() || row.flow().equals(flow))
                .filter(row -> outcome == null || row.outcome() == outcome)
                .filter(row -> term.isEmpty() || matches(row, term))
                .toList();
        return new Results(clock.millis(), snapshot.size(), matches.size(),
                matches.subList(0, Math.clamp(limit, 0, matches.size())));
    }

    private boolean matches(FlowExecution row, String term) {
        return contains(row.traceId(), term) || contains(row.flow(), term) || contains(row.namespace(), term)
                || contains(row.errorType(), term) || row.steps().stream().anyMatch(step ->
                contains(step.node(), term) || contains(step.resolver(), term) || contains(step.errorType(), term));
    }

    private boolean contains(String text, String term) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(term);
    }
}
