package ink.windlively.dataflow.core.connector;

import ink.windlively.dataflow.core.mq.KafkaInstance;
import ink.windlively.dataflow.core.mq.MessageQueueInstance;
import ink.windlively.dataflow.core.mq.MqInstanceConfig;

import java.util.Properties;

public class KafkaConnector implements MessageQueueConnector {

    @Override
    public String type() {
        return "kafka";
    }

    @Override
    public String description() {
        return "Kafka 生产者连接器";
    }

    @Override
    public MessageQueueInstance<?, ?> create(MqInstanceConfig config) {
        return new KafkaInstance(toProperties(config), config.getName());
    }

    static Properties toProperties(MqInstanceConfig config) {
        Properties properties = new Properties();
        if (config.getProperties() != null) {
            config.getProperties().forEach((key, value) ->
                    properties.put(String.valueOf(key).replace('-', '.'), value));
        }
        return properties;
    }
}
