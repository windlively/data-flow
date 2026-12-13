import {DatePipe, JsonPipe} from '@angular/common';
import {Component, inject, signal, ChangeDetectionStrategy} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {MAT_DIALOG_DATA, MatDialog, MatDialogClose} from '@angular/material/dialog';
import {ConfirmDialogComponent} from '../../../dialog/confirm-dialog.component';
import {FlowConfig} from '../../../model/flow-config';
import {AppService} from '../../../service/app.service';
import {IconComponent} from '../../../icon.component';

interface Version {
  version: number;
  time: number;
  operator?: string;
  action: string;
  config?: FlowConfig;
}

@Component({
  selector: 'app-version-history',
  imports: [DatePipe, JsonPipe, MatDialogClose, IconComponent],
  template: `
    <section class="dialog-body">
      <div class="heading">
        <div><h2>配置版本</h2><p>{{data.flow._id}} · 新版本在前</p></div>
        <div class="actions">
          @if (data.readOnly) { <span class="readonly"><flow-icon name="lock"/>只读</span> }
          <button class="icon" mat-dialog-close aria-label="关闭"><flow-icon name="close"/></button>
        </div>
      </div>
      @if (error()) { <p class="error" role="alert">{{error()}}</p> }
      <div class="list">
        @for (item of versions(); track item.version; let index = $index) {
          <article>
            <div class="meta">
              <span class="badge" [attr.data-action]="item.action">{{action(item.action)}}</span>
              <b>#{{versions().length - index}}</b>
              <time>{{item.time | date:'yyyy-MM-dd HH:mm:ss'}}</time>
              <span class="operator">{{item.operator || '-'}}</span>
            </div>
            <div class="actions">
              <button class="text" (click)="preview.set(preview() === item.version ? undefined : item.version)">
                {{preview() === item.version ? '收起' : '查看配置'}}
              </button>
              @if (!data.readOnly) {
                <button class="text danger" (click)="rollback(item)" [disabled]="busy()">回滚到此版本</button>
              }
            </div>
            @if (preview() === item.version) { <pre>{{item.config | json}}</pre> }
          </article>
        } @empty {
          <div class="empty">{{loading() ? '正在读取版本…' : '暂无历史版本，保存配置后将在这里留下快照'}}</div>
        }
      </div>
    </section>
  `,
  changeDetection: ChangeDetectionStrategy.Eager,
  styles: [`
    :host { display:block; max-height:88dvh; overflow:auto; }
    .dialog-body { padding:22px; overflow-wrap:anywhere; }
    .heading { margin-bottom:16px; }
    .heading h2 { font-size:18px; }
    .heading p { font-size:12px; margin-top:4px; }
    .readonly { display:inline-flex; align-items:center; gap:5px; color:var(--muted); font-size:12px; }
    .readonly flow-icon { width:14px; height:14px; }
    .list article { border-top:1px solid var(--line); padding:14px 2px; }
    .meta { display:flex; align-items:center; gap:10px; flex-wrap:wrap; }
    .meta b { font:12px ui-monospace,monospace; color:var(--muted); }
    .meta time { font-size:12px; color:var(--muted); }
    .operator { margin-left:auto; font-size:12px; color:var(--muted); }
    .badge { padding:3px 10px; border-radius:999px; background:var(--surface-3); font-size:11.5px; font-weight:600; }
    [data-action=create] { background:var(--green-soft); color:var(--green); }
    [data-action=update] { background:var(--amber-soft); color:var(--amber); }
    [data-action=rollback] { background:var(--red-soft); color:var(--red); }
    article .actions { margin-top:6px; }
    pre { max-height:300px; overflow:auto; padding:13px; border-radius:12px; background:var(--surface-2); border:1px solid var(--line); margin-top:8px; }
  `]
})
export class VersionHistoryComponent {
  readonly data = inject<{flow: FlowConfig; readOnly: boolean}>(MAT_DIALOG_DATA);
  private readonly http = inject(HttpClient);
  private readonly app = inject(AppService);
  private readonly dialog = inject(MatDialog);
  readonly versions = signal<Version[]>([]);
  readonly loading = signal(true);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly preview = signal<number | undefined>(undefined);

  constructor() {
    this.load();
  }

  action(value: string) {
    return ({create: '创建', update: '更新', rollback: '回滚'} as Record<string, string>)[value] || value;
  }

  load() {
    this.loading.set(true);
    this.http.get<Version[]>(`/flow-config/${this.data.flow._id}/versions`).subscribe({
      next: value => {
        this.versions.set(value);
        this.loading.set(false);
      },
      error: reason => {
        this.error.set(this.app.errorText(reason));
        this.loading.set(false);
      }
    });
  }

  rollback(item: Version) {
    if (this.busy()) return;
    this.dialog.open(ConfirmDialogComponent, {
      data: {title: '回滚配置？', msg: `将 ${this.data.flow._id} 恢复到版本 #${item.version}，当前配置会先记录为新版本。`}
    }).afterClosed().subscribe(ok => {
      if (!ok) return;
      this.busy.set(true);
      this.error.set('');
      this.http.post(`/flow-config/${this.data.flow._id}/rollback/${item.version}`, {}).subscribe({
        next: () => {
          this.busy.set(false);
          this.app.refreshAllFlowConfigList();
          this.app.showSnackBar('配置已回滚，请重新加载服务端配置使变更生效');
          this.load();
        },
        error: reason => {
          this.busy.set(false);
          this.error.set(this.app.errorText(reason));
        }
      });
    });
  }
}
