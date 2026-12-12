package ink.windlively.dataflow.core;

import ink.windlively.dataflow.core.flow.DataFlow;
import ink.windlively.dataflow.core.node.FlowNode;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.expression.spel.SpelEvaluationException;

import java.util.ArrayList;
import java.util.List;

/** One branch of a routed message. Retain metadata only, never the input, output or exception. */
public record FlowExecution(String traceId, String flow, String namespace, long timestamp, long durationMicros,
                            Outcome outcome, String errorType, List<Step> steps) {
    public enum Outcome { SUCCESS, FILTERED, FAILED, SKIPPED }
    public record Step(String node, long durationMicros, Outcome outcome, String resolver,
                       String errorType, String errorCode) {}

    @FunctionalInterface
    public interface Listener {
        void completed(FlowExecution execution);
    }

    // Each branch runs in its own virtual thread. Nested routing restores the outer trace.
    private static final ScopedValue<Trace> CURRENT = ScopedValue.newInstance();

    private static final class Trace {
        final List<Step> steps = new ArrayList<>();
        FlowNodeProcessException skipped;
    }

    public static TransferEntity run(DataFlow flow, SourceEntity source, String traceId, Listener listener)
            throws Exception {
        Trace trace = new Trace();
        long start = System.nanoTime();
        Throwable failure = null;
        try {
            return ScopedValue.where(CURRENT, trace).call(() -> flow.inflow(source));
        } catch (Exception | Error ex) {
            failure = ex;
            throw ex;
        } finally {
            listener.completed(new FlowExecution(traceId, flow.getName(),
                    String.join(".", source.getSource(), source.getSchema(), source.getName()),
                    System.currentTimeMillis(), elapsed(start), outcome(failure), errorType(failure),
                    List.copyOf(trace.steps)));
        }
    }

    public static TransferEntity apply(FlowNode node, SourceEntity source, TransferEntity input) {
        if (!CURRENT.isBound()) return node.apply(source, input);
        Trace trace = CURRENT.get();
        trace.skipped = null;
        long start = System.nanoTime();
        Throwable failure = null;
        try {
            return node.apply(source, input);
        } catch (RuntimeException | Error ex) {
            failure = ex;
            throw ex;
        } finally {
            var cause = failure != null ? failure : trace.skipped;
            var result = failure == null && trace.skipped != null ? Outcome.SKIPPED : outcome(failure);
            String resolver = cause instanceof FlowNodeProcessException error ? error.getResolverName() : null;
            String code = cause != null && NestedExceptionUtils.getMostSpecificCause(cause) instanceof SpelEvaluationException spel
                    ? spel.getMessageCode().name() : null;
            trace.steps.add(new Step(node.getName(), elapsed(start), result, resolver, errorType(cause), code));
            trace.skipped = null;
        }
    }

    public static void skipped(FlowNodeProcessException failure) {
        if (CURRENT.isBound()) CURRENT.get().skipped = failure;
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000;
    }

    private static Outcome outcome(Throwable failure) {
        if (failure == null) return Outcome.SUCCESS;
        return failure instanceof FlowNodeProcessException node && node.getOriginalException() instanceof FilteredException
                ? Outcome.FILTERED : Outcome.FAILED;
    }

    private static String errorType(Throwable failure) {
        if (outcome(failure) != Outcome.FAILED) return null;
        return NestedExceptionUtils.getMostSpecificCause(failure).getClass().getSimpleName();
    }
}
