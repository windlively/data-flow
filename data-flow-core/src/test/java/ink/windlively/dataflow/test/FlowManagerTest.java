package ink.windlively.dataflow.test;

import ink.windlively.dataflow.core.flow.ConfigurableDataFlowManager;
import ink.windlively.dataflow.util.ConfigValidationException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;

class FlowManagerTest {
    private static Map<String, Object> flow(String id, String table) {
        return Map.of("_id", id, "source", "s", "schema", "db", "name", table, "node_list", List.of());
    }

    private static class Manager extends ConfigurableDataFlowManager {
        List<Map<String, Object>> configs = List.of(flow("one", "old"), flow("two", "old"));

        Manager() {
            ReflectionTestUtils.setField(this, "configRegularFile", new ClassPathResource("config-regular/flow_config_regular.json"));
            ReflectionTestUtils.setField(this, "regularTemplateFile", new ClassPathResource("config-regular/regular_template.json"));
            init();
        }

        @Override
        public List<Map<String, Object>> getFlowConfig() {
            return configs;
        }

        @Override
        public Map<String, Object> getFlowConfig(String id) {
            return configs.stream().filter(c -> id.equals(c.get("_id"))).findFirst().orElse(null);
        }

        @Override
        public List<Map<String, Object>> getFlowConfig(String source, String schema, String name) {
            return configs.stream().filter(c -> name.equals(c.get("name"))).toList();
        }

        @Override public int addFlowConfig(List<Map<String, Object>> configs) { throw new UnsupportedOperationException(); }
        @Override public int addFlowConfig(Map<String, Object> config) { throw new UnsupportedOperationException(); }
        @Override public int updateFlowConfig(String flowName, Map<String, Object> update) { throw new UnsupportedOperationException(); }
        @Override public int deleteFlowConfig(String source, String schema, String name) { throw new UnsupportedOperationException(); }
        @Override public int deleteFlowConfig(String flowName) { throw new UnsupportedOperationException(); }
        @Override public int addNodeConfig(String flowName, Map<String, Object> nodeConfig) { throw new UnsupportedOperationException(); }
        @Override public int updateNodeConfig(String flowName, String nodeName, Map<String, Object> update) { throw new UnsupportedOperationException(); }
        @Override public int deleteNodeConfig(String flowName, String nodeName) { throw new UnsupportedOperationException(); }
    }

    @Test
    void invalidReloadPreservesBothIndexes() {
        var manager = new Manager();
        var original = manager.getFlow("s", "db", "old");
        manager.configs = List.of(flow("one", "new_table"), Map.of("_id", "broken"));
        assertThatThrownBy(() -> manager.reload()).isInstanceOf(ConfigValidationException.class);
        assertThat(manager.getFlow("s", "db", "old")).isSameAs(original);
        assertThat(manager.getFlow("one")).isSameAs(original.getFirst());
        assertThat(manager.getFlow("s", "db", "new_table")).isEmpty();
    }

    @Test
    void partialReloadHandlesMovesDeletesAndPreviouslyReturnedLists() {
        var manager = new Manager();
        var original = manager.getFlow("s", "db", "old");
        manager.configs = List.of(flow("one", "new_table"));
        manager.reload("one");
        assertThat(manager.getFlow("s", "db", "old")).containsExactly(manager.getFlow("two"));
        assertThat(manager.getFlow("s", "db", "new_table")).containsExactly(manager.getFlow("one"));
        manager.reload("s", "db", "old");
        assertThat(manager.getFlow("two")).isNull();
        manager.configs = List.of();
        manager.reload("one");
        assertThat(manager.getFlow()).isEmpty();
        assertThat(original).hasSize(2);
        assertThatThrownBy(original::clear).isInstanceOf(UnsupportedOperationException.class);
    }
}
