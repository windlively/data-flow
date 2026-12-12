package ink.windlively.dataflow.monitor;

import ink.windlively.dataflow.core.flow.DataFlowManager;
import ink.windlively.dataflow.core.mq.MessageQueueContainer;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;

/**
 * 暴露引擎运行状态: 已加载的flow数量、MQ实例、数据源数量
 */
@Slf4j
public class FlowEngineHealthIndicator implements HealthIndicator {

    private final DataFlowManager dataFlowManager;

    private final MessageQueueContainer messageQueueContainer;

    private final DynamicDataSource dynamicDataSource;

    public FlowEngineHealthIndicator(DataFlowManager dataFlowManager,
                                     MessageQueueContainer messageQueueContainer,
                                     DynamicDataSource dynamicDataSource) {
        this.dataFlowManager = dataFlowManager;
        this.messageQueueContainer = messageQueueContainer;
        this.dynamicDataSource = dynamicDataSource;
    }

    @Override
    public Health health() {
        try {
            return Health.up()
                    .withDetail("flows", dataFlowManager.getFlow().size())
                    .withDetail("mqInstances", messageQueueContainer.getAll().size())
                    .withDetail("dataSources", dynamicDataSource == null ? 0 : dynamicDataSource.getIncludedDataSource().size())
                    .build();
        } catch (Exception ex) {
            log.warn("flow engine health check failed: {}", ex.getMessage());
            return Health.down(ex).build();
        }
    }

}
