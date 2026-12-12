package ink.windlively.dataflow.server.ingest;

import ink.windlively.dataflow.core.ingest.DeadLetterPublisher;
import ink.windlively.dataflow.server.runtime.DefaultServerConfig;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;

/**
 * 将重试耗尽的消息写入死信 topic, 同步等待发送结果以便决定是否确认原消息
 */
public class KafkaDlqPublisher implements DeadLetterPublisher, AutoCloseable {

    private final String topic;

    private final KafkaProducer<byte[], byte[]> producer;

    KafkaDlqPublisher(String topic, KafkaProducer<byte[], byte[]> producer) {
        this.topic = topic;
        this.producer = producer;
    }

    public static KafkaDlqPublisher create(DefaultServerConfig.Ingest ingest) {
        String topic = ingest.getDlqTopic();
        if (topic == null || topic.isBlank()) {
            throw new IllegalStateException("data-flow.server.ingest.dlq-topic must not be blank");
        }
        return new KafkaDlqPublisher(topic, new KafkaProducer<>(producerProperties(ingest)));
    }

    static Properties producerProperties(DefaultServerConfig.Ingest ingest) {
        Properties properties = new Properties();
        Map<String, String> configured = ingest.getDlqProperties();
        if (configured != null) {
            configured.forEach((key, value) -> properties.put(key.replace('-', '.'), value));
        }
        if (properties.get(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG) == null) {
            throw new IllegalStateException(
                    "data-flow.server.ingest.dlq-properties.bootstrap-servers is required");
        }
        properties.putIfAbsent(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName());
        properties.putIfAbsent(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class.getName());
        return properties;
    }

    @Override
    public void publish(byte[] key, byte[] payload, Throwable cause) throws Exception {
        ProducerRecord<byte[], byte[]> record = new ProducerRecord<>(topic, key, payload);
        record.headers()
                .add("x-error-class", cause.getClass().getName().getBytes(StandardCharsets.UTF_8))
                .add("x-error-message", String.valueOf(cause.getMessage()).getBytes(StandardCharsets.UTF_8));
        producer.send(record).get();
    }

    @Override
    public void close() {
        producer.close();
    }
}
