package ink.windlively.dataflow.redis;

import org.springframework.data.redis.core.RedisTemplate;

import java.util.concurrent.TimeUnit;

public class RedisLock {

    private final RedisTemplate<String, String> redisTemplate;

    public RedisLock(RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public boolean lock(String key, int maxLockedTime) {
        Long value = redisTemplate.opsForValue().increment(key);
        boolean success = value != null && value == 1L;
        if (success) {
            redisTemplate.expire(key, maxLockedTime, TimeUnit.SECONDS);
        }
        return success;
    }

    public boolean lock(String key) {
        return lock(key, 3600);
    }

    public void unlock(String key) {
        redisTemplate.delete(key);
    }
}
