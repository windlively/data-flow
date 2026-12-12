package ink.windlively.dataflow.core;

import ink.windlively.dataflow.core.mq.MqInstanceConfig;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

@ConfigurationProperties("data-flow")
@Data
public class DataFlowProperties {

    public static final String REDIS_KEY_PREFIX = "data-flow:";

    public static final String REDIS_INSTANCE_REGISTER_KEY = DataFlowProperties.REDIS_KEY_PREFIX + "monitor:instance";

    public static final String REDIS_ACTIVE_INSTANCE_KEY_PREFIX = DataFlowProperties.REDIS_KEY_PREFIX + "monitor:active-instance";

    private String defaultMqType = "kafka";

    private boolean enable;

    /**
     * 单个消息扇出到多条数据流时允许并行执行的最大分支数
     */
    private int maxConcurrency = 64;

    @NestedConfigurationProperty
    private MqInstanceConfig[] mqInstances;

    @NestedConfigurationProperty
    private HttpOptions httpOptions = new HttpOptions();

    @NestedConfigurationProperty
    private ExecutorOptions executor = new ExecutorOptions();

    @NestedConfigurationProperty
    private SecurityOptions security = new SecurityOptions();

    @NestedConfigurationProperty
    private ConfigCenterOptions configCenter = new ConfigCenterOptions();

    @Data
    public static class HttpOptions{

        private boolean enableFlowConfig = true;

        private boolean enableMonitor = true;

    }

    @Data
    public static class ExecutorOptions {

        private int coreSize = Math.max(4, Runtime.getRuntime().availableProcessors() * 2);

        private int maxSize = Math.max(8, Runtime.getRuntime().availableProcessors() * 4);

        private int queueCapacity = 2048;

        private int keepAliveSeconds = 60;

        private int monitorPoolSize = 2;

    }

    @Data
    public static class SecurityOptions {

        /**
         * 管理接口(X-API-Key)鉴权密钥, 为空时不启用
         */
        private String apiKey;

    }

    @Data
    public static class ConfigCenterOptions {

        /**
         * 每个flow保留的版本快照数量
         */
        private int versionHistoryLimit = 50;

        /**
         * 审计日志保留条数
         */
        private int auditLogLimit = 500;

    }

}
