package ink.windlively.dataflow.monitor.impl;

import ink.windlively.dataflow.core.DataFlowProperties;
import ink.windlively.dataflow.core.FlowFailInfo;
import ink.windlively.dataflow.core.SourceEntity;
import ink.windlively.dataflow.monitor.AppStatusCollector;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.lang.Nullable;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;

import static ink.windlively.dataflow.monitor.StatisticFields.*;

@Slf4j
public class ClusterAppStatusCollector implements AppStatusCollector, InitializingBean {

    private final RedisTemplate<String, String> redisTemplate;

    private final String instanceName;

    private final String redisPrefix;

    public final static String MONITOR_REDIS_KEY_PREFIX = DataFlowProperties.REDIS_KEY_PREFIX + "monitor:";

    public final String redisActiveKey;

    public final ScheduledExecutorService executorService;

    private final ConcurrentHashMap<String, ConcurrentHashMap<String, LongAdder>> pendingCounters = new ConcurrentHashMap<>();

    public ClusterAppStatusCollector(RedisTemplate<String, String> redisTemplate,
                                     ScheduledExecutorService executorService) {
        this.redisTemplate = redisTemplate;
        this.executorService = executorService;
        try {
            InetAddress localHost = InetAddress.getLocalHost();
            instanceName = localHost.getHostName() + "@" + localHost.getHostAddress();
            log.info("current instance name {}", instanceName);
            // 监控数据的key前缀
            redisPrefix = MONITOR_REDIS_KEY_PREFIX + instanceName + ":";
            // 当前实例活动监测的key
            redisActiveKey = MONITOR_REDIS_KEY_PREFIX + "active-instance:" + instanceName;
            // 向redis保存当前实例名称，不会删除
            redisTemplate.opsForHash().increment(DataFlowProperties.REDIS_INSTANCE_REGISTER_KEY, instanceName, 1);
            // 心跳检测
            redisTemplate.opsForValue().set(redisActiveKey, "active", 2, TimeUnit.MINUTES);
            executorService.scheduleWithFixedDelay(this::heartbeats, 0, 10, TimeUnit.SECONDS);
            executorService.scheduleWithFixedDelay(this::flush, 1, 1, TimeUnit.SECONDS);
        } catch (UnknownHostException e) {
            throw new IllegalStateException(e);
        }
    }


    @Override
    public void receiveOneMsg(SourceEntity sourceEntity) {
        countOne(redisPrefix + STC_FIELD_MSG_RECEIVED, genNameSpace(sourceEntity));
    }

    @Override
    public void processOneMsg(SourceEntity sourceEntity) {
        countOne(redisPrefix + STC_FIELD_MSG_PROCESSED, genNameSpace(sourceEntity));
    }

    @Override
    public void inflowOne(String flowName, SourceEntity sourceEntity) {
        countOne(redisPrefix + STC_FIELD_INFLOW, flowName);
    }

    @Override
    public void successOne(String flowName, SourceEntity sourceEntity) {
        countOne(redisPrefix + STC_FIELD_SUCCESSFUL, flowName);
    }

    @Override
    public void failedOne(String flowName, SourceEntity sourceEntity) {
        countOne(redisPrefix + STC_FIELD_FAILURE, flowName);
    }

    @Override
    public void failedOne(String flowName, SourceEntity sourceEntity, @Nullable FlowFailInfo failInfo) {
        failedOne(flowName, sourceEntity);
    }

    @Override
    public void afterPropertiesSet() throws Exception {

    }

    private void countOne(String key, String hashKey) {
        pendingCounters.computeIfAbsent(key, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(hashKey, k -> new LongAdder())
                .increment();
    }

    void flush() {
        if (pendingCounters.isEmpty()) return;
        Map<String, Map<String, LongAdder>> batch = new LinkedHashMap<>();
        for (String key : pendingCounters.keySet()) {
            ConcurrentHashMap<String, LongAdder> counters = pendingCounters.remove(key);
            if (counters != null && !counters.isEmpty()) {
                batch.put(key, counters);
            }
        }
        if (batch.isEmpty()) return;
        try {
            @SuppressWarnings("unchecked")
            RedisSerializer<String> keySerializer = (RedisSerializer<String>) redisTemplate.getKeySerializer();
            @SuppressWarnings("unchecked")
            RedisSerializer<String> hashKeySerializer = (RedisSerializer<String>) redisTemplate.getHashKeySerializer();
            redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
                batch.forEach((key, counters) -> {
                    byte[] rawKey = keySerializer.serialize(key);
                    counters.forEach((field, adder) -> {
                        long delta = adder.sumThenReset();
                        if (delta != 0) {
                            connection.hIncrBy(rawKey, hashKeySerializer.serialize(field), delta);
                        }
                    });
                });
                return null;
            });
        } catch (RuntimeException ex) {
            log.warn("flush monitor counters failed, {} keys dropped", batch.size(), ex);
        }
    }

    private static String genNameSpace(SourceEntity sourceEntity) {
        return String.join(".", sourceEntity.getSource(), sourceEntity.getSchema(), sourceEntity.getName());
    }

    private void heartbeats() {
        redisTemplate.expire(redisActiveKey, 2, TimeUnit.MINUTES);
    }
}
