package ink.windlively.dataflow.core.flow;

import ink.windlively.dataflow.util.JSONValidator;
import org.springframework.expression.ParseException;
import org.springframework.expression.spel.standard.SpelExpressionParser;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Structural and syntax checks only. Never evaluate draft expressions or access data sources. */
final class FlowDefinitionValidator {
    private final JSONValidator schema;
    private final SpelExpressionParser parser = new SpelExpressionParser();

    FlowDefinitionValidator(Map<String, Object> rules) {
        schema = new JSONValidator(rules);
    }

    Map<String, String> validate(Map<String, Object> config) {
        var errors = schema.validate(config);
        var names = new HashSet<String>();
        each(config.get("node_list"), "node_list", (item, path) -> {
            if (!(item instanceof Map<?, ?> node)) return;
            if (node.get("node_name") instanceof String name && !names.add(name)) {
                errors.put(path + ".node_name", "同一条数据流中的节点名称不能重复");
            }
            if (node.get("filter") instanceof String filter && !filter.isEmpty()) {
                expression(filter, path + ".filter", errors);
            }
            if (node.get("simple_convert") instanceof Map<?, ?> fields) {
                fields.forEach((key, value) -> expression(value, path + ".simple_convert." + key, errors));
            }
            each(node.get("eval_context"), path + ".eval_context", (value, key) -> {
                if (!(value instanceof Map<?, ?> variable)) return;
                if (variable.get("expression") instanceof String text && !text.isBlank()) {
                    expression(text, key + ".expression", errors);
                } else if (!(variable.get("sql") instanceof String sql) || sql.isBlank()) {
                    errors.put(key, "请指定表达式或 SQL 查询");
                }
                if (variable.get("on_condition") != null) {
                    expression(variable.get("on_condition"), key + ".on_condition", errors);
                }
                expressions(variable.get("parameters"), key + ".parameters", errors);
            });
            expressions(node.get("conditional_expression"), path + ".conditional_expression", errors);
            expressions(node.get("additional_expression"), path + ".additional_expression", errors);
            for (String sink : List.of("export_to_rdb", "export_to_mq")) {
                if (!(node.get(sink) instanceof Map<?, ?> target)) continue;
                if (target.get("data") != null) expression(target.get("data"), path + "." + sink + ".data", errors);
                if (sink.equals("export_to_rdb") && !"insert".equals(target.get("method"))) {
                    for (String option : List.of("find_original", "update")) {
                        if (!(target.get(option) instanceof Map<?, ?> lookup)
                                || (!(lookup.get("sql") instanceof String)
                                && !(lookup.get("match_fields") instanceof List<?> fields && !fields.isEmpty()))) {
                            errors.put(path + "." + sink + "." + option, "upsert 需要指定匹配字段或 SQL");
                        }
                    }
                }
            }
        });
        return errors;
    }

    private void expressions(Object values, String path, Map<String, String> errors) {
        each(values, path, (value, key) -> {
            if (value instanceof Map<?, ?> rule) {
                expression(rule.get("condition"), key + ".condition", errors);
                if (rule.get("expression") instanceof List<?> nested) {
                    expressions(nested, key + ".expression", errors);
                } else {
                    expression(rule.get("expression"), key + ".expression", errors);
                }
            } else {
                expression(value, key, errors);
            }
        });
    }

    private void expression(Object value, String path, Map<String, String> errors) {
        if (!(value instanceof String text) || text.isBlank()) {
            errors.put(path, "请输入非空的 SpEL 表达式");
            return;
        }
        try {
            parser.parseExpression(text);
        } catch (ParseException ex) {
            errors.put(path, "SpEL 语法错误，位置 " + (ex.getPosition() + 1));
        } catch (IllegalArgumentException ex) {
            errors.put(path, "无法解析 SpEL 表达式");
        }
    }

    private static void each(Object value, String path, BiConsumer<Object, String> action) {
        if (value instanceof List<?> items) {
            int index = 0;
            for (var item : items) action.accept(item, path + "[" + index++ + "]");
        }
    }
}
