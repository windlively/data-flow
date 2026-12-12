package ink.windlively.dataflow.server.entity;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数据源连接定义, 保存于 Redis 并可接入运行时
 */
@Data
@Schema(description = "数据源连接定义")
public class DataSourceDefinition {

    @Schema(description = "唯一名称, 可被 flow 配置按名称引用")
    private String name;

    @Schema(description = "类型: mysql / redis / kafka / rocket")
    private String type;

    @Schema(description = "说明")
    private String description;

    @Schema(description = "是否启用并接入运行时")
    private boolean enabled = true;

    @Schema(description = "连接参数")
    private Map<String, String> properties = new LinkedHashMap<>();

    @Schema(description = "SSH 跳板主机, 为空表示直连")
    private String sshHost;

    @Schema(description = "SSH 跳板端口, 默认 22")
    private String sshPort;

    @Schema(description = "SSH 跳板用户名")
    private String sshUsername;

    @Schema(description = "SSH 认证方式: key / password")
    private String sshAuth;

    @Schema(description = "SSH 密码")
    private String sshPassword;

    @Schema(description = "SSH 私钥内容, 支持 OpenSSH / PEM")
    private String sshPrivateKey;

    @Schema(description = "SSH 私钥口令")
    private String sshPassphrase;

    @Schema(description = "最后更新时间")
    private Long updatedAt;

}
