package ink.windlively.dataflow.core.connector;

import ink.windlively.dataflow.core.mq.MqInstanceConfig;
import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaConnectorTest {

    @Test
    void mapsDashedKeysToKafkaProperties() {
        MqInstanceConfig config = new MqInstanceConfig();
        config.setName("orders");
        Properties properties = new Properties();
        properties.put("bootstrap-servers", "localhost:9092");
        properties.put("linger-ms", "5");
        config.setProperties(properties);

        Properties mapped = KafkaConnector.toProperties(config);

        assertThat(mapped).containsEntry("bootstrap.servers", "localhost:9092")
                .containsEntry("linger.ms", "5");
        assertThat(mapped.contains("bootstrap-servers")).isFalse();
    }

    @Test
    void toleratesMissingProperties() {
        MqInstanceConfig config = new MqInstanceConfig();
        config.setName("orders");
        config.setProperties(null);

        assertThat(KafkaConnector.toProperties(config)).isEmpty();
    }
}
