import {Component, computed, effect, ElementRef, inject, input, output, signal, ChangeDetectionStrategy} from '@angular/core';
import {FlowNode, newNode} from '../../../model/flow-config';
import {resolverSteps} from '../../../model/flow-steps';
import {IconComponent} from '../../../icon.component';
import {
  buildFilter, extractFieldPaths, FilterCondition, FilterForm, LookupForm, MappingForm, mappingExpression,
  parseFilter, parseLookup, parseMapping, selectSql
} from './node-config';

type Sink = Record<string, unknown>;

interface MappingRow {
  key: string;
  expression: string;
  form: MappingForm;
}

interface LookupRow {
  index: number;
  item: Record<string, unknown>;
  form: LookupForm;
}

@Component({
  selector: 'node-designer',
  imports: [IconComponent],
  templateUrl: './node-designer.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './node-designer.component.css'
})
export class NodeDesignerComponent {
  readonly nodes = input.required<FlowNode[]>();
  readonly locked = input.required<boolean>();
  readonly changed = output<FlowNode[]>();
  readonly index = signal(0);
  readonly current = computed(() => this.nodes()[this.index()]);
  readonly mappings = computed<MappingRow[]>(() => {
    const fields = this.current()?.['simple_convert'];
    if (!fields || typeof fields !== 'object' || Array.isArray(fields)) return [];
    return Object.entries(fields as Record<string, unknown>).map(([key, expression]) => ({
      key, expression: typeof expression === 'string' ? expression : JSON.stringify(expression), form: parseMapping(expression)
    }));
  });
  readonly fieldOptions = computed(() => extractFieldPaths(this.current() ?? {node_name: ''}));
  readonly filterText = computed(() => {
    const value = this.current()?.['filter'];
    return typeof value === 'string' ? value : '';
  });
  readonly parsedFilter = computed(() => parseFilter(this.filterText()));
  readonly filterForm = signal<FilterForm>({logic: '&&', conditions: []});
  private lastFilter: string | undefined;
  private lastIndex = -1;
  readonly filterAdvancedState = signal<boolean | undefined>(undefined);
  readonly filterAdvanced = computed(() => this.filterAdvancedState()
    ?? (this.filterText() !== '' && this.parsedFilter() === null));
  readonly lookups = computed<LookupRow[]>(() => {
    const list = this.current()?.['eval_context'];
    if (!Array.isArray(list)) return [];
    return list.map((item, index): LookupRow | null => {
      if (!item || typeof item !== 'object' || Array.isArray(item)) return null;
      const value = item as Record<string, unknown>;
      return {index, item: value, form: parseLookup(value)};
    }).filter((item): item is LookupRow => item !== null);
  });
  readonly database = computed(() => this.sink('export_to_rdb'));
  readonly queue = computed(() => this.sink('export_to_mq'));
  readonly http = computed(() => this.sink('export_to_http'));
  readonly redis = computed(() => this.sink('export_to_redis'));
  readonly rdbStrategy = computed(() => {
    const database = this.database();
    if (!database) return 'find_then_write';
    if (database['upsert_strategy'] === 'native' || database['upsert_strategy'] === 'find_then_write') {
      return database['upsert_strategy'];
    }
    return Array.isArray(database['conflict_fields']) ? 'native' : 'find_then_write';
  });
  readonly conflictFields = computed(() => {
    const fields = this.database()?.['conflict_fields'];
    return Array.isArray(fields) ? fields.map(String).join(', ') : '';
  });
  readonly matchFields = computed(() => {
    const database = this.database();
    if (!database) return '';
    for (const option of ['find_original', 'update']) {
      const fields = this.object(database[option])['match_fields'];
      if (Array.isArray(fields) && fields.length) return fields.map(String).join(', ');
    }
    return '';
  });
  readonly httpHeaders = computed(() => {
    const headers = this.http()?.['headers'];
    return headers && typeof headers === 'object' ? JSON.stringify(headers, null, 2) : '';
  });
  readonly orderText = computed(() => {
    const order = this.current()?.['resolve_order'];
    return Array.isArray(order) ? order.map(String).join(', ') : '';
  });
  readonly unknownKeys = computed(() => Object.keys(this.current() ?? {}).filter(key => !this.reserved.has(key)));
  readonly warning = signal('');
  readonly advancedError = signal('');
  readonly zoom = signal(1);
  readonly pan = signal({x: 0, y: 0});
  readonly panning = signal(false);
  readonly dragFrom = signal<number | null>(null);
  readonly dropTarget = signal<number | null>(null);
  readonly viewport = computed(() => `translate(${this.pan().x}px,${this.pan().y}px) scale(${this.zoom()})`);
  readonly zoomPercent = computed(() => Math.round(this.zoom() * 100));
  private panOrigin = {x: 0, y: 0, left: 0, top: 0};
  private manualView = false;
  private pointerId = -1;
  private readonly host = inject(ElementRef<HTMLElement>);
  readonly operators = [
    {value: '==', label: '等于'}, {value: '!=', label: '不等于'}, {value: '>', label: '大于'},
    {value: '>=', label: '大于等于'}, {value: '<', label: '小于'}, {value: '<=', label: '小于等于'},
    {value: 'contains', label: '包含'}, {value: 'startsWith', label: '开头是'},
    {value: 'endsWith', label: '结尾是'}, {value: 'isNull', label: '为空'}, {value: 'notNull', label: '不为空'}
  ];
  readonly mappingModes = [
    {value: 'copy', label: '复制字段'}, {value: 'constant', label: '固定值'}, {value: 'now', label: '当前时间'},
    {value: 'date', label: '日期格式化'}, {value: 'math', label: '基础计算'}, {value: 'custom', label: '自定义表达式'}
  ];
  readonly reserved = new Set(['node_name', 'resolve_order', 'skip_if_exception', 'filter', 'simple_copy_fields',
    'simple_convert', 'eval_context', 'conditional_expression', 'additional_expression',
    'export_to_rdb', 'export_to_mq', 'export_to_http', 'export_to_redis']);

  constructor() {
    effect(() => {
      const index = this.index();
      const node = this.nodes()[index];
      const filter = typeof node?.['filter'] === 'string' ? node['filter'] : undefined;
      if (index === this.lastIndex && filter === this.lastFilter) return;
      this.lastIndex = index;
      this.lastFilter = filter;
      this.filterForm.set(parseFilter(filter) ?? {logic: '&&', conditions: []});
    });
    let lastCount = -1;
    effect(() => {
      const count = this.nodes().length;
      if (!count || count === lastCount) return;
      lastCount = count;
      if (!this.manualView) setTimeout(() => this.fit());
    });
  }

  choose(index: number) {
    this.index.set(index);
    this.warning.set('');
    this.advancedError.set('');
    this.filterAdvancedState.set(undefined);
    this.host.nativeElement.querySelector('.options')?.scrollTo({top: 0});
  }

  zoomBy(delta: number) {
    this.manualView = true;
    this.zoom.set(Math.min(1.6, Math.max(0.5, +(this.zoom() + delta).toFixed(2))));
  }

  fit() {
    const root = this.host.nativeElement as HTMLElement;
    const canvas = root.querySelector<HTMLElement>('.canvas');
    const rows = root.querySelector<HTMLElement>('.rows');
    let scale = 1;
    if (canvas && rows) {
      scale = Math.min(1,
        (canvas.clientWidth - 52) / Math.max(rows.scrollWidth, 1),
        (canvas.clientHeight - 84) / Math.max(rows.scrollHeight, 1));
      scale = Math.max(0.5, scale);
    }
    this.zoom.set(Math.round(scale * 100) / 100);
    this.pan.set({x: 0, y: 0});
    this.manualView = false;
  }

  onWheel(event: WheelEvent) {
    event.preventDefault();
    if (event.ctrlKey || event.metaKey) {
      this.manualView = true;
      this.zoom.set(Math.min(1.6, Math.max(0.5, +(this.zoom() * (event.deltaY < 0 ? 1.1 : 0.9)).toFixed(2))));
      return;
    }
    this.manualView = true;
    this.pan.update(value => ({x: value.x - event.deltaX, y: value.y - event.deltaY}));
  }

  startPan(event: PointerEvent) {
    if (event.button !== 0) return;
    if ((event.target as HTMLElement).closest('.node-row, button, .canvas-toolbar, .zoombar')) return;
    this.manualView = true;
    this.panning.set(true);
    this.pointerId = event.pointerId;
    this.panOrigin = {x: this.pan().x, y: this.pan().y, left: event.clientX, top: event.clientY};
    (event.currentTarget as HTMLElement).setPointerCapture(event.pointerId);
  }

  movePan(event: PointerEvent) {
    if (!this.panning()) return;
    this.pan.set({
      x: this.panOrigin.x + event.clientX - this.panOrigin.left,
      y: this.panOrigin.y + event.clientY - this.panOrigin.top
    });
  }

  endPan(event: PointerEvent) {
    if (!this.panning()) return;
    this.panning.set(false);
    const element = event.currentTarget as HTMLElement;
    if (element.hasPointerCapture(this.pointerId)) element.releasePointerCapture(this.pointerId);
    this.pointerId = -1;
  }

  dragStart(index: number, event: DragEvent) {
    if (this.locked()) {
      event.preventDefault();
      return;
    }
    this.dragFrom.set(index);
    if (event.dataTransfer) {
      event.dataTransfer.effectAllowed = 'move';
      event.dataTransfer.setData('text/plain', String(index));
    }
  }

  dragOverCard(index: number, event: DragEvent) {
    if (this.dragFrom() === null) return;
    event.preventDefault();
    if (event.dataTransfer) event.dataTransfer.dropEffect = 'move';
    this.dropTarget.set(index);
  }

  dropOn(index: number, event: DragEvent) {
    event.preventDefault();
    const from = this.dragFrom();
    this.dragEnd();
    if (from === null || from === index) return;
    const rows = [...this.nodes()];
    const [moved] = rows.splice(from, 1);
    rows.splice(index, 0, moved);
    this.changed.emit(rows);
    this.choose(index);
  }

  dragEnd() {
    this.dragFrom.set(null);
    this.dropTarget.set(null);
  }

  readonly stepsOf = resolverSteps;

  add() {
    const list = this.nodes();
    let n = list.length + 1;
    while (list.some(node => node.node_name === 'node' + n)) n++;
    this.changed.emit([...list, newNode('node' + n)]);
    this.choose(list.length);
  }

  move(delta: number) {
    const rows = [...this.nodes()];
    const from = this.index();
    const to = from + delta;
    if (to < 0 || to >= rows.length) return;
    [rows[from], rows[to]] = [rows[to], rows[from]];
    this.changed.emit(rows);
    this.choose(to);
  }

  remove() {
    const rows = this.nodes().filter((_, i) => i !== this.index());
    this.changed.emit(rows);
    this.choose(Math.max(0, this.index() - 1));
  }

  patch(key: string, value: unknown) {
    if (this.locked()) return;
    const current = this.current();
    if (!current) return;
    const node = {...current, [key]: value};
    if (value === undefined) delete node[key];
    this.changed.emit(this.nodes().map((item, i) => i === this.index() ? node : item));
  }


  renameMapping(key: string, field: HTMLInputElement) {
    const next = field.value.trim();
    if (!next || this.mappings().some(row => row.key !== key && row.key === next)) {
      this.warning.set('目标字段不能为空或重复');
      field.value = key;
      return;
    }
    this.warning.set('');
    this.patch('simple_convert', Object.fromEntries(this.mappings().map(row => [row.key === key ? next : row.key,
      row.expression])));
  }

  addMapping() {
    let n = 1;
    while (this.mappings().some(row => row.key === 'field_' + n)) n++;
    this.patch('simple_convert', Object.fromEntries([...this.mappings().map(row => [row.key, row.expression]),
      ['field_' + n, '[id]']]));
  }

  removeMapping(key: string) {
    this.patch('simple_convert', Object.fromEntries(this.mappings()
      .filter(row => row.key !== key).map(row => [row.key, row.expression])));
  }

  setMappingMode(row: MappingRow, mode: string) {
    const form: MappingForm = {...row.form, mode: mode as MappingForm['mode']};
    if (form.mode === 'copy') form.source ||= 'id';
    if (form.mode === 'date') {
      form.source ||= 'id';
      form.pattern ||= 'yyyy-MM-dd HH:mm:ss';
    }
    if (form.mode === 'math') {
      form.left ||= 'id';
      form.right ||= '1';
    }
    if (form.mode === 'custom') form.expression ||= row.expression || '[id]';
    this.commitMapping(row, form);
  }

  updateMapping(row: MappingRow, patch: Partial<MappingForm>) {
    this.commitMapping(row, {...row.form, ...patch});
  }

  setMappingConstantType(row: MappingRow, type: string) {
    this.updateMapping(row, {constantType: type as MappingForm['constantType']});
  }

  private commitMapping(row: MappingRow, form: MappingForm) {
    const expression = mappingExpression(form);
    if (!expression) {
      this.warning.set('请补全字段名或表达式');
      return;
    }
    this.warning.set('');
    this.patch('simple_convert', Object.fromEntries(this.mappings()
      .map(item => [item.key, item.key === row.key ? expression : item.expression])));
  }

  addCondition() {
    this.filterForm.update(form => ({...form, conditions: [...form.conditions,
      {field: '', operator: '==', value: '', valueType: 'string'}]}));
  }

  updateCondition(index: number, patch: Partial<FilterCondition>) {
    const form = this.filterForm();
    const conditions = form.conditions.map((item, i) => i === index ? {...item, ...patch} : item);
    this.commitFilter({...form, conditions});
  }

  setConditionOperator(index: number, operator: string) {
    const valueType = ['contains', 'startsWith', 'endsWith', 'isNull', 'notNull'].includes(operator) ? 'string' : undefined;
    this.updateCondition(index, {operator, ...(valueType ? {valueType} : {})});
  }

  setConditionValueType(index: number, type: string) {
    this.updateCondition(index, {valueType: type as FilterCondition['valueType']});
  }

  removeCondition(index: number) {
    this.commitFilter({...this.filterForm(),
      conditions: this.filterForm().conditions.filter((_, i) => i !== index)});
  }

  setFilterLogic(value: string) {
    this.commitFilter({...this.filterForm(), logic: value === '||' ? '||' : '&&'});
  }

  private commitFilter(form: FilterForm) {
    this.filterForm.set(form);
    const expression = buildFilter(form) || undefined;
    this.lastFilter = expression;
    this.patch('filter', expression);
  }

  setFilterAdvanced(advanced: boolean) {
    if (!advanced) {
      const parsed = parseFilter(this.filterText());
      if (this.filterText() && !parsed) {
        this.warning.set('当前过滤表达式较复杂，无法转换为可视化条件，请继续使用高级表达式');
        return;
      }
      this.warning.set('');
      if (parsed) this.filterForm.set(parsed);
    }
    this.filterAdvancedState.set(advanced);
  }

  addLookup() {
    let n = 1;
    while (this.lookups().some(row => row.form.name === 'context' + n)) n++;
    const list = [...this.lookupItems(), {name: 'context' + n, expression: '[id]'}];
    this.patch('eval_context', list);
  }

  removeLookup(row: LookupRow) {
    this.patch('eval_context', this.lookupItems().filter((_, index) => index !== row.index));
  }

  setLookupMode(row: LookupRow, mode: string) {
    const form: LookupForm = {...row.form, mode: mode as LookupForm['mode']};
    if (form.mode === 'expression') form.expression ||= '[id]';
    if (form.mode === 'query' && !form.table) form.sql = selectSql(form);
    if (form.mode === 'sql' && !form.sql) form.sql = 'SELECT * FROM ';
    this.commitLookup(row, form);
  }

  updateLookup(row: LookupRow, patch: Partial<LookupForm>) {
    const form = {...row.form, ...patch};
    if (form.name && this.lookups().some(item => item.index !== row.index && item.form.name === form.name)) {
      this.warning.set('上下文变量名不能重复');
      return;
    }
    this.warning.set('');
    this.commitLookup(row, form);
  }

  private commitLookup(row: LookupRow, form: LookupForm) {
    const item: Record<string, unknown> = {...row.item};
    item['name'] = form.name;
    if (form.dataSource.trim()) item['data_source'] = form.dataSource.trim();
    else delete item['data_source'];
    if (form.onCondition.trim()) item['on_condition'] = form.onCondition.trim();
    else delete item['on_condition'];
    if (form.mode === 'expression') {
      item['expression'] = form.expression;
      delete item['sql'];
      item['type'] = form.resultType || 'map';
    } else {
      item['sql'] = form.mode === 'query' ? selectSql(form) : form.sql;
      item['type'] = form.resultType || 'map';
      delete item['expression'];
    }
    const list = this.lookupItems();
    list[row.index] = item;
    this.patch('eval_context', list);
  }

  private lookupItems(): Record<string, unknown>[] {
    const list = this.current()?.['eval_context'];
    if (!Array.isArray(list)) return [];
    return list.map(item => item && typeof item === 'object' && !Array.isArray(item)
      ? {...item as Record<string, unknown>} : {name: 'context', expression: '[id]'});
  }

  addSink(key: 'export_to_rdb' | 'export_to_mq' | 'export_to_http' | 'export_to_redis') {
    const defaults: Record<string, Sink> = {
      export_to_rdb: {method: 'upsert', upsert_strategy: 'find_then_write', target_data_source: 'master',
        target_schema: '', target_table: '', find_original: {match_fields: ['id']}, update: {match_fields: ['id']}, insert: {}},
      export_to_mq: {mq_type: 'kafka', mq_name: '', topic: ''},
      export_to_http: {url: '', method: 'POST', content_type: 'application/json', timeout_ms: 5000},
      export_to_redis: {key: '', command: 'set'}
    };
    this.patch(key, {...defaults[key]});
  }

  removeSink(key: string) {
    this.patch(key, undefined);
  }

  setSink(key: string, field: string, value: unknown) {
    const sink = this.object(this.current()?.[key]);
    this.patch(key, {...sink, [field]: value});
  }

  setSinkNumber(key: string, field: string, value: string) {
    const number = Number(value);
    if (value.trim() && Number.isFinite(number)) this.setSink(key, field, number);
    else this.removeSinkField(key, field);
  }

  removeSinkField(key: string, field: string) {
    const sink = {...this.object(this.current()?.[key])};
    delete sink[field];
    this.patch(key, sink);
  }

  setMatchFields(value: string) {
    const fields = value.split(/[,\s]+/).map(item => item.trim()).filter(Boolean);
    const database = this.object(this.current()?.['export_to_rdb']);
    const find = {...this.object(database['find_original']), match_fields: fields};
    const update = {...this.object(database['update']), match_fields: fields};
    this.patch('export_to_rdb', {...database, find_original: find, update});
  }

  setRdbStrategy(value: string) {
    const database = this.object(this.current()?.['export_to_rdb']);
    const next: Record<string, unknown> = {...database, upsert_strategy: value};
    if (value === 'native' && !Array.isArray(next['conflict_fields'])) {
      const fields = this.matchFields().split(/[,\s]+/).map(item => item.trim()).filter(Boolean);
      if (fields.length) next['conflict_fields'] = fields;
    }
    this.patch('export_to_rdb', next);
  }

  setConflictFields(value: string) {
    const fields = value.split(/[,\s]+/).map(item => item.trim()).filter(Boolean);
    const database = this.object(this.current()?.['export_to_rdb']);
    this.patch('export_to_rdb', {...database, conflict_fields: fields});
  }

  rdbSql(option: string): string {
    const sql = this.object(this.object(this.current()?.['export_to_rdb'])[option])['sql'];
    return typeof sql === 'string' ? sql : '';
  }

  setRdbSql(option: string, value: string) {
    const database = this.object(this.current()?.['export_to_rdb']);
    const nested = {...this.object(database[option])};
    if (value.trim()) nested['sql'] = value;
    else delete nested['sql'];
    this.patch('export_to_rdb', {...database, [option]: nested});
  }

  setHttpHeaders(value: string) {
    if (!value.trim()) return this.removeSinkField('export_to_http', 'headers');
    try {
      const headers = JSON.parse(value);
      if (!headers || typeof headers !== 'object' || Array.isArray(headers)) throw new Error('请求头必须是 JSON 对象');
      this.setSink('export_to_http', 'headers', headers);
      this.warning.set('');
    } catch {
      this.warning.set('请求头必须是合法的 JSON 对象');
    }
  }

  advancedValue(key: string): string {
    const value = this.current()?.[key];
    return value === undefined ? '' : JSON.stringify(value, null, 2);
  }

  setAdvancedJson(key: string, text: string) {
    if (!text.trim()) {
      this.advancedError.set('');
      this.patch(key, undefined);
      return;
    }
    try {
      this.patch(key, JSON.parse(text));
      this.advancedError.set('');
    } catch {
      this.advancedError.set(`${key} 不是合法的 JSON`);
    }
  }

  setOrder(text: string) {
    const order = text.split(',').map(item => item.trim()).filter(Boolean);
    this.patch('resolve_order', order.length ? order : undefined);
  }

  private sink(key: string): Sink | undefined {
    const value = this.current()?.[key];
    return value && typeof value === 'object' && !Array.isArray(value) ? value as Sink : undefined;
  }

  private object(value: unknown): Sink {
    return value && typeof value === 'object' && !Array.isArray(value) ? value as Sink : {};
  }
}
