package ink.windlively.dataflow.core.flow;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 类型化的节点定义: 引擎只读取名称、异常跳过开关、解析顺序与各解析器配置
 */
public record FlowNodeDefinition(String name,
                                 boolean skipIfException,
                                 List<String> resolveOrder,
                                 Map<String, Object> config) {

    public FlowNodeDefinition {
        Objects.requireNonNull(name, "node name is null");
        resolveOrder = List.copyOf(resolveOrder);
        config = immutable(config);
    }

    public static FlowNodeDefinition from(Map<String, Object> config, String name) {
        Objects.requireNonNull(config, "node config is null");
        Objects.requireNonNull(name, "node name is null");
        boolean skipIfException = Boolean.TRUE.equals(config.get("skip_if_exception"));
        List<String> resolveOrder = config.get("resolve_order") instanceof List<?> order
                ? order.stream().map(String::valueOf).toList()
                : List.of();
        return new FlowNodeDefinition(name, skipIfException, resolveOrder, immutable(config));
    }

    public Object resolverConfig(String resolverName) {
        return config.get(resolverName);
    }

    private static Map<String, Object> immutable(Map<String, Object> config) {
        return java.util.Collections.unmodifiableMap(new LinkedHashMap<>(config));
    }
}
