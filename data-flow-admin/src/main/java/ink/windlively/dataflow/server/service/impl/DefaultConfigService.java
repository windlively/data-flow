package ink.windlively.dataflow.server.service.impl;

import ink.windlively.dataflow.core.flow.ConfigurableDataFlowManager;
import ink.windlively.dataflow.server.audit.AuditContext;
import ink.windlively.dataflow.server.audit.AuditLogService;
import ink.windlively.dataflow.server.entity.RefreshCacheMessage;
import ink.windlively.dataflow.server.service.FlowConfigService;
import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.lang.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static ink.windlively.dataflow.server.entity.RefreshCacheMessage.TOPIC_NAME;

@Slf4j
public class DefaultConfigService implements FlowConfigService {

    private static final String VERSION_KEY_PREFIX = "data-flow:config-version:";

    private final ConfigurableDataFlowManager dataFlowManager;

    @Nullable
    private final RedisTemplate<String, String> redisTemplate;

    @Nullable
    private final AuditLogService auditLogService;

    private final int versionHistoryLimit;

    public DefaultConfigService(ConfigurableDataFlowManager dataFlowManager) {
        this(dataFlowManager, null, null, 50);
    }

    public DefaultConfigService(ConfigurableDataFlowManager dataFlowManager,
                                @Nullable RedisTemplate<String, String> redisTemplate) {
        this(dataFlowManager, redisTemplate, null, 50);
    }

    public DefaultConfigService(ConfigurableDataFlowManager dataFlowManager,
                                @Nullable RedisTemplate<String, String> redisTemplate,
                                @Nullable AuditLogService auditLogService,
                                int versionHistoryLimit) {
        this.dataFlowManager = dataFlowManager;
        this.redisTemplate = redisTemplate;
        this.auditLogService = auditLogService;
        this.versionHistoryLimit = Math.max(1, versionHistoryLimit);
    }

    @Override
    public List<Map<String, Object>> getAllFlowConfig() {
        return dataFlowManager.getFlowConfig();
    }

    @Override
    public void validateFlowConfig(Map<String, Object> flowConfig) {
        dataFlowManager.validateFlowConfig(flowConfig);
    }

    @Override
    public int updateFlowConfig(Map<String, Object> flowConfig) {
        String flowId = (String) flowConfig.get("_id");
        int count = dataFlowManager.updateFlowConfig(flowId, flowConfig);
        if (count > 0) {
            recordVersion(flowId, "update", flowConfig);
            audit("UPDATE", flowId, "update flow config");
        }
        return count;
    }

    @Override
    public int addFlowConfig(Map<String, Object> flowConfig) {
        int count = dataFlowManager.addFlowConfig(flowConfig);
        if (count > 0) {
            String flowId = (String) flowConfig.get("_id");
            recordVersion(flowId, "create", flowConfig);
            audit("CREATE", flowId, "create flow config");
        }
        return count;
    }

    @Override
    public int deleteFlowConfig(String[] flowIds) {
        if (flowIds == null || flowIds.length == 0) {
            return 0;
        }
        int i = 0;
        for (String flowId : flowIds) {
            i += dataFlowManager.deleteFlowConfig(flowId);
            audit("DELETE", flowId, "delete flow config");
        }
        return i;
    }

    @Override
    public int reloadFlow(String[] flowIds) {
        if (redisTemplate == null) {
            if (flowIds == null || flowIds.length == 0) {
                dataFlowManager.reload();
            } else {
                for (String id : flowIds) dataFlowManager.reload(id);
            }
        } else {
            redisTemplate.convertAndSend(TOPIC_NAME, RefreshCacheMessage.builder()
                    .cacheType("flow-config")
                    .subExpression(flowIds == null || flowIds.length == 0 ? null : String.join(",", flowIds))
                    .build().toString());
        }
        audit("RELOAD", flowIds == null ? "*" : String.join(",", flowIds), "reload flow config");
        return 1;
    }

    @Override
    public int reloadFlow() {
        return reloadFlow(null);
    }

    @Override
    public int reloadFlow(String source, String schema, String name) {
        return reloadFlow(
                dataFlowManager.getFlowConfig(source, schema, name)
                        .stream()
                        .map(s -> (String) s.get("_id"))
                        .toArray(String[]::new)
        );
    }

    @Override
    public List<Map<String, Object>> getVersionHistory(String flowId) {
        if (redisTemplate == null) {
            return Collections.emptyList();
        }
        List<String> records = redisTemplate.opsForList().range(versionKey(flowId), 0, -1);
        if (records == null || records.isEmpty()) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> result = new ArrayList<>(records.size());
        for (String record : records) {
            result.add(parseRecord(record));
        }
        return result;
    }

    @Override
    @SuppressWarnings("unchecked")
    public int rollback(String flowId, long version) {
        if (redisTemplate == null) {
            throw new IllegalStateException("version history requires Redis");
        }
        for (Map<String, Object> record : getVersionHistory(flowId)) {
            Object recordVersion = record.get("version");
            if (recordVersion != null && version == ((Number) recordVersion).longValue()) {
                Map<String, Object> config = (Map<String, Object>) record.get("config");
                if (config == null) {
                    return 0;
                }
                config.put("_id", flowId);
                int count = dataFlowManager.updateFlowConfig(flowId, config);
                if (count > 0) {
                    recordVersion(flowId, "rollback", config);
                    audit("ROLLBACK", flowId, "rollback to version " + version);
                    reloadFlow(new String[]{flowId});
                }
                return count > 0 ? 1 : 0;
            }
        }
        throw new IllegalArgumentException(String.format("flow '%s' has no version %d", flowId, version));
    }

    private void recordVersion(String flowId, String action, Map<String, Object> config) {
        if (flowId == null || redisTemplate == null) {
            return;
        }
        Map<String, Object> record = new LinkedHashMap<>();
        long version = System.currentTimeMillis();
        record.put("version", version);
        record.put("time", version);
        record.put("operator", AuditContext.currentOperator());
        record.put("action", action);
        record.put("config", config);
        try {
            String key = versionKey(flowId);
            redisTemplate.opsForList().leftPush(key, GeneralTools.GSON().toJson(record));
            redisTemplate.opsForList().trim(key, 0, versionHistoryLimit - 1L);
        } catch (Exception ex) {
            log.warn("record flow config version failed, flow: {}, reason: {}", flowId, ex.getMessage());
        }
    }

    private void audit(String action, String target, String detail) {
        if (auditLogService != null) {
            auditLogService.record(action, target, detail);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseRecord(String record) {
        return Objects.requireNonNull(GeneralTools.GSON().fromJson(record, Map.class));
    }

    private static String versionKey(String flowId) {
        return VERSION_KEY_PREFIX + flowId;
    }
}
