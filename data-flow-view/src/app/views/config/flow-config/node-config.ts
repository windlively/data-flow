import {FlowNode} from '../../../model/flow-config';

export type MappingMode = 'copy' | 'constant' | 'now' | 'date' | 'math' | 'custom';
export type MappingConstantType = 'string' | 'number' | 'boolean';

export interface MappingForm {
  mode: MappingMode;
  source: string;
  constantType: MappingConstantType;
  constant: string;
  pattern: string;
  left: string;
  operator: string;
  right: string;
  expression: string;
}

export type FilterValueType = 'string' | 'number' | 'boolean';

export interface FilterCondition {
  field: string;
  operator: string;
  value: string;
  valueType: FilterValueType;
}

export interface FilterForm {
  logic: '&&' | '||';
  conditions: FilterCondition[];
}

export interface LookupForm {
  name: string;
  mode: 'query' | 'sql' | 'expression';
  dataSource: string;
  resultType: string;
  table: string;
  columns: string;
  matchField: string;
  matchValue: string;
  sql: string;
  expression: string;
  onCondition: string;
}

const bracketPattern = /(?:\[[^\]]+\])+/g;

export function bracketPath(path: string): string {
  return path.split('.').map(part => part.trim()).filter(Boolean).map(part => `[${part}]`).join('');
}

export function pathFromBrackets(value: string): string | null {
  const text = value.trim();
  if (!/^(?:\[[^\]]+\])+$/.test(text)) return null;
  return [...text.matchAll(/\[([^\]]+)\]/g)].map(match => match[1]).join('.');
}

function quote(value: string): string {
  return "'" + value.replaceAll('\\', '\\\\').replaceAll("'", "''") + "'";
}

function isNumber(value: string): boolean {
  return /^-?\d+(?:\.\d+)?$/.test(value.trim());
}

function isBracketPath(value: string): boolean {
  return /^(?:\[[^\]]+\])+$/.test(value.trim());
}

export function parseMapping(expression: unknown): MappingForm {
  const text = typeof expression === 'string' ? expression.trim() : '';
  const empty: MappingForm = {
    mode: 'custom', source: '', constantType: 'string', constant: '', pattern: 'yyyy-MM-dd HH:mm:ss',
    left: '', operator: '+', right: '', expression: text
  };
  if (!text) return empty;
  if (text === 'new java.util.Date()' || text === 'new Date()') return {...empty, mode: 'now'};

  const date = /^#formatDate\(\s*((?:\[[^\]]+\])+)\s*,\s*(['"])(.*?)\2\s*\)$/.exec(text);
  if (date) {
    return {...empty, mode: 'date', source: pathFromBrackets(date[1]) ?? '', pattern: date[3]};
  }

  const copy = pathFromBrackets(text);
  if (copy !== null) return {...empty, mode: 'copy', source: copy};

  const math = /^((?:\[[^\]]+\])+)\s*([+\-*/])\s*((?:\[[^\]]+\])+|-?\d+(?:\.\d+)?)$/.exec(text);
  if (math) {
    const right = isNumber(math[3]) ? math[3] : (pathFromBrackets(math[3]) ?? '');
    return {...empty, mode: 'math', left: pathFromBrackets(math[1]) ?? '', operator: math[2], right};
  }

  const quoted = /^'([\s\S]*)'$/.exec(text);
  if (quoted) return {...empty, mode: 'constant', constantType: 'string', constant: quoted[1].replaceAll("''", "'")};
  if (/^(true|false)$/.test(text)) return {...empty, mode: 'constant', constantType: 'boolean', constant: text};
  if (isNumber(text)) return {...empty, mode: 'constant', constantType: 'number', constant: text};

  return empty;
}

export function mappingExpression(form: MappingForm): string {
  switch (form.mode) {
    case 'copy':
      return form.source.trim() ? bracketPath(form.source) : '';
    case 'constant':
      if (form.constantType === 'number') return form.constant.trim() || '0';
      if (form.constantType === 'boolean') return form.constant === 'false' ? 'false' : 'true';
      return quote(form.constant);
    case 'now':
      return 'new java.util.Date()';
    case 'date':
      return form.source.trim() ? `#formatDate(${bracketPath(form.source)},'${form.pattern || 'yyyy-MM-dd HH:mm:ss'}')` : '';
    case 'math': {
      if (!form.left.trim() || !form.right.trim()) return '';
      const right = isNumber(form.right) || isBracketPath(form.right) ? form.right.trim() : bracketPath(form.right);
      return `${bracketPath(form.left)} ${form.operator} ${right}`;
    }
    default:
      return form.expression.trim();
  }
}

function parseCondition(text: string): FilterCondition | null {
  const trimmed = text.trim();
  const nullCheck = /^((?:\[[^\]]+\])+)\s*(==|!=)\s*null$/.exec(trimmed);
  if (nullCheck) {
    return {
      field: pathFromBrackets(nullCheck[1]) ?? '', operator: nullCheck[2] === '==' ? 'isNull' : 'notNull',
      value: '', valueType: 'string'
    };
  }
  const method = /^((?:\[[^\]]+\])+)\.(contains|startsWith|endsWith)\(\s*(['"])(.*?)\3\s*\)$/.exec(trimmed);
  if (method) {
    return {field: pathFromBrackets(method[1]) ?? '', operator: method[2], value: method[4], valueType: 'string'};
  }
  const compare = /^((?:\[[^\]]+\])+)\s*(==|!=|>=|<=|>|<)\s*(.+)$/.exec(trimmed);
  if (!compare) return null;
  const field = pathFromBrackets(compare[1]);
  if (!field) return null;
  const raw = compare[3].trim();
  const quoted = /^'([\s\S]*)'$/.exec(raw);
  if (quoted) {
    return {field, operator: compare[2], value: quoted[1].replaceAll("''", "'"), valueType: 'string'};
  }
  if (raw === 'true' || raw === 'false') {
    return {field, operator: compare[2], value: raw, valueType: 'boolean'};
  }
  if (isNumber(raw)) return {field, operator: compare[2], value: raw, valueType: 'number'};
  return null;
}

export function parseFilter(value: unknown): FilterForm | null {
  const text = typeof value === 'string' ? value.trim() : '';
  if (!text) return {logic: '&&', conditions: []};
  const tokens = text.split(/\s*(&&|\|\|)\s*/);
  if (!tokens.length || tokens.length % 2 === 0) return null;
  const operators = tokens.filter((_, index) => index % 2 === 1);
  const logic = (operators[0] as '&&' | '||' | undefined) ?? '&&';
  if (operators.some(item => item !== logic)) return null;
  const conditions: FilterCondition[] = [];
  for (let index = 0; index < tokens.length; index += 2) {
    const condition = parseCondition(tokens[index]);
    if (!condition) return null;
    conditions.push(condition);
  }
  return {logic, conditions};
}

function conditionExpression(condition: FilterCondition): string {
  const field = bracketPath(condition.field);
  if (!field) return '';
  if (condition.operator === 'isNull') return `${field} == null`;
  if (condition.operator === 'notNull') return `${field} != null`;
  if (condition.operator === 'contains' || condition.operator === 'startsWith' || condition.operator === 'endsWith') {
    return `${field}.${condition.operator}(${quote(condition.value)})`;
  }
  const value = condition.valueType === 'number' ? (condition.value.trim() || '0')
    : condition.valueType === 'boolean' ? (condition.value === 'false' ? 'false' : 'true')
    : quote(condition.value);
  return `${field} ${condition.operator} ${value}`;
}

export function buildFilter(form: FilterForm): string {
  return form.conditions.map(conditionExpression).filter(Boolean).join(` ${form.logic} `);
}

export function parseSelect(sql: string): {table: string; columns: string; matchField: string; matchValue: string} | null {
  const match = /^\s*SELECT\s+([\s\S]+?)\s+FROM\s+([\w.$]+)(?:\s+WHERE\s+(\w+)\s*=\s*\$\{((?:\[[^\]]+\])+)\})?\s*$/i.exec(sql.trim());
  if (!match) return null;
  return {
    columns: match[1].trim(), table: match[2].trim(), matchField: match[3] ?? '',
    matchValue: match[4] ? (pathFromBrackets(match[4]) ?? '') : ''
  };
}

export function selectSql(values: {table: string; columns: string; matchField: string; matchValue: string}): string {
  const table = values.table.trim();
  const columns = values.columns.trim() || '*';
  let sql = `SELECT ${columns} FROM ${table}`;
  if (values.matchField.trim() && values.matchValue.trim()) {
    sql += ` WHERE ${values.matchField.trim()} = \${${bracketPath(values.matchValue)}}`;
  }
  return sql;
}

export function parseLookup(item: Record<string, unknown>): LookupForm {
  const sql = typeof item['sql'] === 'string' ? item['sql'] : '';
  const expression = typeof item['expression'] === 'string' ? item['expression'] : '';
  const query = sql ? parseSelect(sql) : null;
  return {
    name: typeof item['name'] === 'string' ? item['name'] : '',
    mode: expression ? 'expression' : query ? 'query' : 'sql',
    dataSource: typeof item['data_source'] === 'string' ? item['data_source'] : '',
    resultType: typeof item['type'] === 'string' ? item['type'] : 'map',
    table: query?.table ?? '', columns: query?.columns ?? '*',
    matchField: query?.matchField ?? '', matchValue: query?.matchValue ?? '',
    sql, expression,
    onCondition: typeof item['on_condition'] === 'string' ? item['on_condition'] : ''
  };
}

export function extractFieldPaths(node: FlowNode): string[] {
  const found = new Set<string>();
  for (const match of JSON.stringify(node).matchAll(bracketPattern)) {
    const path = pathFromBrackets(match[0]);
    if (path) found.add(path);
  }
  return [...found].sort((left, right) => left.localeCompare(right));
}
