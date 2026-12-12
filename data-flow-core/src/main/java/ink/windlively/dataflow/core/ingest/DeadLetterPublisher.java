package ink.windlively.dataflow.core.ingest;

/**
 * 死信发布端口: 消息重试耗尽后写出原始载荷与失败原因
 */
public interface DeadLetterPublisher {

    void publish(byte[] key, byte[] payload, Throwable cause) throws Exception;
}
