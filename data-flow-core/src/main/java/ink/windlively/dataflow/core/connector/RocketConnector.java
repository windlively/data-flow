package ink.windlively.dataflow.core.connector;

import ink.windlively.dataflow.core.mq.MessageQueueInstance;
import ink.windlively.dataflow.core.mq.MqInstanceConfig;
import ink.windlively.dataflow.core.mq.RocketInstance;
import org.apache.rocketmq.client.exception.MQClientException;

import java.util.Properties;

public class RocketConnector implements MessageQueueConnector {

    @Override
    public String type() {
        return "rocket";
    }

    @Override
    public String description() {
        return "RocketMQ 生产者连接器";
    }

    @Override
    public MessageQueueInstance<?, ?> create(MqInstanceConfig config) {
        Properties properties = config.getProperties();
        if (properties == null) {
            throw new IllegalArgumentException("mq instance properties is null: " + config.getName());
        }
        try {
            return new RocketInstance(config.getName(),
                    properties.getProperty("group-id"), properties.getProperty("name-serv"));
        } catch (MQClientException ex) {
            throw new IllegalStateException("cannot create rocket instance: " + config.getName(), ex);
        }
    }
}
