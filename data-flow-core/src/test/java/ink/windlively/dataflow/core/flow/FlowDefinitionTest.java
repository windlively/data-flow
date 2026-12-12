package ink.windlively.dataflow.core.flow;

import ink.windlively.dataflow.util.ConfigValidationException;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowDefinitionTest {

    private Map<String, Object> validConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("_id", "flow-1");
        config.put("source", "mysql");
        config.put("schema", "demo");
        config.put("name", "order_flow");
        config.put("node_list", new ArrayList<>(List.of(
                new HashMap<>(Map.of(
                        "node_name", "first",
                        "skip_if_exception", true,
                        "resolve_order", List.of("filter", "convert")
                )),
                new HashMap<>(Map.of("node_name", "second"))
        )));
        return config;
    }

    @Test
    void parsesMetadataAndNodes() {
        FlowDefinition definition = FlowDefinition.from(validConfig());

        assertThat(definition.id()).isEqualTo("flow-1");
        assertThat(definition.source()).isEqualTo("mysql");
        assertThat(definition.schema()).isEqualTo("demo");
        assertThat(definition.name()).isEqualTo("order_flow");
        assertThat(definition.nodes()).hasSize(2);

        FlowNodeDefinition first = definition.nodes().get(0);
        assertThat(first.name()).isEqualTo("first");
        assertThat(first.skipIfException()).isTrue();
        assertThat(first.resolveOrder()).containsExactly("filter", "convert");

        FlowNodeDefinition second = definition.nodes().get(1);
        assertThat(second.skipIfException()).isFalse();
        assertThat(second.resolveOrder()).isEmpty();
    }

    @Test
    void rejectsMissingMetadataWithFieldPath() {
        Map<String, Object> config = validConfig();
        config.remove("name");

        assertThatThrownBy(() -> FlowDefinition.from(config))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("name");
    }

    @Test
    void rejectsMissingNodeName() {
        Map<String, Object> config = validConfig();
        config.put("node_list", List.of(Map.of("filter", "x")));

        assertThatThrownBy(() -> FlowDefinition.from(config))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("node_list[0].node_name");
    }

    @Test
    void rejectsNonListNodes() {
        Map<String, Object> config = validConfig();
        config.put("node_list", "not-a-list");

        assertThatThrownBy(() -> FlowDefinition.from(config))
                .isInstanceOf(ConfigValidationException.class)
                .hasMessageContaining("node_list");
    }
}
