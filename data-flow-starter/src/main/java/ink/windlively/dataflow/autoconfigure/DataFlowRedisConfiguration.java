package ink.windlively.dataflow.autoconfigure;

import ink.windlively.dataflow.core.DataFlowProperties;
import ink.windlively.dataflow.core.flow.DataFlowManager;
import ink.windlively.dataflow.monitor.AppStatusCollector;
import ink.windlively.dataflow.monitor.AppStatusProvider;
import ink.windlively.dataflow.monitor.impl.ClusterAppStatusCollector;
import ink.windlively.dataflow.monitor.impl.ClusterAppStatusProvider;
import ink.windlively.dataflow.server.entity.RefreshCacheMessage;
import ink.windlively.dataflow.server.service.FlowMonitorService;
import ink.windlively.dataflow.server.service.impl.DefaultMonitorService;
import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.util.concurrent.ScheduledExecutorService;
import java.util.stream.Stream;

import static ink.windlively.dataflow.server.entity.RefreshCacheMessage.TOPIC_NAME;

/**
 * Redis 相关组件: 序列化模板、配置热更新监听、集群状态采集
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "data-flow.enable", havingValue = "true", matchIfMissing = true)
@Slf4j
public class DataFlowRedisConfiguration {

    @Bean
    @ConditionalOnMissingBean(name = "redisTemplate")
    public RedisTemplate<String, String> redisTemplate(RedisConnectionFactory connectionFactory) {
        RedisTemplate<String, String> template = new RedisTemplate<>();
        template.setConnectionFactory(connectionFactory);
        StringRedisSerializer serializer = new StringRedisSerializer();
        template.setKeySerializer(serializer);
        template.setValueSerializer(serializer);
        template.setHashKeySerializer(serializer);
        template.setHashValueSerializer(serializer);
        template.afterPropertiesSet();
        return template;
    }

    @Bean
    @ConditionalOnBean(DataFlowManager.class)
    @ConditionalOnMissingBean
    RedisMessageListenerContainer redisMessageListenerContainer(RedisConnectionFactory connectionFactory,
                                                                DataFlowManager dataFlowManager) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener((message, pattern) -> {
            String body = new String(message.getBody());
            log.debug("receive redis message, topic: {}, body: {}", new String(message.getChannel()), body);
            RefreshCacheMessage refreshCacheMessage = GeneralTools.GSON().fromJson(body, RefreshCacheMessage.class);
            switch (refreshCacheMessage.getCacheType()) {
                case "flow-config":
                    if (StringUtils.isNoneEmpty(refreshCacheMessage.getSubExpression())) {
                        Stream.of(refreshCacheMessage.getSubExpression().split(","))
                                .map(String::trim)
                                .forEach(dataFlowManager::reload);
                    } else {
                        dataFlowManager.reload();
                    }
                    break;
                default:
                    log.warn("unknown cache type: {}", refreshCacheMessage.getCacheType());
            }
        }, new ChannelTopic(TOPIC_NAME));
        return container;
    }

    @Bean
    @ConditionalOnMissingBean
    AppStatusProvider appStatusProvider(RedisTemplate<String, String> redisTemplate) {
        return new ClusterAppStatusProvider(redisTemplate);
    }

    @Bean
    @ConditionalOnMissingBean
    FlowMonitorService flowMonitorService(AppStatusProvider appStatusProvider) {
        return new DefaultMonitorService(appStatusProvider);
    }

    @Bean
    @ConditionalOnMissingBean
    AppStatusCollector appStatusCollector(RedisTemplate<String, String> redisTemplate,
                                          @Qualifier("dataFlowMonitorExecutor") ScheduledExecutorService monitorExecutor) {
        return new ClusterAppStatusCollector(redisTemplate, monitorExecutor);
    }

}
