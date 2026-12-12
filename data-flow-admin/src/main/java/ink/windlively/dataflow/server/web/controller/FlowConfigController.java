package ink.windlively.dataflow.server.web.controller;

import ink.windlively.dataflow.server.entity.HttpResult;
import ink.windlively.dataflow.server.service.FlowConfigService;
import ink.windlively.dataflow.util.ConfigValidationException;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

import static ink.windlively.dataflow.server.entity.HttpResult.SUCCESS;

@RestController
@RequestMapping("/flow-config")
@Tag(name = "配置管理")
public class FlowConfigController {

    private final FlowConfigService flowConfigService;

    public FlowConfigController(FlowConfigService flowConfigService) {
        this.flowConfigService = flowConfigService;
    }

    @Value("${data-flow.server.modify-config-with-http:false}")
    private boolean writable;

    @GetMapping("")
    public HttpResult<List<Map<String, Object>>> getAllFlowConfig(HttpServletResponse response) {
        response.setHeader("X-Flow-Read-Only", Boolean.toString(!writable));
        return SUCCESS(flowConfigService.getAllFlowConfig());
    }

    @PostMapping("validate")
    public HttpResult<Map<String, String>> validate(@RequestBody Map<String, Object> flowConfig) {
        try {
            flowConfigService.validateFlowConfig(flowConfig);
            return SUCCESS(Map.of());
        } catch (ConfigValidationException ex) {
            return SUCCESS(ex.getErrorInfo());
        }
    }

    @PutMapping("")
    public HttpResult<Integer> updateFlowConfig(@RequestBody Map<String, Object> update) {
        if (!writable) return HttpResult.FAILED("配置只读");
        return SUCCESS(flowConfigService.updateFlowConfig(update));
    }

    @PostMapping("")
    public HttpResult<Integer> addFlowConfig(@RequestBody Map<String, Object> insert) {
        if (!writable) return HttpResult.FAILED("配置只读");
        return SUCCESS(flowConfigService.addFlowConfig(insert));
    }

    @DeleteMapping("")
    public HttpResult<Integer> deleteFlowConfig(@RequestParam("flowIds") String[] flowIds) {
        if (!writable) return HttpResult.FAILED("配置只读");
        return SUCCESS(flowConfigService.deleteFlowConfig(flowIds));
    }

    @DeleteMapping("{flowId}")
    public HttpResult<Integer> deleteFlowConfig(@PathVariable("flowId") String flowId) {
        if (!writable) return HttpResult.FAILED("配置只读");
        return SUCCESS(flowConfigService.deleteFlowConfig(new String[]{flowId}));
    }

    @GetMapping("reload")
    public HttpResult<Integer> reloadFlow(@RequestParam(name = "flowIds", required = false) String[] flowIds) {
        if (!writable) return HttpResult.FAILED("配置只读");
        return SUCCESS(flowConfigService.reloadFlow(flowIds));
    }

    @GetMapping("{flowId}/versions")
    public HttpResult<List<Map<String, Object>>> getVersionHistory(@PathVariable("flowId") String flowId) {
        return SUCCESS(flowConfigService.getVersionHistory(flowId));
    }

    @PostMapping("{flowId}/rollback/{version}")
    public HttpResult<Integer> rollback(@PathVariable("flowId") String flowId,
                                        @PathVariable("version") long version) {
        if (!writable) return HttpResult.FAILED("配置只读");
        return SUCCESS(flowConfigService.rollback(flowId, version));
    }
}
