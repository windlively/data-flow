package ink.windlively.dataflow.core.flow;

import ink.windlively.dataflow.util.ConfigValidationException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 类型化的 flow 定义。HTTP 与存储仍使用 Map, 引擎消费此模型, 避免运行时强转散落各处。
 */
public record FlowDefinition(String id,
                             String source,
                             String schema,
                             String name,
                             List<FlowNodeDefinition> nodes) {

    public FlowDefinition {
        id = required(id, "_id");
        source = required(source, "source");
        schema = required(schema, "schema");
        name = required(name, "name");
        nodes = List.copyOf(nodes);
    }

    @SuppressWarnings("unchecked")
    public static FlowDefinition from(Map<String, Object> config) {
        String id = text(config, "_id");
        String source = text(config, "source");
        String schema = text(config, "schema");
        String name = text(config, "name");
        Object rawNodes = config.get("node_list");
        if (!(rawNodes instanceof List<?> list)) {
            throw invalid("node_list", "必须是节点列表");
        }
        List<FlowNodeDefinition> nodes = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (!(item instanceof Map<?, ?> node)) {
                throw invalid("node_list[" + i + "]", "必须是对象");
            }
            Object nodeName = node.get("node_name");
            if (!(nodeName instanceof String text) || text.isBlank()) {
                throw invalid("node_list[" + i + "].node_name", "节点名称不能为空");
            }
            nodes.add(FlowNodeDefinition.from((Map<String, Object>) node, text));
        }
        return new FlowDefinition(id, source, schema, name, nodes);
    }

    private static String text(Map<String, Object> config, String key) {
        Object value = config.get(key);
        if (!(value instanceof String text)) {
            throw invalid(key, "必须是非空字符串");
        }
        return required(text, key);
    }

    private static String required(String value, String key) {
        if (value == null || value.isBlank()) {
            throw invalid(key, "不能为空");
        }
        return value;
    }

    private static ConfigValidationException invalid(String path, String message) {
        return new ConfigValidationException(Map.of(path, message));
    }
}
