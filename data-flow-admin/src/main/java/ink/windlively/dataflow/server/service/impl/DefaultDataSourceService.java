package ink.windlively.dataflow.server.service.impl;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import ink.windlively.dataflow.core.mq.KafkaInstance;
import ink.windlively.dataflow.core.mq.MessageQueueContainer;
import ink.windlively.dataflow.core.mq.MessageQueueInstance;
import ink.windlively.dataflow.core.mq.RocketInstance;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.redis.RedisInstanceContainer;
import ink.windlively.dataflow.server.audit.AuditLogService;
import ink.windlively.dataflow.server.entity.DataSourceDefinition;
import ink.windlively.dataflow.server.service.DataSourceService;
import ink.windlively.dataflow.server.tunnel.SshTunnel;
import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.admin.AdminClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.lang.Nullable;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * 数据源连接管理默认实现: 定义保存在 Redis, 保存后注册到对应运行时容器
 */
@Slf4j
public class DefaultDataSourceService implements DataSourceService {

    private static final String STORE_KEY = "data-flow:datasources";

    private static final String DEFAULT_REDIS_NAME = "default";

    private static final String MASK = "******";

    private static final Set<String> TYPES = Set.of("mysql", "redis", "kafka", "rocket");

    private static final Pattern NAME_PATTERN = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");

    private final RedisTemplate<String, String> redisTemplate;

    private final RedisInstanceContainer redisInstances;

    private final MessageQueueContainer messageQueueContainer;

    private final ObjectProvider<DynamicDataSource> dynamicDataSource;

    private final ObjectProvider<AuditLogService> auditLogService;

    /** 已接入运行时的连接类型, 仅保存在当前实例内 */
    private final Map<String, String> appliedTypes = new ConcurrentHashMap<>();

    private final Map<String, String> applyErrors = new ConcurrentHashMap<>();

    /** 运行时连接依赖的 SSH 隧道, 与连接同生命周期 */
    private final Map<String, SshTunnel> tunnels = new ConcurrentHashMap<>();

    public DefaultDataSourceService(RedisTemplate<String, String> redisTemplate,
                                    RedisInstanceContainer redisInstances,
                                    MessageQueueContainer messageQueueContainer,
                                    ObjectProvider<DynamicDataSource> dynamicDataSource,
                                    ObjectProvider<AuditLogService> auditLogService) {
        this.redisTemplate = redisTemplate;
        this.redisInstances = redisInstances;
        this.messageQueueContainer = messageQueueContainer;
        this.dynamicDataSource = dynamicDataSource;
        this.auditLogService = auditLogService;
    }

    @Override
    public Map<String, Object> list() {
        Map<String, DataSourceDefinition> stored = stored();
        Set<String> managedNames = stored.keySet();

        List<Map<String, Object>> managed = new ArrayList<>();
        stored.values().stream()
                .sorted(Comparator.comparing(DataSourceDefinition::getName))
                .forEach(def -> {
                    Map<String, Object> item = baseItem(def);
                    item.put("properties", maskedProperties(def.getProperties()));
                    item.put("applied", appliedTypes.containsKey(def.getName()));
                    item.put("error", applyErrors.get(def.getName()));
                    managed.add(item);
                });

        List<Map<String, Object>> builtIn = new ArrayList<>();
        DynamicDataSource source = dynamicDataSource.getIfAvailable();
        if (source != null) {
            source.getIncludedDataSource().forEach((name, dataSource) -> {
                if (!managedNames.contains(String.valueOf(name))) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("name", String.valueOf(name));
                    item.put("type", "jdbc");
                    item.put("description", "配置文件中的 JDBC 数据源");
                    item.put("builtIn", true);
                    item.put("applied", true);
                    builtIn.add(item);
                }
            });
        }
        for (MessageQueueInstance<?, ?> instance : messageQueueContainer.getAll()) {
            if (managedNames.contains(instance.getName())) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", instance.getName());
            item.put("type", instance.getType());
            item.put("description", "配置文件中的消息队列实例");
            item.put("builtIn", true);
            item.put("applied", true);
            builtIn.add(item);
        }
        if (!managedNames.contains(DEFAULT_REDIS_NAME)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", DEFAULT_REDIS_NAME);
            item.put("type", "redis");
            item.put("description", "全局 Redis, export_to_redis 默认使用");
            item.put("builtIn", true);
            item.put("applied", true);
            builtIn.add(item);
        }
        builtIn.sort(Comparator.comparing((Map<String, Object> item) -> String.valueOf(item.get("type")))
                .thenComparing(item -> String.valueOf(item.get("name"))));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("managed", managed);
        result.put("builtIn", builtIn);
        return result;
    }

    @Override
    public DataSourceDefinition get(String name) {
        DataSourceDefinition definition = stored().get(name);
        if (definition == null) {
            throw new IllegalArgumentException("数据源不存在: " + name);
        }
        return masked(definition);
    }

    @Override
    public Map<String, Object> save(DataSourceDefinition definition, boolean create) {
        DataSourceDefinition normalized = normalize(withStoredSecrets(definition), create);
        String name = normalized.getName();
        String previousType = appliedTypes.get(name);
        normalized.setUpdatedAt(System.currentTimeMillis());
        persist(normalized);

        boolean applied = false;
        String message;
        if (!normalized.isEnabled()) {
            closeRuntime(name, previousType != null ? previousType : normalized.getType());
            appliedTypes.remove(name);
            applyErrors.remove(name);
            message = "已保存 · 连接未启用";
        } else {
            ApplyResult result = apply(normalized);
            applied = result.ok();
            if (applied) {
                message = "已保存并接入运行时";
                if (previousType != null && !previousType.equals(normalized.getType())) {
                    closeRuntime(name, previousType);
                }
            } else {
                message = "已保存, 但接入运行时失败: " + result.message();
            }
        }
        audit(create ? "CREATE" : "UPDATE", name, normalized.getType());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("definition", masked(normalized));
        response.put("applied", applied);
        response.put("message", message);
        return response;
    }

    @Override
    public int delete(String name) {
        DataSourceDefinition definition = stored().get(name);
        if (definition == null) return 0;
        redisTemplate.opsForHash().delete(STORE_KEY, name);
        String type = appliedTypes.getOrDefault(name, definition.getType());
        closeRuntime(name, type);
        appliedTypes.remove(name);
        applyErrors.remove(name);
        audit("DELETE", name, definition.getType());
        return 1;
    }

    @Override
    public Map<String, Object> test(DataSourceDefinition definition) {
        DataSourceDefinition normalized = normalizeDraft(withStoredSecrets(definition));
        long start = System.currentTimeMillis();
        String message = "连接成功";
        boolean ok = true;
        try {
            testConnection(normalized);
        } catch (Exception ex) {
            ok = false;
            message = rootMessage(ex);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", ok);
        result.put("latencyMs", System.currentTimeMillis() - start);
        result.put("message", message);
        return result;
    }

    @Override
    public Map<String, Object> testSaved(String name) {
        return test(get(name));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void restoreRuntime() {
        try {
            for (DataSourceDefinition definition : stored().values()) {
                if (!definition.isEnabled()) continue;
                ApplyResult result = apply(definition);
                if (!result.ok()) {
                    log.warn("restore data source [{}] failed: {}", definition.getName(), result.message());
                }
            }
        } catch (Exception ex) {
            log.warn("restore managed data sources failed: {}", ex.getMessage());
        }
    }

    private void testConnection(DataSourceDefinition definition) throws Exception {
        SshTunnel tunnel = openTunnel(definition);
        try {
            testDirect(definition, tunnel);
        } finally {
            closeTunnel(tunnel);
        }
    }

    private void testDirect(DataSourceDefinition definition, @Nullable SshTunnel tunnel) throws Exception {
        switch (definition.getType()) {
            case "mysql" -> {
                try (HikariDataSource ignored = newMysqlPool(definition, tunnel)) {
                    // 构造连接池时已完成初始连接校验
                }
            }
            case "redis" -> {
                LettuceConnectionFactory factory = newRedisFactory(definition, tunnel);
                try {
                    ping(redisTemplate(factory));
                } finally {
                    factory.destroy();
                }
            }
            case "kafka" -> testKafka(definition, tunnel);
            case "rocket" -> {
                RocketInstance instance = new RocketInstance(definition.getName(),
                        required(definition.getProperties(), "group_id", "Group ID"),
                        nameServ(definition, tunnel));
                closeMq(instance);
            }
            default -> throw new IllegalArgumentException("unknown datasource type: " + definition.getType());
        }
    }

    private ApplyResult apply(DataSourceDefinition definition) {
        try {
            switch (definition.getType()) {
                case "mysql" -> applyMysql(definition);
                case "redis" -> applyRedis(definition);
                case "kafka" -> applyKafka(definition);
                case "rocket" -> applyRocket(definition);
                default -> throw new IllegalArgumentException("unknown datasource type: " + definition.getType());
            }
            appliedTypes.put(definition.getName(), definition.getType());
            applyErrors.remove(definition.getName());
            return new ApplyResult(true, "ok");
        } catch (Exception ex) {
            String message = rootMessage(ex);
            applyErrors.put(definition.getName(), message);
            log.warn("apply data source [{}] failed: {}", definition.getName(), message);
            return new ApplyResult(false, message);
        }
    }

    private void applyMysql(DataSourceDefinition definition) throws Exception {
        DynamicDataSource dynamic = dynamicDataSource.getIfAvailable();
        if (dynamic == null) {
            throw new IllegalStateException("多数据源未启用, 无法注册 JDBC 数据源");
        }
        SshTunnel tunnel = openTunnel(definition);
        HikariDataSource pool = null;
        try {
            pool = newMysqlPool(definition, tunnel);
            try (Connection connection = pool.getConnection()) {
                if (!connection.isValid(3)) {
                    throw new IllegalStateException("数据库连接校验失败");
                }
            }
        } catch (Exception ex) {
            if (pool != null) pool.close();
            closeTunnel(tunnel);
            throw ex;
        }
        closeDataSource(dynamic.getIncludedDataSource().put(definition.getName(), pool));
        closeTunnel(setTunnel(definition.getName(), tunnel));
    }

    private void applyKafka(DataSourceDefinition definition) throws Exception {
        SshTunnel tunnel = openTunnel(definition);
        try {
            testKafka(definition, tunnel);
            KafkaInstance instance = new KafkaInstance(kafkaProperties(definition, tunnel), definition.getName());
            replaceMq(instance, definition.getName());
        } catch (Exception ex) {
            closeTunnel(tunnel);
            if (messageQueueContainer.getByName(definition.getName()) == null) {
                closeTunnel(setTunnel(definition.getName(), null));
                appliedTypes.remove(definition.getName());
            }
            throw ex;
        }
        closeTunnel(setTunnel(definition.getName(), tunnel));
    }

    private void applyRocket(DataSourceDefinition definition) throws Exception {
        SshTunnel tunnel = openTunnel(definition);
        try {
            RocketInstance instance = new RocketInstance(definition.getName(),
                    required(definition.getProperties(), "group_id", "Group ID"),
                    nameServ(definition, tunnel));
            replaceMq(instance, definition.getName());
        } catch (Exception ex) {
            closeTunnel(tunnel);
            if (messageQueueContainer.getByName(definition.getName()) == null) {
                closeTunnel(setTunnel(definition.getName(), null));
                appliedTypes.remove(definition.getName());
            }
            throw ex;
        }
        closeTunnel(setTunnel(definition.getName(), tunnel));
    }

    private void applyRedis(DataSourceDefinition definition) throws Exception {
        SshTunnel tunnel = openTunnel(definition);
        LettuceConnectionFactory factory = null;
        RedisTemplate<String, String> template;
        try {
            factory = newRedisFactory(definition, tunnel);
            template = redisTemplate(factory);
            ping(template);
        } catch (Exception ex) {
            if (factory != null) factory.destroy();
            closeTunnel(tunnel);
            throw ex;
        }
        closeRedisTemplate(redisInstances.put(definition.getName(), template));
        closeTunnel(setTunnel(definition.getName(), tunnel));
    }

    private void replaceMq(MessageQueueInstance<?, ?> instance, String name) {
        MessageQueueInstance<?, ?> old = messageQueueContainer.getByName(name);
        if (old != null) {
            messageQueueContainer.remove(current -> current == old);
        }
        try {
            messageQueueContainer.add(instance);
        } catch (RuntimeException ex) {
            closeMq(instance);
            throw ex;
        }
        closeMq(old);
    }

    private void closeRuntime(String name, @Nullable String type) {
        if (type != null) {
            switch (type) {
                case "mysql" -> {
                    DynamicDataSource dynamic = dynamicDataSource.getIfAvailable();
                    if (dynamic != null) closeDataSource(dynamic.getIncludedDataSource().remove(name));
                }
                case "kafka", "rocket" -> {
                    MessageQueueInstance<?, ?> instance = messageQueueContainer.getByName(name);
                    if (instance != null) {
                        messageQueueContainer.remove(current -> current == instance);
                        closeMq(instance);
                    }
                }
                case "redis" -> closeRedisTemplate(redisInstances.remove(name));
                default -> log.warn("unknown datasource type on close: {}", type);
            }
        }
        closeTunnel(tunnels.remove(name));
    }

    private HikariDataSource newMysqlPool(DataSourceDefinition definition, @Nullable SshTunnel tunnel) {
        Map<String, String> properties = definition.getProperties();
        HikariConfig config = new HikariConfig();
        config.setPoolName("data-flow-" + definition.getName());
        config.setDriverClassName(properties.getOrDefault("driver_class", "com.mysql.cj.jdbc.Driver"));
        config.setJdbcUrl(mysqlUrl(definition, tunnel));
        config.setUsername(required(properties, "username", "用户名"));
        config.setPassword(properties.getOrDefault("password", ""));
        config.setMaximumPoolSize(8);
        config.setMinimumIdle(1);
        config.setConnectionTimeout(4000);
        config.setValidationTimeout(3000);
        config.setInitializationFailTimeout(1);
        return new HikariDataSource(config);
    }

    private String mysqlUrl(DataSourceDefinition definition, @Nullable SshTunnel tunnel) {
        Map<String, String> properties = definition.getProperties();
        String host = required(properties, "host", "主机");
        int port = port(properties, 3306);
        if (tunnel != null) {
            host = tunnel.localHost();
            port = tunnel.localPort();
        }
        String database = required(properties, "database", "数据库");
        StringBuilder url = new StringBuilder("jdbc:mysql://").append(host).append(':').append(port).append('/')
                .append(database)
                .append("?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai")
                .append("&useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=4000");
        String extra = trim(properties.get("params"));
        if (extra != null && !extra.isBlank()) {
            url.append('&').append(extra.replaceFirst("^[?&]", ""));
        }
        return url.toString();
    }

    private void testKafka(DataSourceDefinition definition, @Nullable SshTunnel tunnel) throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", kafkaBootstrap(definition, tunnel));
        config.put("request.timeout.ms", "5000");
        config.put("default.api.timeout.ms", "5000");
        try (AdminClient admin = AdminClient.create(config)) {
            admin.describeCluster().clusterId().get(8, TimeUnit.SECONDS);
        }
    }

    private java.util.Properties kafkaProperties(DataSourceDefinition definition, @Nullable SshTunnel tunnel) {
        java.util.Properties properties = new java.util.Properties();
        properties.setProperty("bootstrap.servers", kafkaBootstrap(definition, tunnel));
        properties.setProperty("key.serializer", "org.apache.kafka.common.serialization.StringSerializer");
        properties.setProperty("value.serializer", "org.apache.kafka.common.serialization.StringSerializer");
        properties.setProperty("client.id", "data-flow-" + definition.getName());
        return properties;
    }

    private String kafkaBootstrap(DataSourceDefinition definition, @Nullable SshTunnel tunnel) {
        String servers = required(definition.getProperties(), "bootstrap_servers", "Bootstrap Servers");
        return tunnel == null ? servers : tunnel.localHost() + ':' + tunnel.localPort();
    }

    private String nameServ(DataSourceDefinition definition, @Nullable SshTunnel tunnel) {
        String nameServ = required(definition.getProperties(), "name_serv", "Name Server");
        return tunnel == null ? nameServ : tunnel.localHost() + ':' + tunnel.localPort();
    }

    @Nullable
    private SshTunnel openTunnel(DataSourceDefinition definition) throws Exception {
        if (!hasSsh(definition)) return null;
        String[] target = sshTarget(definition);
        return SshTunnel.open(definition, target[0], Integer.parseInt(target[1]));
    }

    /** SSH 隧道转发到目标连接本身, Kafka/RocketMQ 仅支持单个地址 */
    private String[] sshTarget(DataSourceDefinition definition) {
        Map<String, String> properties = definition.getProperties();
        return switch (definition.getType()) {
            case "mysql" -> new String[]{
                    required(properties, "host", "主机"), String.valueOf(port(properties, 3306))};
            case "redis" -> new String[]{
                    required(properties, "host", "主机"), String.valueOf(port(properties, 6379))};
            case "kafka" -> singleEndpoint(required(properties, "bootstrap_servers", "Bootstrap Servers"),
                    9092, "Kafka Bootstrap 地址");
            case "rocket" -> singleEndpoint(required(properties, "name_serv", "Name Server"),
                    9876, "RocketMQ Name Server 地址");
            default -> throw new IllegalArgumentException("不支持的数据源类型: " + definition.getType());
        };
    }

    private String[] singleEndpoint(String raw, int defaultPort, String label) {
        String value = raw.trim();
        if (value.contains(",")) {
            throw new IllegalArgumentException("SSH 隧道仅支持单个" + label + "，请只保留一个地址");
        }
        String host;
        int port = defaultPort;
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            if (end < 0) throw new IllegalArgumentException("无法解析" + label);
            host = value.substring(1, end);
            if (value.length() > end + 1 && value.charAt(end + 1) == ':') {
                port = endpointPort(value.substring(end + 2), label);
            }
        } else {
            int separator = value.lastIndexOf(':');
            if (separator > 0 && value.indexOf(':') == separator) {
                host = value.substring(0, separator);
                port = endpointPort(value.substring(separator + 1), label);
            } else {
                host = value;
            }
        }
        if (host.isBlank()) throw new IllegalArgumentException("无法解析" + label);
        return new String[]{host, String.valueOf(port)};
    }

    private int endpointPort(String value, String label) {
        try {
            int port = Integer.parseInt(value.trim());
            if (port < 1 || port > 65535) throw new IllegalArgumentException("端口必须在 1-65535 之间");
            return port;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(label + "端口必须为数字");
        }
    }

    @Nullable
    private SshTunnel setTunnel(String name, @Nullable SshTunnel tunnel) {
        if (tunnel == null) return tunnels.remove(name);
        return tunnels.put(name, tunnel);
    }

    private boolean hasSsh(DataSourceDefinition definition) {
        return definition.getSshHost() != null && !definition.getSshHost().isBlank();
    }

    private LettuceConnectionFactory newRedisFactory(DataSourceDefinition definition, @Nullable SshTunnel tunnel) {
        Map<String, String> properties = definition.getProperties();
        String host = required(properties, "host", "主机");
        int port = port(properties, 6379);
        if (tunnel != null) {
            host = tunnel.localHost();
            port = tunnel.localPort();
        }
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
        String password = trim(properties.get("password"));
        if (password != null && !password.isBlank()) {
            config.setPassword(RedisPassword.of(password));
        }
        config.setDatabase(number(properties, "database_index", 0, "数据库索引"));
        LettuceConnectionFactory factory = new LettuceConnectionFactory(config);
        factory.setTimeout(4000L);
        factory.afterPropertiesSet();
        return factory;
    }

    private RedisTemplate<String, String> redisTemplate(LettuceConnectionFactory factory) {
        RedisTemplate<String, String> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);
        StringRedisSerializer serializer = new StringRedisSerializer();
        template.setKeySerializer(serializer);
        template.setValueSerializer(serializer);
        template.setHashKeySerializer(serializer);
        template.setHashValueSerializer(serializer);
        template.afterPropertiesSet();
        return template;
    }

    private void ping(RedisTemplate<String, String> template) {
        template.execute((RedisCallback<Object>) connection -> {
            connection.ping();
            return null;
        });
    }

    private DataSourceDefinition normalize(DataSourceDefinition input, boolean create) {
        DataSourceDefinition definition = normalizeDraft(input);
        Map<String, DataSourceDefinition> stored = stored();
        if (create) {
            if (stored.containsKey(definition.getName())) {
                throw new IllegalArgumentException("数据源已存在: " + definition.getName());
            }
            if (builtInNames().contains(definition.getName())) {
                throw new IllegalArgumentException("名称已被配置文件中的连接占用: " + definition.getName());
            }
        } else if (!stored.containsKey(definition.getName())) {
            throw new IllegalArgumentException("数据源不存在: " + definition.getName());
        }
        return definition;
    }

    private DataSourceDefinition normalizeDraft(DataSourceDefinition input) {
        if (input == null) {
            throw new IllegalArgumentException("数据源定义不能为空");
        }
        String name = trim(input.getName());
        if (name == null || !NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException("名称只能包含字母、数字、下划线、中划线和点, 长度 1-64");
        }
        if ("master".equals(name)) {
            throw new IllegalArgumentException("master 为内置数据源名称, 不可占用");
        }
        String type = trim(input.getType());
        type = type == null ? null : type.toLowerCase();
        if (type == null || !TYPES.contains(type)) {
            throw new IllegalArgumentException("不支持的数据源类型: " + input.getType());
        }
        Map<String, String> properties = new LinkedHashMap<>();
        if (input.getProperties() != null) {
            input.getProperties().forEach((key, value) -> {
                String field = trim(key);
                if (field != null && !field.isEmpty()) properties.put(field, trim(value));
            });
        }
        validateProperties(type, properties);

        DataSourceDefinition definition = new DataSourceDefinition();
        definition.setName(name);
        definition.setType(type);
        definition.setDescription(trim(input.getDescription()));
        definition.setEnabled(input.isEnabled());
        definition.setProperties(properties);
        normalizeSsh(definition, input);
        return definition;
    }

    private void normalizeSsh(DataSourceDefinition definition, DataSourceDefinition input) {
        String host = trim(input.getSshHost());
        if (host == null || host.isBlank()) return;

        definition.setSshHost(host);
        String portValue = trim(input.getSshPort());
        int sshPort = 22;
        if (portValue != null && !portValue.isBlank()) {
            try {
                sshPort = Integer.parseInt(portValue);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("SSH 端口必须为数字");
            }
            if (sshPort < 1 || sshPort > 65535) {
                throw new IllegalArgumentException("SSH 端口必须在 1-65535 之间");
            }
        }
        definition.setSshPort(String.valueOf(sshPort));

        String username = trim(input.getSshUsername());
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("SSH 用户名不能为空");
        }
        definition.setSshUsername(username);

        String auth = trim(input.getSshAuth());
        auth = auth == null || auth.isBlank() ? "key" : auth.toLowerCase(Locale.ROOT);
        if (!"key".equals(auth) && !"password".equals(auth)) {
            throw new IllegalArgumentException("SSH 认证方式仅支持 key 或 password");
        }
        definition.setSshAuth(auth);

        if ("password".equals(auth)) {
            String password = trim(input.getSshPassword());
            if (password == null || password.isBlank()) {
                throw new IllegalArgumentException("SSH 密码不能为空");
            }
            definition.setSshPassword(password);
        } else {
            String privateKey = trim(input.getSshPrivateKey());
            if (privateKey == null || privateKey.isBlank()) {
                throw new IllegalArgumentException("SSH 私钥不能为空");
            }
            definition.setSshPrivateKey(privateKey.replace("\r\n", "\n"));
            definition.setSshPassphrase(trim(input.getSshPassphrase()));
        }
    }

    private void validateProperties(String type, Map<String, String> properties) {
        switch (type) {
            case "mysql" -> {
                required(properties, "host", "主机");
                port(properties, 3306);
                required(properties, "database", "数据库");
                required(properties, "username", "用户名");
            }
            case "redis" -> {
                required(properties, "host", "主机");
                port(properties, 6379);
                number(properties, "database_index", 0, "数据库索引");
            }
            case "kafka" -> required(properties, "bootstrap_servers", "Bootstrap Servers");
            case "rocket" -> {
                required(properties, "name_serv", "Name Server");
                required(properties, "group_id", "Group ID");
            }
            default -> throw new IllegalArgumentException("不支持的数据源类型: " + type);
        }
    }

    private Set<String> builtInNames() {
        Set<String> names = new HashSet<>();
        DynamicDataSource source = dynamicDataSource.getIfAvailable();
        if (source != null) {
            source.getIncludedDataSource().keySet().forEach(name -> names.add(String.valueOf(name)));
        }
        messageQueueContainer.getAll().forEach(instance -> names.add(instance.getName()));
        names.add(DEFAULT_REDIS_NAME);
        return names;
    }

    private Map<String, DataSourceDefinition> stored() {
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(STORE_KEY);
        List<DataSourceDefinition> definitions = new ArrayList<>();
        entries.values().forEach(value -> {
            try {
                DataSourceDefinition definition =
                        GeneralTools.GSON().fromJson(String.valueOf(value), DataSourceDefinition.class);
                if (definition != null && definition.getName() != null) definitions.add(definition);
            } catch (Exception ex) {
                log.warn("skip invalid datasource definition: {}", ex.getMessage());
            }
        });
        definitions.sort(Comparator.comparing(DataSourceDefinition::getName));
        Map<String, DataSourceDefinition> result = new LinkedHashMap<>();
        definitions.forEach(definition -> result.put(definition.getName(), definition));
        return result;
    }

    private void persist(DataSourceDefinition definition) {
        redisTemplate.opsForHash().put(STORE_KEY, definition.getName(),
                GeneralTools.GSON().toJson(definition));
    }

    private Map<String, Object> baseItem(DataSourceDefinition definition) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", definition.getName());
        item.put("type", definition.getType());
        item.put("description", definition.getDescription());
        item.put("updatedAt", definition.getUpdatedAt());
        item.put("builtIn", false);
        item.put("enabled", definition.isEnabled());
        item.put("ssh", hasSsh(definition));
        item.put("sshHost", definition.getSshHost());
        item.put("sshUsername", definition.getSshUsername());
        return item;
    }

    private DataSourceDefinition masked(DataSourceDefinition definition) {
        DataSourceDefinition copy = new DataSourceDefinition();
        copy.setName(definition.getName());
        copy.setType(definition.getType());
        copy.setDescription(definition.getDescription());
        copy.setEnabled(definition.isEnabled());
        copy.setUpdatedAt(definition.getUpdatedAt());
        copy.setProperties(maskedProperties(definition.getProperties()));
        copy.setSshHost(definition.getSshHost());
        copy.setSshPort(definition.getSshPort());
        copy.setSshUsername(definition.getSshUsername());
        copy.setSshAuth(definition.getSshAuth());
        copy.setSshPassword(mask(definition.getSshPassword()));
        copy.setSshPrivateKey(mask(definition.getSshPrivateKey()));
        copy.setSshPassphrase(mask(definition.getSshPassphrase()));
        return copy;
    }

    private String mask(String value) {
        return value != null && !value.isEmpty() ? MASK : value;
    }

    private Map<String, String> maskedProperties(Map<String, String> properties) {
        Map<String, String> copy = new LinkedHashMap<>();
        if (properties != null) {
            properties.forEach((key, value) -> copy.put(key,
                    "password".equals(key) && value != null && !value.isEmpty() ? MASK : value));
        }
        return copy;
    }

    /** 编辑时密码/私钥留空或保持掩码, 沿用已保存的凭据 */
    private DataSourceDefinition withStoredSecrets(DataSourceDefinition input) {
        if (input == null) return null;
        Map<String, String> properties = input.getProperties();
        boolean maskedPassword = properties != null && MASK.equals(properties.get("password"));
        boolean maskedSsh = MASK.equals(input.getSshPassword()) || MASK.equals(input.getSshPrivateKey())
                || MASK.equals(input.getSshPassphrase());
        if (!maskedPassword && !maskedSsh) return input;

        DataSourceDefinition stored = stored().get(trim(input.getName()));
        if (stored == null) return input;
        if (maskedPassword && stored.getProperties() != null) {
            properties.put("password", stored.getProperties().get("password"));
        }
        if (MASK.equals(input.getSshPassword())) {
            input.setSshPassword(stored.getSshPassword());
        }
        if (MASK.equals(input.getSshPrivateKey())) {
            input.setSshPrivateKey(stored.getSshPrivateKey());
        }
        if (MASK.equals(input.getSshPassphrase())) {
            input.setSshPassphrase(stored.getSshPassphrase());
        }
        return input;
    }

    private String required(Map<String, String> properties, String key, String label) {
        String value = trim(properties.get(key));
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(label + "不能为空");
        }
        return value;
    }

    private int port(Map<String, String> properties, int fallback) {
        String value = trim(properties.get("port"));
        if (value == null || value.isBlank()) return fallback;
        try {
            int port = Integer.parseInt(value);
            if (port < 1 || port > 65535) throw new IllegalArgumentException("端口必须在 1-65535 之间");
            return port;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("端口必须为数字");
        }
    }

    private int number(Map<String, String> properties, String key, int fallback, String label) {
        String value = trim(properties.get(key));
        if (value == null || value.isBlank()) return fallback;
        try {
            int number = Integer.parseInt(value);
            if (number < 0) throw new IllegalArgumentException(label + "不能为负数");
            return number;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(label + "必须为数字");
        }
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    private String rootMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        if (message == null || message.isBlank()) {
            message = cause.getClass().getSimpleName();
        }
        message = friendlyMessage(message);
        return message.length() > 400 ? message.substring(0, 400) : message;
    }

    private String friendlyMessage(String message) {
        String lower = message.toLowerCase(Locale.ROOT);
        if (lower.contains("auth fail") || lower.contains("userauth fail") || lower.contains("auth cancel")) {
            return "SSH 认证失败，请检查跳板用户名、密码或私钥";
        }
        if (lower.contains("invalid privatekey") || lower.contains("invalid private key")
                || lower.contains("key is encrypted") || lower.contains("encrypted privatekey")) {
            return "SSH 私钥解析失败，请检查私钥格式与密码短语";
        }
        if (lower.contains("algorithm negotiation fail")) {
            return "SSH 算法协商失败，请检查跳板机 SSH 服务配置";
        }
        if (lower.contains("connection refused")) {
            return "目标端口拒绝连接，请检查主机、端口与服务状态";
        }
        if (lower.contains("unknownhost") || lower.contains("name or service not known")
                || lower.contains("nodename nor servname")) {
            return "无法解析主机地址，请检查主机名";
        }
        if (lower.contains("unknown database")) {
            return "数据库不存在，请检查数据库名称";
        }
        if (lower.contains("access denied") || lower.contains("authentication")
                || lower.contains("wrongpass") || lower.contains("noauth") || lower.contains("invalid password")) {
            return "认证失败，请检查用户名或密码";
        }
        if (lower.contains("timed out") || lower.contains("timeout")) {
            return "连接超时，请检查网络与防火墙";
        }
        return message;
    }

    private void closeDataSource(@Nullable DataSource dataSource) {
        if (dataSource instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ex) {
                log.warn("close data source failed: {}", ex.getMessage());
            }
        }
    }

    private void closeMq(@Nullable MessageQueueInstance<?, ?> instance) {
        if (instance == null) return;
        try {
            instance.close();
        } catch (Exception ex) {
            log.warn("close mq instance failed: {}", ex.getMessage());
        }
    }

    private void closeRedisTemplate(@Nullable RedisTemplate<String, String> template) {
        if (template == null) return;
        if (template.getConnectionFactory() instanceof LettuceConnectionFactory factory) {
            try {
                factory.destroy();
            } catch (Exception ex) {
                log.warn("close redis instance failed: {}", ex.getMessage());
            }
        }
    }

    private void closeTunnel(@Nullable SshTunnel tunnel) {
        if (tunnel == null) return;
        try {
            tunnel.close();
        } catch (Exception ex) {
            log.warn("close ssh tunnel failed: {}", ex.getMessage());
        }
    }

    private void audit(String action, String name, String detail) {
        AuditLogService audit = auditLogService.getIfAvailable();
        if (audit != null) {
            audit.record(action, name, "datasource " + detail);
        }
    }

    private record ApplyResult(boolean ok, String message) {
    }

}
