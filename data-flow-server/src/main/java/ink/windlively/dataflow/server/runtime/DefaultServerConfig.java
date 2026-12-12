package ink.windlively.dataflow.server.runtime;

import ink.windlively.dataflow.core.ingest.RetryPolicy;
import ink.windlively.dataflow.server.KafkaConfig;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Data
@ConfigurationProperties("data-flow.server")
public class DefaultServerConfig {

    private boolean enableKafka = true;

    private boolean enableHttpInvoke = true;

    private boolean modifyConfigWithHttp = true;

    private List<ListenTable> listenTableConfig = new ArrayList<>();

    @NestedConfigurationProperty
    private KafkaMsg kafkaMsg = new KafkaMsg();

    @NestedConfigurationProperty
    private KafkaConfig kafka;

    @NestedConfigurationProperty
    private Ingest ingest = new Ingest();

    public enum  KafkaMsgType{

        /**
         * 默认的canal消息(protobuf压缩)
         */
        CANAL,

        /**
         * 解压的canal消息(JSON文本格式)
         */
        CANAL_PLAIN,

        /**
         * OGG消息(JSON文本格式)
         */
        OGG,

        /**
         * SourceEntity消息(JSON文本格式)
         */
        SOURCE_ENTITY,
        /**
         * 其他格式的json
         */
        JSON,

        /**
         * 其他格式的json列表
         */
        JSON_ARRAY

    }

    @Data
    public static class JsonMsgConvertConfig{

        private String id;

        private String key;

        private String source;

        private String schema;

        private String name;

        private String timestamp;

        private String opType;

        private String data;

        private String before;

    }

    @Data
    public static class KafkaMsg{

        private KafkaMsgType type = KafkaMsgType.CANAL;

        private JsonMsgConvertConfig jsonMsgConvertConfig;

    }

    /**
     * 需要监听的库表, schema 与 tables 均支持正则表达式
     */
    @Data
    public static class ListenTable {

        private String schema;

        private List<String> tables = new ArrayList<>();

    }

    /**
     * 消息消费重试与死信配置
     */
    @Data
    public static class Ingest {

        /**
         * 单条消息最多处理次数, 包含首次处理
         */
        private int maxAttempts = 3;

        /**
         * 重试间隔毫秒数
         */
        private long backoffMillis = 200;

        /**
         * 死信 topic, 不配置时处理失败的批次不会被确认, 由 Kafka 重新投递
         */
        private String dlqTopic;

        /**
         * 死信生产者配置, 必须包含 bootstrap-servers
         */
        private Map<String, String> dlqProperties = new HashMap<>();

        public RetryPolicy retryPolicy() {
            return new RetryPolicy(maxAttempts, backoffMillis);
        }
    }
}
