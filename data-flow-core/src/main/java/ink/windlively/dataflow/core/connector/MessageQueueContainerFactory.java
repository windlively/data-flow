package ink.windlively.dataflow.core.connector;

import ink.windlively.dataflow.core.DataFlowProperties;
import ink.windlively.dataflow.core.mq.MessageQueueContainer;
import ink.windlively.dataflow.core.mq.MqInstanceConfig;
import ink.windlively.dataflow.core.mq.SimpleMessageQueueContainer;

import java.util.Objects;
import java.util.Optional;

/**
 * 根据配置与连接器目录装配消息队列容器
 */
public final class MessageQueueContainerFactory {

    private MessageQueueContainerFactory() {
    }

    public static MessageQueueContainer create(DataFlowProperties properties, ConnectorCatalog catalog) {
        MessageQueueContainer container = new SimpleMessageQueueContainer();
        Optional.ofNullable(properties.getMqInstances()).ifPresent(configs -> {
            for (MqInstanceConfig config : configs) {
                String type = config.getType() == null ? properties.getDefaultMqType() : config.getType();
                String name = Objects.requireNonNull(config.getName(), "must assign a name for mq instance");
                try {
                    MessageQueueConnector connector = catalog.require(type, MessageQueueConnector.class);
                    container.add(connector.create(config));
                } catch (RuntimeException ex) {
                    throw new IllegalStateException(String.format(
                            "exception on create mq instance: %s, %s", name, ex.getMessage()), ex);
                }
            }
        });
        return container;
    }
}
