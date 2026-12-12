package ink.windlively.dataflow.core.connector;

import org.springframework.lang.Nullable;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 线程安全的连接器目录。同类型重复注册时后注册的实现生效, 便于应用覆盖内置连接器。
 */
public class SimpleConnectorCatalog implements ConnectorCatalog {

    private final ConcurrentMap<String, Connector> connectors = new ConcurrentHashMap<>();

    private final CopyOnWriteArrayList<Connector> ordered = new CopyOnWriteArrayList<>();

    @Override
    public void register(Connector connector) {
        Connector previous = connectors.put(connector.type(), connector);
        if (previous == null) {
            ordered.add(connector);
        } else {
            ordered.replaceAll(item -> item.type().equals(connector.type()) ? connector : item);
        }
    }

    @Nullable
    @Override
    public Connector get(String type) {
        return connectors.get(type);
    }

    @Override
    public List<Connector> getAll() {
        return List.copyOf(ordered);
    }

    @Override
    public List<Connector> getByKind(ConnectorKind kind) {
        return ordered.stream().filter(connector -> connector.kind() == kind).toList();
    }
}
