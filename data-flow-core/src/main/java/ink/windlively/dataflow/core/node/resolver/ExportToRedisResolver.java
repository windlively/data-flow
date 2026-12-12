package ink.windlively.dataflow.core.node.resolver;

import ink.windlively.dataflow.core.SourceEntity;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.TransferEntity;
import ink.windlively.dataflow.redis.RedisInstanceContainer;
import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 将处理结果写入 Redis, 支持 set/publish/lpush/rpush
 * <pre>
 * "export_to_redis": {
 *   "key": "data-flow:order:${[id]}",
 *   "value": "${#res}",
 *   "command": "set",
 *   "expire_seconds": 3600,
 *   "redis_instance": "cache_a"
 * }
 * </pre>
 * redis_instance 为空时使用全局 Redis 实例.
 */
@Slf4j
public class ExportToRedisResolver extends DefaultConfigurationResolver {

    private final RedisInstanceContainer redisInstances;

    public ExportToRedisResolver(SpringELExpressionService expressionService,
                                 RedisInstanceContainer redisInstances) {
        super(expressionService);
        this.redisInstances = redisInstances;
    }

    @Override
    public String getName() {
        return "export_to_redis";
    }

    @SuppressWarnings("unchecked")
    @Override
    public void resolve(SourceEntity source, TransferEntity input, TransferEntity target, Object config, Map<String, Object> rootData) throws Exception {
        if (config == null) return;
        checkConfigType(config, Map.class, "Map<String, Object>");
        Map<String, Object> cfg = (Map<String, Object>) config;
        RedisTemplate<String, String> redisTemplate = redisInstances.get(cfg.get("redis_instance") instanceof String name ? name : null);

        String key = (String) cfg.get("key");
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("export_to_redis requires 'key'");
        }
        key = String.valueOf(expressionService.executeExpression(key, true));

        String value;
        Object valueConfig = cfg.get("value");
        if (valueConfig instanceof String expression) {
            Object result = expressionService.executeExpression(expression, true);
            value = result instanceof CharSequence ? result.toString() : GeneralTools.GSON().toJson(result);
        } else {
            value = GeneralTools.GSON().toJson(input.getData());
        }

        String command = String.valueOf(cfg.getOrDefault("command", "set")).toLowerCase();
        switch (command) {
            case "set" -> {
                redisTemplate.opsForValue().set(key, value);
                if (cfg.get("expire_seconds") instanceof Number expire) {
                    redisTemplate.expire(key, expire.longValue(), TimeUnit.SECONDS);
                }
            }
            case "publish" -> redisTemplate.convertAndSend(key, value);
            case "lpush" -> redisTemplate.opsForList().leftPush(key, value);
            case "rpush" -> redisTemplate.opsForList().rightPush(key, value);
            default -> throw new IllegalArgumentException("unknown redis command: " + command);
        }
        log.debug("export to redis success, command: {}, key: {}", command, key);
    }

}
