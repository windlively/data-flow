package ink.windlively.dataflow.server.audit;

import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理操作审计, 以列表形式保存在 Redis 中, 保留最近 limit 条
 */
@Slf4j
public class AuditLogService {

    private static final String AUDIT_KEY = "data-flow:audit";

    private final RedisTemplate<String, String> redisTemplate;

    private final int limit;

    public AuditLogService(RedisTemplate<String, String> redisTemplate, int limit) {
        this.redisTemplate = redisTemplate;
        this.limit = Math.max(1, limit);
    }

    public void record(String action, String target, String detail) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("time", System.currentTimeMillis());
        entry.put("operator", AuditContext.currentOperator());
        entry.put("action", action);
        entry.put("target", target);
        entry.put("detail", detail);
        try {
            redisTemplate.opsForList().leftPush(AUDIT_KEY, GeneralTools.GSON().toJson(entry));
            redisTemplate.opsForList().trim(AUDIT_KEY, 0, limit - 1L);
            log.info("audit recorded: {}", entry);
        } catch (Exception ex) {
            log.warn("record audit log failed: {}", ex.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> recent(int count) {
        int size = Math.max(1, Math.min(count, limit));
        List<String> records = redisTemplate.opsForList().range(AUDIT_KEY, 0, size - 1L);
        if (records == null || records.isEmpty()) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> result = new ArrayList<>(records.size());
        for (String record : records) {
            result.add(GeneralTools.GSON().fromJson(record, Map.class));
        }
        return result;
    }

}
