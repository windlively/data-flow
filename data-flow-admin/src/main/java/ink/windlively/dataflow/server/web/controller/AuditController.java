package ink.windlively.dataflow.server.web.controller;

import ink.windlively.dataflow.server.audit.AuditLogService;
import ink.windlively.dataflow.server.entity.HttpResult;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

import static ink.windlively.dataflow.server.entity.HttpResult.SUCCESS;

@RestController
@RequestMapping("/audit")
@Tag(name = "操作审计")
public class AuditController {

    private final AuditLogService auditLogService;

    public AuditController(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    @GetMapping
    public HttpResult<List<Map<String, Object>>> recent(
            @RequestParam(name = "limit", defaultValue = "50") int limit) {
        return SUCCESS(auditLogService.recent(limit));
    }

}
