package ink.windlively.dataflow.server.ingest;

import com.alibaba.otter.canal.protocol.Message;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.core.ingest.DeadLetterPublisher;
import ink.windlively.dataflow.server.KafkaConfig;
import ink.windlively.dataflow.server.RealTimeDataConsumer;
import ink.windlively.dataflow.core.DataRouter;
import ink.windlively.dataflow.server.runtime.DefaultServerConfig;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.BatchMessageListener;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Canal通道的Kafka配置
 * @author baijunhan
 * @date 2020-3-27
 */
@Configuration
@ConditionalOnProperty(value = "data-flow.server.enable-kafka", havingValue = "true", matchIfMissing = true)
@Slf4j
public class KafkaConsumerConfiguration {

    public KafkaConsumerConfiguration(DataRouter dataRouter,
                                      DefaultServerConfig defaultServerConfig,
                                      SpringELExpressionService expressionService,
                                      ObjectProvider<DeadLetterPublisher> deadLetterPublisher) {
        this.dataRouter = dataRouter;
        this.defaultServerConfig = defaultServerConfig;
        this.expressionService = expressionService;
        this.deadLetterPublisher = deadLetterPublisher;
    }

    private final DataRouter dataRouter;

    private final DefaultServerConfig defaultServerConfig;

    private final SpringELExpressionService expressionService;

    private final ObjectProvider<DeadLetterPublisher> deadLetterPublisher;

    @Bean
    public BatchMessageListener<Long, byte[]> batchMessageListener(){
        return new RealTimeDataConsumer(defaultServerConfig, dataRouter, expressionService,
                defaultServerConfig.getIngest().retryPolicy(), deadLetterPublisher.getIfAvailable());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "data-flow.server.ingest.dlq-topic")
    KafkaDlqPublisher kafkaDlqPublisher() {
        return KafkaDlqPublisher.create(defaultServerConfig.getIngest());
    }

    @Bean
    ConsumerFactory<Long, Message> consumerFactory(){
        KafkaConfig.ConsumerConfig config = defaultServerConfig.getKafka().getConsumer();
        config.setProperties(config.getProperties().entrySet().stream()
                .collect(Collectors.toMap((e) -> e.getKey().replace('-','.'), Map.Entry::getValue)));
        log.info("canal kafka consume config: {}", config.getProperties());
        return new DefaultKafkaConsumerFactory<>(config.getProperties());
    }

    @Bean
    ContainerProperties containerProperties(){
        KafkaConfig.ContainerConfig containerConfig = defaultServerConfig.getKafka().getContainer();
        List<String> topics = containerConfig.getTopics();
        ContainerProperties containerProperties = new ContainerProperties(topics.toArray(new String[0]));
        containerProperties.setAckMode(containerConfig.getAckMode());
        containerProperties.setMessageListener(batchMessageListener());
        containerProperties.setCommitCallback((offsets, exception) -> log.info("commit offset {}", offsets));
        return containerProperties;
    }

    @Bean
    KafkaMessageListenerContainer<Long,Message> messageListenerContainer(){
        return new KafkaMessageListenerContainer<>(consumerFactory(), containerProperties());
    }

    @Bean
    ConcurrentKafkaListenerContainerFactory<Long,Message> kafkaListenerContainerFactory(){
        ConcurrentKafkaListenerContainerFactory<Long,Message> containerFactory = new ConcurrentKafkaListenerContainerFactory<>();
        containerFactory.setConsumerFactory(consumerFactory());
        return containerFactory;
    }

}
