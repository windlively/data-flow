package ink.windlively.dataflow.autoconfigure;

import ink.windlively.dataflow.core.DataFlowProperties;
import ink.windlively.dataflow.core.Registry;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.flow.ConfigurableDataFlowManager;
import ink.windlively.dataflow.core.mq.MessageQueueContainer;
import ink.windlively.dataflow.core.node.resolver.DefaultConfigurationResolver;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.redis.RedisInstanceContainer;
import ink.windlively.dataflow.server.audit.AuditLogService;
import ink.windlively.dataflow.server.config.MongoDataFlowManager;
import ink.windlively.dataflow.server.service.DataSourceService;
import ink.windlively.dataflow.server.service.FlowConfigService;
import ink.windlively.dataflow.server.service.impl.DefaultConfigService;
import ink.windlively.dataflow.server.service.impl.DefaultDataSourceService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.redis.core.RedisTemplate;

/**
 * 管理端装配: Mongo 配置存储、数据源连接管理与配置服务
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "data-flow.enable", havingValue = "true", matchIfMissing = true)
public class DataFlowAdminConfiguration {

    @Bean(name = "dataFlowManager")
    @ConditionalOnMissingBean(name = "dataFlowManager")
    MongoDataFlowManager dataFlowManager(MongoTemplate mongoTemplate,
                                         RedisTemplate<String, String> redisTemplate,
                                         @Qualifier("flowNodeResolver") Registry<DefaultConfigurationResolver> flowNodeResolver,
                                         SpringELExpressionService expressionService) {
        return new MongoDataFlowManager(mongoTemplate, redisTemplate, flowNodeResolver, expressionService);
    }

    @Bean
    @ConditionalOnMissingBean
    DataSourceService dataSourceService(RedisTemplate<String, String> redisTemplate,
                                        RedisInstanceContainer redisInstanceContainer,
                                        MessageQueueContainer messageQueueContainer,
                                        ObjectProvider<DynamicDataSource> dynamicDataSource,
                                        ObjectProvider<AuditLogService> auditLogService) {
        return new DefaultDataSourceService(redisTemplate, redisInstanceContainer,
                messageQueueContainer, dynamicDataSource, auditLogService);
    }

    @Bean
    @ConditionalOnMissingBean
    FlowConfigService flowConfigService(ConfigurableDataFlowManager dataFlowManager,
                                        RedisTemplate<String, String> redisTemplate,
                                        ObjectProvider<AuditLogService> auditLogService,
                                        DataFlowProperties dataFlowProperties) {
        return new DefaultConfigService(dataFlowManager, redisTemplate, auditLogService.getIfAvailable(),
                dataFlowProperties.getConfigCenter().getVersionHistoryLimit());
    }
}
