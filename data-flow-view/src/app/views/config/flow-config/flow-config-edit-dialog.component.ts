import type {editor} from 'monaco-editor';
import {Component, effect, HostListener, inject, ChangeDetectionStrategy} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {HttpClient} from '@angular/common/http';
import {MAT_DIALOG_DATA, MatDialog, MatDialogRef} from '@angular/material/dialog';
import {EditorComponent, NGX_MONACO_EDITOR_CONFIG} from 'ngx-monaco-editor-v2';
import {EMPTY, filter, finalize, switchMap} from 'rxjs';
import {ConfirmDialogComponent} from '../../../dialog/confirm-dialog.component';
import {FlowConfig, FlowNode, newNode} from '../../../model/flow-config';
import {AppService} from '../../../service/app.service';
import {Draft, FlowEditorService} from '../../../service/flow-editor.service';
import {ThemeService} from '../../../service/theme.service';
import {IconComponent} from '../../../icon.component';
import {NodeDesignerComponent} from './node-designer.component';

function parseDocument(text: string): FlowConfig {
  const value = JSON.parse(text);
  if (!Array.isArray(value?.node_list) || value.node_list.some((node: unknown) =>
      !node || typeof node !== 'object' || Array.isArray(node))) {
    throw new Error('node_list 必须为节点对象数组');
  }
  return value;
}

export function parseFlow(text: string, originalId?: string): FlowConfig {
  const value = parseDocument(text);
  for (const field of ['_id', 'source', 'schema', 'name'] as const) {
    if (typeof value[field] !== 'string' || !/^\w+$/.test(value[field])) {
      throw new Error(`${field} 必须由字母、数字或下划线组成`);
    }
  }
  if (originalId && value._id !== originalId) throw new Error('已有数据流的 ID 不可修改');
  if (value.node_list.some(node => typeof node.node_name !== 'string' || !/^\w+$/.test(node.node_name))) {
    throw new Error('节点名称只能使用字母、数字或下划线');
  }
  return value;
}

export function exportFlow(flow: FlowConfig) {
  const url = URL.createObjectURL(new Blob([JSON.stringify(flow, null, 2)], {type:'application/json'}));
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = (flow._id || 'draft') + '.json';
  anchor.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

@Component({
  selector: 'app-flow-config-edit-dialog',
  imports: [FormsModule, EditorComponent, IconComponent, NodeDesignerComponent],
  providers: [{provide: NGX_MONACO_EDITOR_CONFIG, useValue: {baseUrl: location.origin + '/assets/monaco/min/vs'}}],
  templateUrl: './flow-config-edit-dialog.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './flow-config-edit-dialog.component.css'
})
export class FlowConfigEditDialogComponent {
  readonly data = inject<{flow?: FlowConfig; draft?: Draft; readOnly: boolean}>(MAT_DIALOG_DATA);
  private readonly ref = inject(MatDialogRef<FlowConfigEditDialogComponent>);
  readonly app = inject(AppService);
  private readonly service = inject(FlowEditorService);
  private readonly dialog = inject(MatDialog);
  private readonly http = inject(HttpClient);
  private readonly theme = inject(ThemeService);
  readonly options: editor.IStandaloneEditorConstructionOptions = {
    language: 'json', automaticLayout: true, formatOnPaste: true,
    minimap: {enabled: false}, readOnly: this.data.readOnly, wordWrap: 'on'
  };
  readonly initial = this.data.draft?.text ?? JSON.stringify(this.data.flow ?? {
    _id: '', source: '__default', schema: '__default', name: '__default', node_list: [newNode('node1')]
  }, null, 2);
  readonly fields = (['_id', 'source', 'schema', 'name'] as const).map(key => ({
    key, label: {_id: '数据流 ID', source: '数据源', schema: '数据库', name: '源表'}[key],
    values: key === '_id' ? [] : [...new Set(this.app.flows().map(flow => flow[key]))]
  }));
  editor?: editor.IStandaloneCodeEditor;
  editorContent = this.initial;
  metadata: FlowConfig | null = null;
  jsonMode = false;
  busy = false;
  locked = false;
  error = '';
  validated = false;
  readonly download = exportFlow;

  constructor() {
    this.onEdit(this.initial);
    this.jsonMode = !this.metadata;
    effect(() => {
      const theme = this.theme.theme() === 'dark' ? 'vs-dark' : 'vs';
      (window as any).monaco?.editor.setTheme(theme);
    });
  }

  initEditor(value: editor.IStandaloneCodeEditor) {
    this.editor = value;
    (window as any).monaco?.editor.setTheme(this.theme.theme() === 'dark' ? 'vs-dark' : 'vs');
  }

  onEdit(text: string) {
    this.editorContent = text;
    this.validated = false;
    this.error = '';
    try {
      this.metadata = parseDocument(text);
    } catch {
      this.metadata = null;
    }
  }

  changeField(key: string, value: string | FlowNode[]) {
    if (this.metadata) this.onEdit(JSON.stringify({...this.metadata, [key]: value}, null, 2));
  }

  setMode(json: boolean) {
    if (!json && !this.metadata) {
      this.error = '请先修正 JSON 语法并确保 node_list 是节点对象数组';
      return;
    }
    if (!json) this.editor = undefined;
    this.options.readOnly = this.locked || this.data.readOnly;
    this.jsonMode = json;
  }

  toggleLock() {
    this.locked = !this.locked;
    this.editor?.updateOptions({readOnly:this.locked});
  }

  async importFile(input: HTMLInputElement) {
    const file = input.files?.[0];
    if (!file || this.data.readOnly || this.busy) return;
    input.value = '';
    try {
      const text = await file.text();
      const config = parseDocument(text);
      if (this.data.flow && config._id !== this.data.flow._id) throw new Error('导入的 ID 与当前配置不一致');
      if (this.editorContent !== this.initial && !confirm('导入将覆盖当前编辑内容，继续吗？')) return;
      this.onEdit(JSON.stringify(config, null, 2));
      this.jsonMode = true;
    } catch (error) {
      this.error = this.app.errorText(error);
    }
  }

  stash() {
    const draft: Draft = {
      id: this.data.draft?.id ?? this.service.newDraftId(),
      name: this.metadata?._id || '未命名草稿',
      editing: this.data.flow?._id, original: JSON.stringify(this.data.flow), text: this.editorContent
    };
    if (this.service.store([draft, ...this.service.drafts().filter(d => d.id !== draft.id)])) {
      this.app.showSnackBar('已暂存到当前标签页，可在配置管理中继续编辑');
      this.ref.close();
    }
  }

  copy() {
    if (!this.metadata) return;
    this.ref.close();
    this.service.copy(this.metadata);
  }

  validate(save = false) {
    if (this.busy || (save && (this.locked || this.data.readOnly || this.app.state.readOnly()))) return;
    let config: FlowConfig;
    try {
      config = parseFlow(this.editorContent, this.data.flow?._id);
      if (save && !this.data.flow && this.app.flows().some(item => item._id === config._id)) {
        throw new Error('数据流 ID 已存在，请使用其他 ID');
      }
    } catch (error) {
      this.error = this.app.errorText(error);
      return;
    }
    this.busy = true;
    this.error = '';
    this.validated = false;
    this.editor?.updateOptions({readOnly:true});
    this.http.post<Record<string, string>>('/flow-config/validate', config).pipe(
      switchMap(errors => {
        this.error = Object.entries(errors).map(([key, message]) =>
          key.replace(/^root->/, '').replaceAll('->', '.') + ' · ' + message).join('\n');
        this.validated = !this.error;
        if (!save || this.error) return EMPTY;
        return this.dialog.open(ConfirmDialogComponent, {
          data: {title: '确认保存配置？', msg: JSON.stringify(config, null, 2)}
        }).afterClosed();
      }),
      filter(Boolean),
      switchMap(() => this.data.flow ? this.http.put('/flow-config', config) : this.http.post('/flow-config', config)),
      finalize(() => {
        this.busy = false;
        this.editor?.updateOptions({readOnly:this.locked || this.data.readOnly});
      })
    ).subscribe({
      next: () => {
        if (this.data.draft) this.service.remove(this.data.draft.id);
        this.app.refreshAllFlowConfigList();
        this.app.showSnackBar('配置已保存，请重新加载服务端配置使变更生效');
        this.ref.close();
      },
      error: error => this.error = this.app.errorText(error)
    });
  }

  @HostListener('document:keydown.escape')
  close() {
    if (this.busy || this.dialog.openDialogs.length > 1) return;
    if (this.editorContent === this.initial || this.data.readOnly) return this.ref.close();
    this.dialog.open(ConfirmDialogComponent, {
      data: {title: '放弃未保存的更改？', msg: '关闭后将丢失本次编辑内容。'}
    }).afterClosed().subscribe(ok => { if (ok) this.ref.close(); });
  }
}
