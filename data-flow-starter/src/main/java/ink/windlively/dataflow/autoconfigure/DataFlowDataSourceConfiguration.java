package ink.windlively.dataflow.autoconfigure;

import com.zaxxer.hikari.HikariDataSource;
import ink.windlively.dataflow.core.ExpressionService;
import ink.windlively.dataflow.core.SpringELExpressionService;
import ink.windlively.dataflow.datasource.DataSourceConfig;
import ink.windlively.dataflow.datasource.DataSourceDetermineAspect;
import ink.windlively.dataflow.datasource.DynamicDataSource;
import ink.windlively.dataflow.datasource.dao.CommonJdbcDao;
import ink.windlively.dataflow.datasource.dao.DefaultCommonJdbcDao;
import ink.windlively.dataflow.util.GeneralTools;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.util.Assert;

import javax.sql.DataSource;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;
import java.util.stream.Stream;

/**
 * 多数据源配置, 所有数据源统一由 {@link DynamicDataSource} 管理, 支持按库名路由
 */
@Configuration
@ConditionalOnProperty(name = "multi-data-source.enable", havingValue = "true", matchIfMissing = true)
@Slf4j
public class DataFlowDataSourceConfiguration {

    // k: 数据源名称, v: 所包含的数据库名
    public static final Map<String, String[]> DATASOURCE_SCHEME_NAME_REF = new HashMap<>();

    private final ApplicationContext applicationContext;

    public DataFlowDataSourceConfiguration(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    @Bean
    @ConditionalOnMissingBean
    public CommonJdbcDao commonDao(DynamicDataSource dynamicDataSource) {
        return new DefaultCommonJdbcDao(dynamicDataSource);
    }

    @Bean
    public DynamicDataSource dataSource() {
        Map<String, DataSource> dataSourceMap = new HashMap<>();
        Assert.notNull(dataSourceConfig(), "multi data source config is null");
        Assert.notNull(dataSourceConfig().getHikari(), "multi data source config is null");
        Stream.of(dataSourceConfig().getHikari()).forEach(config -> {
            HikariDataSource dataSource = new HikariDataSource(config);
            String name = config.getPoolName();
            dataSource.setMaximumPoolSize(100);
            try {
                GeneralTools.testDataSource(dataSource);
                dataSourceMap.put(name, dataSource);
                log.info("data source {} is ok", name);
            } catch (SQLException ex) {
                log.error("data source {} is invalid", name, ex);
            }

        });
        if (dataSourceConfig().getInitSqlScript() != null && !dataSourceConfig().getInitSqlScript().isEmpty()) {
            dataSourceConfig().getInitSqlScript().forEach(
                    (k, v) -> {
                        DataSource dataSource = dataSourceMap.get(k);
                        if (dataSource != null) {
                            try (
                                    Connection connection = dataSource.getConnection();
                                    Statement statement = connection.createStatement();
                                    Scanner scanner = new Scanner(v.getInputStream())
                            ) {
                                StringBuilder script = new StringBuilder();
                                while (scanner.hasNextLine()) {
                                    script.append(scanner.nextLine()).append("\n");
                                }
                                statement.execute(script.toString());
                                log.info("execute init sql script for datasource {} : {}", k, script);
                            } catch (SQLException | IOException ex) {
                                log.error(ex.getMessage(), ex);
                            }

                        }
                    }
            );
        }
        return new DynamicDataSource(dataSourceMap.get("master"), new HashMap<>(dataSourceMap));
    }

    @Bean
    public DataSourceDetermineAspect dataSourceDetermineAspect() {
        return new DataSourceDetermineAspect(dataSource());
    }

    @Bean
    @DependsOn("dataSource")
    public Map<String, DataSource> dataSourceMap() {
        Map<String, DataSource> dataSourceMap = new HashMap<>();
        dataSource().getIncludedDataSource().forEach((name, source) -> dataSourceMap.put((String) name, source));
        DATASOURCE_SCHEME_NAME_REF.forEach((dataSourceName, dbNames) ->
                Stream.of(dbNames).forEach(dbName -> dataSourceMap.put(dbName, dataSourceMap.get(dataSourceName))));
        log.info("data source name and database name reference: {}", dataSourceMap);
        return dataSourceMap;
    }

    @Bean
    public PlatformTransactionManager transactionManager() {
        return new DataSourceTransactionManager(dataSource());
    }

    @Bean
    @ConfigurationProperties("multi-data-source.data-source")
    public DataSourceConfig dataSourceConfig() {
        return new DataSourceConfig();
    }

    @Bean
    @ConditionalOnMissingBean(ExpressionService.class)
    SpringELExpressionService springELExpressionService(
            @Qualifier("dataSourceMap") Map<String, DataSource> dataSourceMap) {
        return new SpringELExpressionService(applicationContext, dataSourceMap);
    }

}
