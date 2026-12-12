export interface DataSourceDefinition {
  name: string;
  type: string;
  description?: string;
  enabled: boolean;
  properties: Record<string, string>;
  sshHost?: string;
  sshPort?: string;
  sshUsername?: string;
  sshAuth?: string;
  sshPassword?: string;
  sshPrivateKey?: string;
  sshPassphrase?: string;
  updatedAt?: number;
}

export interface DataSourceItem {
  name: string;
  type: string;
  description?: string;
  enabled?: boolean;
  builtIn?: boolean;
  applied?: boolean;
  error?: string | null;
  updatedAt?: number;
  properties?: Record<string, string>;
  ssh?: boolean;
  sshHost?: string;
  sshUsername?: string;
}

export interface DataSourceList {
  managed: DataSourceItem[];
  builtIn: DataSourceItem[];
  writable: boolean;
}

export interface DataSourceSaveResult {
  definition: DataSourceDefinition;
  applied: boolean;
  message: string;
}

export interface DataSourceTestResult {
  ok: boolean;
  latencyMs: number;
  message: string;
}

export interface DataSourceField {
  key: string;
  label: string;
  placeholder?: string;
  password?: boolean;
  required?: boolean;
  hint?: string;
  full?: boolean;
}

export interface DataSourceTypeSpec {
  type: string;
  label: string;
  icon: 'database' | 'server' | 'layers' | 'bolt';
  summary: (properties: Record<string, string>) => string;
  fields: DataSourceField[];
}

function hostPort(properties: Record<string, string>, fallback: number): string {
  const host = (properties['host'] || '').trim();
  if (!host) return '';
  return `${host}:${(properties['port'] || '').trim() || fallback}`;
}

export const DATA_SOURCE_TYPES: DataSourceTypeSpec[] = [
  {
    type: 'mysql', label: 'MySQL', icon: 'database',
    summary: properties => {
      const address = hostPort(properties, 3306);
      if (!address) return '';
      const database = (properties['database'] || '').trim();
      return database ? `${address}/${database}` : address;
    },
    fields: [
      {key: 'host', label: '主机', placeholder: '127.0.0.1', required: true},
      {key: 'port', label: '端口', placeholder: '3306'},
      {key: 'database', label: '数据库', placeholder: 'app_db', required: true},
      {key: 'username', label: '用户名', placeholder: 'root', required: true},
      {key: 'password', label: '密码', password: true, placeholder: '连接密码'},
      {key: 'params', label: '附加参数', placeholder: 'useSSL=false&characterEncoding=UTF-8', full: true,
        hint: '追加到 JDBC URL 的查询串'}
    ]
  },
  {
    type: 'redis', label: 'Redis', icon: 'bolt',
    summary: properties => {
      const address = hostPort(properties, 6379);
      if (!address) return '';
      const index = (properties['database_index'] || '').trim();
      return index ? `${address} · db${index}` : address;
    },
    fields: [
      {key: 'host', label: '主机', placeholder: '127.0.0.1', required: true},
      {key: 'port', label: '端口', placeholder: '6379'},
      {key: 'password', label: '密码', password: true, placeholder: '未设置可留空'},
      {key: 'database_index', label: '数据库索引', placeholder: '0'}
    ]
  },
  {
    type: 'kafka', label: 'Kafka', icon: 'layers',
    summary: properties => (properties['bootstrap_servers'] || '').trim(),
    fields: [
      {key: 'bootstrap_servers', label: 'Bootstrap Servers', placeholder: '10.0.0.1:9092,10.0.0.2:9092',
        required: true, full: true, hint: '多个地址用英文逗号分隔'}
    ]
  },
  {
    type: 'rocket', label: 'RocketMQ', icon: 'server',
    summary: properties => (properties['name_serv'] || '').trim(),
    fields: [
      {key: 'name_serv', label: 'Name Server', placeholder: '10.0.0.1:9876', required: true, full: true},
      {key: 'group_id', label: 'Group ID', placeholder: 'data-flow-producer', required: true}
    ]
  }
];

const GENERIC: DataSourceTypeSpec = {
  type: 'jdbc', label: 'JDBC', icon: 'database',
  summary: () => '',
  fields: []
};

export function dataSourceType(type: string): DataSourceTypeSpec {
  return DATA_SOURCE_TYPES.find(spec => spec.type === type) ?? {...GENERIC, type, label: type.toUpperCase()};
}

export function defaultProperties(type: string): Record<string, string> {
  switch (type) {
    case 'mysql':
      return {host: '127.0.0.1', port: '3306', database: '', username: '', password: '', params: ''};
    case 'redis':
      return {host: '127.0.0.1', port: '6379', password: '', database_index: '0'};
    case 'kafka':
      return {bootstrap_servers: ''};
    case 'rocket':
      return {name_serv: '', group_id: ''};
    default:
      return {};
  }
}
