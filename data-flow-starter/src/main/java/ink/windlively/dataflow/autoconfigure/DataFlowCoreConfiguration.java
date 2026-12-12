package ink.windlively.dataflow.autoconfigure;

import ink.windlively.dataflow.core.DataFlowProperties;
import ink.windlively.dataflow.core.DataRouter;
import ink.windlively.dataflow.core.DefaultDataRouter;
import ink.windlively.dataflow.core.Registry;
import ink.windlively.dataflow.core.SimpleRegistry;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.ExpressionService;
import ink.windlively.dataflow.core.connector.Connector;
import ink.windlively.dataflow.core.connector.ConnectorCatalog;
import ink.windlively.dataflow.core.connector.KafkaConnector;
import ink.windlively.dataflow.core.connector.MessageQueueContainerFactory;
import ink.windlively.dataflow.core.connector.RocketConnector;
import ink.windlively.dataflow.core.connector.SimpleConnectorCatalog;
import ink.windlively.dataflow.core.flow.DataFlowManager;
import ink.windlively.dataflow.core.mq.MessageQueueContainer;
import ink.windlively.dataflow.core.mq.SimpleMessageQueueContainer;
import ink.windlively.dataflow.core.node.resolver.AdditionalExpressionResolver;
import ink.windlively.dataflow.core.node.resolver.ConditionalExpressionResolver;
import ink.windlively.dataflow.core.node.resolver.DefaultConfigurationResolver;
import ink.windlively.dataflow.core.node.resolver.EvalContextResolver;
import ink.windlively.dataflow.core.node.resolver.ExportToHttpResolver;
import ink.windlively.dataflow.core.node.resolver.ExportToMQResolver;
import ink.windlively.dataflow.core.node.resolver.ExportToRDBResolver;
import ink.windlively.dataflow.core.node.resolver.ExportToRedisResolver;
import ink.windlively.dataflow.core.node.resolver.FilterResolver;
import ink.windlively.dataflow.core.node.resolver.SimpleConvertResolver;
import ink.windlively.dataflow.core.node.resolver.SimpleCopyFieldsResolver;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.datasource.dao.CommonJdbcDao;
import ink.windlively.dataflow.datasource.dao.DefaultCommonJdbcDao;
import ink.windlively.dataflow.monitor.AppStatusCollector;
import ink.windlively.dataflow.monitor.ExecutionJournal;
import ink.windlively.dataflow.redis.RedisInstanceContainer;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.RedisTemplate;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;

/**
 * 引擎核心装配: 表达式服务、节点解析器、MQ/Redis 容器与数据路由
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "data-flow.enable", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(DataFlowProperties.class)
@Slf4j
public class DataFlowCoreConfiguration {

    private final ApplicationContext applicationContext;

    public DataFlowCoreConfiguration(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Bean
    @ConditionalOnMissingBean
    HttpClient dataFlowHttpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @Bean(name = "flowNodeResolver")
    @ConditionalOnMissingBean(name = "flowNodeResolver")
    Registry<DefaultConfigurationResolver> flowNodeConvertResolver(SpringELExpressionService expressionService,
                                                                   CommonJdbcDao commonJdbcDao,
                                                                   MessageQueueContainer messageQueueContainer,
                                                                   RedisInstanceContainer redisInstanceContainer,
                                                                   HttpClient httpClient) {
        SimpleRegistry<DefaultConfigurationResolver> registry = new SimpleRegistry<>();
        registry.addLast(new EvalContextResolver(expressionService, commonJdbcDao));
        registry.addLast(new FilterResolver(expressionService));
        registry.addLast(new SimpleConvertResolver(expressionService));
        registry.addLast(new SimpleCopyFieldsResolver(expressionService));
        registry.addLast(new ConditionalExpressionResolver(expressionService));
        registry.addLast(new AdditionalExpressionResolver(expressionService));
        registry.addLast(new ExportToRDBResolver(expressionService, commonJdbcDao));
        registry.addLast(new ExportToMQResolver(expressionService, messageQueueContainer));
        registry.addLast(new ExportToHttpResolver(expressionService, httpClient));
        registry.addLast(new ExportToRedisResolver(expressionService, redisInstanceContainer));
        registry.effect();
        return registry;
    }

    @Bean
    @ConditionalOnMissingBean
    ConnectorCatalog connectorCatalog(ObjectProvider<Connector> connectors) {
        SimpleConnectorCatalog catalog = new SimpleConnectorCatalog();
        catalog.register(new KafkaConnector());
        catalog.register(new RocketConnector());
        connectors.orderedStream().forEach(catalog::register);
        return catalog;
    }

    @Bean
    @ConditionalOnMissingBean
    MessageQueueContainer messageQueueContainer(DataFlowProperties dataFlowProperties,
                                                ConnectorCatalog connectorCatalog) {
        return MessageQueueContainerFactory.create(dataFlowProperties, connectorCatalog);
    }

    @Bean
    @ConditionalOnMissingBean
    RedisInstanceContainer redisInstanceContainer(RedisTemplate<String, String> redisTemplate) {
        return new RedisInstanceContainer(redisTemplate);
    }

    @Bean
    @ConditionalOnMissingBean
    ExecutionJournal executionJournal() {
        return new ExecutionJournal();
    }

    @Bean
    @ConditionalOnMissingBean
    DataRouter dataRouter(DataFlowManager dataFlowManager,
                          AppStatusCollector statusCollector,
                          ExecutionJournal executionJournal,
                          DataFlowProperties dataFlowProperties,
                          ObjectProvider<MeterRegistry> meterRegistry) {
        return new DefaultDataRouter(dataFlowManager, statusCollector,
                dataFlowProperties.getMaxConcurrency(), executionJournal, meterRegistry.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean(ExpressionService.class)
    @ConditionalOnProperty(name = "multi-data-source.enable", havingValue = "false")
    SpringELExpressionService springELExpressionService() {
        return new SpringELExpressionService(applicationContext, new HashMap<>());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "multi-data-source.enable", havingValue = "false")
    CommonJdbcDao commonJdbcDao() {
        return new DefaultCommonJdbcDao(new DynamicDataSource());
    }

}
