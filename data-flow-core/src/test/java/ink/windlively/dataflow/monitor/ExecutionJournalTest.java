package ink.windlively.dataflow.monitor;

import ink.windlively.dataflow.core.*;
import ink.windlively.dataflow.core.flow.DefaultDataFlow;
import ink.windlively.dataflow.core.node.ConfigurableFlowNode;
import ink.windlively.dataflow.core.node.resolver.DefaultConfigurationResolver;
import ink.windlively.dataflow.core.node.resolver.FilterResolver;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import static ink.windlively.dataflow.core.FlowExecution.Outcome.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExecutionJournalTest {
    @Test
    void countsSurviveEvictionAndExpireAfterTheWindow() {
        var clock = mock(Clock.class);
        when(clock.millis()).thenReturn(1000L);
        var journal = new ExecutionJournal(clock);
        for (int i = 0; i <= ExecutionJournal.CAPACITY; i++) {
            journal.completed(new FlowExecution("trace-" + i, "sync", "db.orders", 1000L, 300,
                    i == 0 ? FAILED : SUCCESS, null, List.of()));
        }
        assertThat(journal.search("", "", FAILED, 10).items()).isEmpty();
        assertThat(journal.search("", "sync", SUCCESS, 1000).items()).hasSize(ExecutionJournal.CAPACITY);
        assertThat(journal.overview(60).samples()).isEmpty();
        when(clock.millis()).thenReturn(3000L);
        var snapshot = journal.overview(60);
        assertThat(snapshot.samples()).hasSize(2);
        assertThat(snapshot.samples().getFirst().failed()).isOne();
        assertThat(snapshot.samples().getLast().success()).isZero();
        assertThat(snapshot.flows()).containsEntry("sync", 1001L);
        when(clock.millis()).thenReturn(905000L);
        assertThat(journal.overview(9999).samples()).hasSize(900);
        assertThat(journal.overview(900).flows()).isEmpty();
    }

    @Test
    void recordsFilterFailureAndSkippedStepsWithoutKeepingPayloads() throws Exception {
        var expressions = new SpringELExpressionService(null, Map.of());
        var resolvers = new SimpleRegistry<DefaultConfigurationResolver>();
        resolvers.addLast(new FilterResolver(expressions)).effect();
        var node = new ConfigurableFlowNode("check", resolvers, expressions);
        var flow = new DefaultDataFlow("sync");
        flow.addLast(node);
        var source = SourceEntity.builder().data(Map.of("secret", "private value")).build();
        var journal = new ExecutionJournal();

        node.setConfig(Map.of("filter", "false"));
        assertThatThrownBy(() -> FlowExecution.run(flow, source, "a", journal))
                .isInstanceOf(FlowNodeProcessException.class);
        assertThat(journal.search("check", "sync", FILTERED, 1).matches()).isOne();
        node.setConfig(Map.of("filter", "[absent] + 1"));
        assertThatThrownBy(() -> FlowExecution.run(flow, source, "b", journal))
                .isInstanceOf(FlowNodeProcessException.class);
        var failure = journal.search("FILTER", "sync", FAILED, 1).items().getFirst();
        assertThat(failure.steps().getFirst().resolver()).isEqualTo("filter");
        assertThat(failure.toString()).doesNotContain("private value", "absent");
        node.setConfig(Map.of("filter", "[absent] + 1", "skip_if_exception", true));
        assertThat(FlowExecution.run(flow, source, "c", journal).getData()).isEqualTo(source.getData());
        assertThat(journal.search("", "sync", SUCCESS, 1).items().getFirst().steps().getFirst().outcome())
                .isEqualTo(SKIPPED);
    }
}
