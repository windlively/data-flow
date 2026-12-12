package ink.windlively.dataflow.core.connector;

import ink.windlively.dataflow.core.mq.MessageQueueInstance;
import ink.windlively.dataflow.core.mq.MqInstanceConfig;

/**
 * 消息队列连接器: 根据配置创建可发送消息的实例
 */
public interface MessageQueueConnector extends Connector {

    @Override
    default ConnectorKind kind() {
        return ConnectorKind.MQ;
    }

    MessageQueueInstance<?, ?> create(MqInstanceConfig config);
}
