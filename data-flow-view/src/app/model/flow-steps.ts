import {FlowNode} from './flow-config';
import {IconName} from '../icon.component';

const resolvers = new Map<string, [string, IconName]>([
  ['eval_context', ['上下文查询', 'search']], ['filter', ['数据过滤', 'filter']],
  ['simple_convert', ['字段转换', 'code']], ['simple_copy_fields', ['字段复制', 'copy']],
  ['conditional_expression', ['条件表达式', 'topology']], ['additional_expression', ['附加表达式', 'bolt']],
  ['export_to_rdb', ['写入数据库', 'database']], ['export_to_mq', ['发送消息', 'server']],
  ['export_to_http', ['HTTP 推送', 'arrow']], ['export_to_redis', ['写入 Redis', 'bolt']]
]);

export function destination(key: string, value: unknown) {
  if (!value || typeof value !== 'object') return '';
  const target = value as Record<string, string>;
  if (key === 'export_to_rdb') return [target.target_data_source || 'master', target.target_schema, target.target_table].join('.');
  if (key === 'export_to_mq') return [target.mq_name, target.topic].join(' / ');
  if (key === 'export_to_http') return [target.method, target.url].filter(Boolean).join(' ');
  if (key === 'export_to_redis') return [target.command, target.key].filter(Boolean).join(' ');
  return '';
}

export function resolverSteps(node: FlowNode) {
  const order = [...new Set([...(node.resolve_order ?? []), ...resolvers.keys(), ...Object.keys(node)])];
  return order.filter(key => Object.hasOwn(node, key) && !['node_name', 'skip_if_exception', 'resolve_order'].includes(key))
    .map(key => {
      const [name, icon] = resolvers.get(key) ?? [key, 'config' as const];
      const value = node[key];
      return {
        key, name, icon, value, destination: destination(key, value),
        disabled: value == null || value === false || value === '' || (Array.isArray(value) && !value.length)
      };
    });
}
