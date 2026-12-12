package ink.windlively.dataflow.test;

import ink.windlively.dataflow.core.*;
import ink.windlively.dataflow.core.flow.DataFlow;
import ink.windlively.dataflow.core.flow.DataFlowManager;
import ink.windlively.dataflow.core.flow.DefaultDataFlow;
import ink.windlively.dataflow.monitor.AppStatusCollector;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.*;

class RouterTest {
    private DefaultDataRouter router(List<DataFlow> flows, AppStatusCollector collector) {
        DataFlowManager manager = new DataFlowManager() {
            @Override public List<DataFlow> getFlow() { return flows; }
            @Override public List<DataFlow> getFlow(String source, String schema, String name) { return flows; }
            @Override public DataFlow getFlow(String flowName) { return null; }
            @Override public void reload() {}
            @Override public void reload(String source, String schema, String name) {}
            @Override public void reload(String flowName) {}
        };
        return new DefaultDataRouter(manager, collector, 4);
    }

    @Test
    void fanOutPreservesOrderLimitsConcurrencyAndRestoresTrace() throws Exception {
        AtomicInteger active = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        List<DataFlow> flows = IntStream.range(0, 100).<DataFlow>mapToObj(i -> {
            var flow = new DefaultDataFlow("flow" + i);
            flow.addLast((source, input) -> {
                assertThat(Thread.currentThread().isVirtual()).isTrue();
                assertThat(MDC.get("traceId")).startsWith("request-");
                assertThat(source.getData().put("id", i)).isNull();
                peak.accumulateAndGet(active.incrementAndGet(), Math::max);
                Thread.yield();
                active.decrementAndGet();
                return input;
            });
            return flow;
        }).toList();
        var source = SourceEntity.builder().data(Map.of()).build();
        try (var router = router(flows, AppStatusCollector.EMPTY_COLLECTOR);
             var trace = MDC.putCloseable("traceId", "request")) {
            var results = router.routeAndProcess(source);
            assertThat(results.stream().map(r -> r.getData().get("id")).toList())
                    .isEqualTo(IntStream.range(0, 100).boxed().toList());
            assertThat(peak.get()).isBetween(1, 4);
            assertThat(source.getData()).isEmpty();
            assertThat(MDC.get("traceId")).isEqualTo("request");
        }
    }

    @Test
    void filteredBranchCountsAsSuccessWithoutResult() throws Exception {
        var filtered = new DefaultDataFlow("filtered");
        filtered.addLast((source, input) -> { throw new FlowNodeProcessException("filter", new FilteredException()); });
        AtomicInteger success = new AtomicInteger();
        var status = new AppStatusCollector() {
            @Override public void successOne(String flow, SourceEntity source) { success.incrementAndGet(); }
        };
        try (var router = router(List.of(filtered, new DefaultDataFlow("other")), status)) {
            assertThat(router.routeAndProcess(SourceEntity.builder().data(Map.of()).build())).hasSize(1);
            assertThat(success.get()).isEqualTo(2);
            assertThat(MDC.get("traceId")).isNull();
        }
    }

    @Test
    void emptyRouteDoesNotLeakTrace() throws Exception {
        try (var router = router(List.of(), AppStatusCollector.EMPTY_COLLECTOR)) {
            assertThat(router.routeAndProcess(SourceEntity.builder().data(Map.of()).build())).isEmpty();
            assertThat(MDC.get("traceId")).isNull();
        }
    }

    @Test
    void strictModePropagatesFlowFailureWhileLenientModeCollects() throws Exception {
        var broken = new DefaultDataFlow("broken");
        broken.addLast((source, input) -> {
            throw new IllegalStateException("boom");
        });
        try (var router = router(List.of(broken), AppStatusCollector.EMPTY_COLLECTOR)) {
            var source = SourceEntity.builder().data(Map.of()).build();
            assertThat(router.routeAndProcess(source)).isEmpty();
            assertThatThrownBy(() -> router.routeAndProcessStrict(source))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("boom");
        }
    }
}
