export interface FlowNode {
  node_name: string;
  resolve_order?: string[];
  skip_if_exception?: boolean;
  [resolver: string]: unknown;
}

export interface FlowConfig {
  _id: string;
  source: string;
  schema: string;
  name: string;
  node_list: FlowNode[];
}

export function newNode(name: string): FlowNode {
  return {
    node_name: name,
    simple_copy_fields: true,
    resolve_order: ['eval_context', 'filter', 'simple_copy_fields', 'simple_convert']
  };
}
