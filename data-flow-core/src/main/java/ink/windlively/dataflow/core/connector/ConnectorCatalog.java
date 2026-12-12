package ink.windlively.dataflow.core.connector;

import org.springframework.lang.Nullable;

import java.util.List;

public interface ConnectorCatalog {

    void register(Connector connector);

    @Nullable
    Connector get(String type);

    List<Connector> getAll();

    List<Connector> getByKind(ConnectorKind kind);

    default <T extends Connector> T require(String type, Class<T> expected) {
        Connector connector = get(type);
        if (connector == null) {
            throw new IllegalArgumentException("unknown connector type: " + type);
        }
        if (!expected.isInstance(connector)) {
            throw new IllegalArgumentException(String.format(
                    "connector '%s' is %s, not %s",
                    type, connector.getClass().getSimpleName(), expected.getSimpleName()));
        }
        return expected.cast(connector);
    }
}
