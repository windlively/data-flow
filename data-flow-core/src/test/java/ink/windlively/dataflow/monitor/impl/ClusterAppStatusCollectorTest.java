package ink.windlively.dataflow.monitor.impl;

import ink.windlively.dataflow.core.SourceEntity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ClusterAppStatusCollectorTest {

    @SuppressWarnings("unchecked")
    @Test
    void flushAggregatesCountersIntoOneIncrPerField() {
        RedisTemplate<String, String> template = mock(RedisTemplate.class);
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(template.opsForHash()).thenReturn(hashOps);
        when(template.opsForValue()).thenReturn(valueOps);
        doReturn(new StringRedisSerializer()).when(template).getKeySerializer();
        doReturn(new StringRedisSerializer()).when(template).getHashKeySerializer();

        RedisConnection connection = mock(RedisConnection.class);
        when(template.executePipelined(any(RedisCallback.class))).thenAnswer(call -> {
            ((RedisCallback<?>) call.getArgument(0)).doInRedis(connection);
            return List.of();
        });

        ClusterAppStatusCollector collector =
                new ClusterAppStatusCollector(template, mock(ScheduledExecutorService.class));
        SourceEntity source = SourceEntity.builder().source("s").schema("db").name("t").data(Map.of()).build();
        collector.receiveOneMsg(source);
        collector.receiveOneMsg(source);
        collector.successOne("flow-a", source);

        collector.flush();

        ArgumentCaptor<byte[]> keyCaptor = ArgumentCaptor.forClass(byte[].class);
        ArgumentCaptor<byte[]> fieldCaptor = ArgumentCaptor.forClass(byte[].class);
        ArgumentCaptor<Long> deltaCaptor = ArgumentCaptor.forClass(Long.class);
        verify(connection, times(2)).hIncrBy(keyCaptor.capture(), fieldCaptor.capture(), deltaCaptor.capture());

        Map<String, Long> deltas = new HashMap<>();
        for (int i = 0; i < 2; i++) {
            String key = new String(keyCaptor.getAllValues().get(i), StandardCharsets.UTF_8);
            assertThat(key).startsWith("data-flow:monitor:");
            deltas.put(new String(fieldCaptor.getAllValues().get(i), StandardCharsets.UTF_8), deltaCaptor.getAllValues().get(i));
        }
        assertThat(deltas).containsEntry("s.db.t", 2L).containsEntry("flow-a", 1L);
        assertThat(keyCaptor.getAllValues().stream()
                .map(key -> new String(key, StandardCharsets.UTF_8))
                .toList()).anyMatch(key -> key.endsWith("msg-received"))
                .anyMatch(key -> key.endsWith("successful"));

        collector.flush();
        verifyNoMoreInteractions(connection);
    }
}
