package ink.windlively.dataflow.server;

import ink.windlively.dataflow.core.DataRouter;
import ink.windlively.dataflow.core.SourceEntity;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.ingest.DeadLetterPublisher;
import ink.windlively.dataflow.core.ingest.RetryPolicy;
import ink.windlively.dataflow.server.runtime.DefaultServerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.kafka.support.Acknowledgment;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class RealTimeDataConsumerTest {

    private final DataRouter router = mock(DataRouter.class);

    private final DeadLetterPublisher publisher = mock(DeadLetterPublisher.class);

    private final Acknowledgment acknowledgment = mock(Acknowledgment.class);

    private final ConsumerRecord<Long, byte[]> record =
            new ConsumerRecord<>("binlog", 0, 42L, 7L, new byte[]{1, 2, 3});

    private SourceEntity entity(String schema, String name) {
        return SourceEntity.builder().schema(schema).name(name).data(Map.of("id", 1)).build();
    }

    private RealTimeDataConsumer consumer(List<SourceEntity> entities,
                                          DeadLetterPublisher dlq,
                                          String schemaPattern,
                                          String tablePattern) {
        DefaultServerConfig config = new DefaultServerConfig();
        DefaultServerConfig.ListenTable listenTable = new DefaultServerConfig.ListenTable();
        listenTable.setSchema(schemaPattern);
        listenTable.setTables(List.of(tablePattern));
        config.setListenTableConfig(List.of(listenTable));
        RealTimeDataConsumer consumer = new RealTimeDataConsumer(config, router,
                mock(SpringELExpressionService.class), new RetryPolicy(3, 0), dlq) {
            @Override
            public List<SourceEntity> convert(byte[] body) {
                return entities;
            }
        };
        consumer.init();
        return consumer;
    }

    @Test
    void acknowledgesAfterSuccessfulProcessing() throws Exception {
        var consumer = consumer(List.of(entity("demo", "orders")), publisher, "demo", "orders");

        consumer.onMessage(List.of(record), acknowledgment);

        verify(router).routeAndProcessStrict(any());
        verify(acknowledgment).acknowledge();
        verify(publisher, never()).publish(any(), any(), any());
        assertThat(MDC.get("traceId")).isNull();
    }

    @Test
    void retriesUntilProcessingSucceeds() throws Exception {
        doThrow(new IllegalStateException("boom"))
                .doThrow(new IllegalStateException("boom"))
                .doReturn(List.of())
                .when(router).routeAndProcessStrict(any());
        var consumer = consumer(List.of(entity("demo", "orders")), publisher, "demo", "orders");

        consumer.onMessage(List.of(record), acknowledgment);

        verify(router, times(3)).routeAndProcessStrict(any());
        verify(acknowledgment).acknowledge();
        verify(publisher, never()).publish(any(), any(), any());
    }

    @Test
    void publishesToDeadLetterAfterExhaustingRetries() throws Exception {
        doThrow(new IllegalStateException("boom")).when(router).routeAndProcessStrict(any());
        var consumer = consumer(List.of(entity("demo", "orders")), publisher, "demo", "orders");

        consumer.onMessage(List.of(record), acknowledgment);

        verify(router, times(3)).routeAndProcessStrict(any());
        ArgumentCaptor<byte[]> key = ArgumentCaptor.forClass(byte[].class);
        verify(publisher).publish(key.capture(), eq(record.value()), any(Throwable.class));
        assertThat(new String(key.getValue())).isEqualTo("7");
        verify(acknowledgment).acknowledge();
    }

    @Test
    void failsWithoutAcknowledgementWhenNoDeadLetterPublisher() throws Exception {
        doThrow(new IllegalStateException("boom")).when(router).routeAndProcessStrict(any());
        var consumer = consumer(List.of(entity("demo", "orders")), null, "demo", "orders");

        assertThatThrownBy(() -> consumer.onMessage(List.of(record), acknowledgment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no dead letter publisher");

        verify(acknowledgment, never()).acknowledge();
        assertThat(MDC.get("traceId")).isNull();
    }

    @Test
    void failsWithoutAcknowledgementWhenDeadLetterPublicationFails() throws Exception {
        doThrow(new IllegalStateException("boom")).when(router).routeAndProcessStrict(any());
        doThrow(new IllegalStateException("kafka down")).when(publisher).publish(any(), any(), any());
        var consumer = consumer(List.of(entity("demo", "orders")), publisher, "demo", "orders");

        assertThatThrownBy(() -> consumer.onMessage(List.of(record), acknowledgment))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot publish failed offset");

        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    void skipsEntitiesOutsideListenConfiguration() throws Exception {
        var consumer = consumer(List.of(entity("other", "orders")), publisher, "demo", "orders");

        consumer.onMessage(List.of(record), acknowledgment);

        verify(router, never()).routeAndProcessStrict(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void skipsTablesOutsideListenConfiguration() throws Exception {
        var consumer = consumer(List.of(entity("demo", "users")), publisher, "demo", "orders");

        consumer.onMessage(List.of(record), acknowledgment);

        verify(router, never()).routeAndProcessStrict(any());
        verify(acknowledgment).acknowledge();
    }
}
