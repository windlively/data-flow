package ink.windlively.dataflow.core.connector;

/**
 * 可插拔连接器, 应用可通过声明 {@link Connector} Bean 扩展
 */
public interface Connector {

    /** 与配置中的 type 字段一致, 如 kafka、rocket */
    String type();

    ConnectorKind kind();

    default String description() {
        return "";
    }
}
