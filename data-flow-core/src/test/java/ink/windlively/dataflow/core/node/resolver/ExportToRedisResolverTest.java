package ink.windlively.dataflow.core.node.resolver;

import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.redis.RedisInstanceContainer;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExportToRedisResolverTest {

    @SuppressWarnings("unchecked")
    private static RedisTemplate<String, String> template(ValueOperations<String, String> values) {
        RedisTemplate<String, String> template = mock(RedisTemplate.class);
        when(template.opsForValue()).thenReturn(values);
        return template;
    }

    @SuppressWarnings("unchecked")
    @Test
    void writesToNamedRedisInstance() throws Exception {
        SpringELExpressionService expressions = mock(SpringELExpressionService.class);
        when(expressions.executeExpression(anyString(), eq(true))).thenAnswer(call -> call.getArgument(0) + "-value");

        ValueOperations<String, String> namedValues = mock(ValueOperations.class);
        RedisTemplate<String, String> named = template(namedValues);
        ValueOperations<String, String> defaultValues = mock(ValueOperations.class);
        RedisTemplate<String, String> fallback = template(defaultValues);
        RedisInstanceContainer container = new RedisInstanceContainer(fallback);
        container.put("cache_a", named);

        Map<String, Object> config = new HashMap<>();
        config.put("key", "order");
        config.put("value", "payload");
        config.put("command", "set");
        config.put("redis_instance", "cache_a");
        new ExportToRedisResolver(expressions, container).resolve(null, null, null, config, Map.of());

        verify(namedValues).set("order-value", "payload-value");
        verify(fallback, never()).opsForValue();
    }

    @SuppressWarnings("unchecked")
    @Test
    void fallsBackToDefaultRedisInstance() throws Exception {
        SpringELExpressionService expressions = mock(SpringELExpressionService.class);
        when(expressions.executeExpression(anyString(), eq(true))).thenAnswer(call -> call.getArgument(0) + "-value");

        ValueOperations<String, String> defaultValues = mock(ValueOperations.class);
        RedisTemplate<String, String> fallback = template(defaultValues);
        RedisInstanceContainer container = new RedisInstanceContainer(fallback);

        Map<String, Object> config = new HashMap<>();
        config.put("key", "order");
        config.put("value", "payload");
        config.put("command", "set");
        new ExportToRedisResolver(expressions, container).resolve(null, null, null, config, Map.of());

        verify(defaultValues).set("order-value", "payload-value");
    }
}
