package ink.windlively.dataflow.server.web.controller;

import ink.windlively.dataflow.server.entity.DataSourceDefinition;
import ink.windlively.dataflow.server.entity.HttpResult;
import ink.windlively.dataflow.server.service.DataSourceService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

import static ink.windlively.dataflow.server.entity.HttpResult.SUCCESS;

/**
 * 数据源连接管理: 托管连接的新增、修改、删除与连通性测试
 */
@RestController
@RequestMapping("/datasources")
@Tag(name = "数据源管理")
public class DataSourceController {

    private final DataSourceService dataSourceService;

    public DataSourceController(DataSourceService dataSourceService) {
        this.dataSourceService = dataSourceService;
    }

    @Value("${data-flow.server.modify-config-with-http:false}")
    private boolean writable;

    @GetMapping
    public HttpResult<Map<String, Object>> list() {
        Map<String, Object> data = new LinkedHashMap<>(dataSourceService.list());
        data.put("writable", writable);
        return SUCCESS(data);
    }

    @GetMapping("{name}")
    public HttpResult<DataSourceDefinition> get(@PathVariable("name") String name) {
        return SUCCESS(dataSourceService.get(name));
    }

    @PostMapping
    public HttpResult<Map<String, Object>> create(@RequestBody DataSourceDefinition definition) {
        if (!writable) return HttpResult.FAILED("配置只读");
        try {
            return SUCCESS(dataSourceService.save(definition, true));
        } catch (IllegalArgumentException ex) {
            return HttpResult.FAILED(ex.getMessage());
        }
    }

    @PutMapping("{name}")
    public HttpResult<Map<String, Object>> update(@PathVariable("name") String name,
                                                  @RequestBody DataSourceDefinition definition) {
        if (!writable) return HttpResult.FAILED("配置只读");
        if (definition.getName() == null || definition.getName().isBlank()) {
            definition.setName(name);
        }
        if (!name.equals(definition.getName())) {
            return HttpResult.FAILED("路径名称与请求体名称不一致");
        }
        try {
            return SUCCESS(dataSourceService.save(definition, false));
        } catch (IllegalArgumentException ex) {
            return HttpResult.FAILED(ex.getMessage());
        }
    }

    @DeleteMapping("{name}")
    public HttpResult<Integer> delete(@PathVariable("name") String name) {
        if (!writable) return HttpResult.FAILED("配置只读");
        return SUCCESS(dataSourceService.delete(name));
    }

    @PostMapping("test")
    public HttpResult<Map<String, Object>> test(@RequestBody DataSourceDefinition definition) {
        try {
            return SUCCESS(dataSourceService.test(definition));
        } catch (IllegalArgumentException ex) {
            return HttpResult.FAILED(ex.getMessage());
        }
    }

    @PostMapping("{name}/test")
    public HttpResult<Map<String, Object>> testSaved(@PathVariable("name") String name) {
        try {
            return SUCCESS(dataSourceService.testSaved(name));
        } catch (IllegalArgumentException ex) {
            return HttpResult.FAILED(ex.getMessage());
        }
    }

}
