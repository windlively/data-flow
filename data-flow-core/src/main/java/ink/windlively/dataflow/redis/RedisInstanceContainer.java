package ink.windlively.dataflow.redis;

import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.lang.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 命名 Redis 实例容器, 未指定实例名时回退到全局 RedisTemplate
 */
public class RedisInstanceContainer {

    @Nullable
    private final RedisTemplate<String, String> defaultInstance;

    private final Map<String, RedisTemplate<String, String>> instances = new ConcurrentHashMap<>();

    public RedisInstanceContainer(@Nullable RedisTemplate<String, String> defaultInstance) {
        this.defaultInstance = defaultInstance;
    }

    public RedisTemplate<String, String> get(@Nullable String name) {
        if (name == null || name.isBlank()) {
            if (defaultInstance == null) {
                throw new IllegalStateException("default redis instance is not available");
            }
            return defaultInstance;
        }
        RedisTemplate<String, String> instance = instances.get(name);
        if (instance == null) {
            throw new IllegalArgumentException("not found redis instance: " + name);
        }
        return instance;
    }

    public RedisTemplate<String, String> put(String name, RedisTemplate<String, String> instance) {
        return instances.put(name, instance);
    }

    public RedisTemplate<String, String> remove(String name) {
        return instances.remove(name);
    }

    public boolean contains(String name) {
        return instances.containsKey(name);
    }

    public List<String> names() {
        return List.copyOf(instances.keySet());
    }

}
