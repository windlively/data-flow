import {inject, Injectable, signal} from '@angular/core';
import {MatDialog} from '@angular/material/dialog';
import {AppService} from './app.service';
import {FlowConfig} from '../model/flow-config';

export interface Draft {
  id: string;
  name: string;
  text: string;
  editing?: string;
  original?: string;
}

@Injectable({providedIn:'root'})
export class FlowEditorService {
  private readonly app = inject(AppService);
  private readonly dialog = inject(MatDialog);
  private readonly storageKey = 'data-flow.drafts.v1';
  readonly drafts = signal<Draft[]>(this.load());

  newDraftId(): string {
    return crypto.getRandomValues(new Uint32Array(4)).join('-');
  }

  private load(): Draft[] {
    try {
      const saved: Draft[] = JSON.parse(sessionStorage.getItem(this.storageKey) || '[]');
      return Array.isArray(saved) ? saved.filter(d => d?.id && typeof d.text === 'string') : [];
    } catch {
      return [];
    }
  }

  store(drafts: Draft[]): boolean {
    try {
      sessionStorage.setItem(this.storageKey, JSON.stringify(drafts));
      this.drafts.set(drafts);
      return true;
    } catch {
      this.app.showSnackBar('浏览器无法暂存草稿，请使用导出功能');
      return false;
    }
  }

  remove(id: string) {
    return this.store(this.drafts().filter(draft => draft.id !== id));
  }

  async open(flow?: FlowConfig, draft?: Draft) {
    const {FlowConfigEditDialogComponent} = await import('../views/config/flow-config/flow-config-edit-dialog.component');
    this.dialog.open(FlowConfigEditDialogComponent, {
      width: '1360px', maxWidth: '96vw', height: '90dvh', disableClose: true, autoFocus: false,
      ariaLabel: '数据流设计器', data: {flow, draft, readOnly: !!flow && this.app.state.readOnly() && !draft}
    });
  }

  resume(draft: Draft) {
    const flow = this.app.flows().find(item => item._id === draft.editing);
    if (draft.editing && (!flow || JSON.stringify(flow) !== draft.original)) {
      this.app.showSnackBar('服务端配置已变化，草稿将作为新配置打开，请另取 ID');
      return this.open(undefined, {...draft, editing: undefined, original: undefined});
    }
    return this.open(flow, draft);
  }

  copy(flow: FlowConfig) {
    const id = flow._id + '_copy';
    let name = id;
    let index = 2;
    while (this.app.flows().some(existing => existing._id === name)) name = id + index++;
    return this.open(undefined, {id: this.newDraftId(), name, text: JSON.stringify({...flow, _id: name}, null, 2)});
  }
}
