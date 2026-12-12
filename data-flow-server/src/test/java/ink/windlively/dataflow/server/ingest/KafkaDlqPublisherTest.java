package ink.windlively.dataflow.server.ingest;

import ink.windlively.dataflow.server.runtime.DefaultServerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KafkaDlqPublisherTest {

    private DefaultServerConfig.Ingest ingest(Map<String, String> properties) {
        DefaultServerConfig.Ingest ingest = new DefaultServerConfig.Ingest();
        ingest.setDlqTopic("dead-letters");
        ingest.setDlqProperties(properties);
        return ingest;
    }

    @Test
    void requiresBootstrapServers() {
        assertThatThrownBy(() -> KafkaDlqPublisher.producerProperties(ingest(Map.of())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("bootstrap-servers");
    }

    @Test
    void normalizesKeysAndDefaultsByteSerializers() {
        Properties properties = KafkaDlqPublisher.producerProperties(
                ingest(Map.of("bootstrap-servers", "localhost:9092", "acks", "all")));

        assertThat(properties)
                .containsEntry(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092")
                .containsEntry(ProducerConfig.ACKS_CONFIG, "all")
                .containsEntry(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName())
                .containsEntry(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName());
        assertThat(properties.containsKey("bootstrap-servers")).isFalse();
    }

    @Test
    void keepsExplicitSerializerConfiguration() {
        Properties properties = KafkaDlqPublisher.producerProperties(
                ingest(Map.of(
                        "bootstrap-servers", "localhost:9092",
                        "value-serializer", "org.example.CustomSerializer")));

        assertThat(properties.get(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG))
                .isEqualTo("org.example.CustomSerializer");
    }
}
