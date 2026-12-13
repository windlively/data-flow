import {DatePipe} from '@angular/common';
import {Component, computed, inject, OnInit, signal, ChangeDetectionStrategy} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {HttpClient} from '@angular/common/http';
import {MatDialog} from '@angular/material/dialog';
import {AppService} from '../../service/app.service';
import {IconComponent} from '../../icon.component';
import {ConfirmDialogComponent} from '../../dialog/confirm-dialog.component';
import {
  DATA_SOURCE_TYPES,
  DataSourceDefinition,
  DataSourceItem,
  DataSourceList,
  DataSourceSaveResult,
  DataSourceTestResult,
  dataSourceType
} from '../../model/datasource';
import {DatasourceEditDialogComponent} from './datasource-edit-dialog.component';

type StatusTone = 'ok' | 'off' | 'fail';

@Component({
  selector: 'app-datasources',
  imports: [FormsModule, DatePipe, IconComponent],
  templateUrl: './datasources.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './datasources.component.css'
})
export class DatasourcesComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly app = inject(AppService);
  private readonly dialog = inject(MatDialog);

  readonly data = signal<DataSourceList | null>(null);
  readonly loading = signal(false);
  readonly error = signal('');
  readonly term = signal('');
  readonly typeFilter = signal('all');
  readonly testing = signal<string | null>(null);
  readonly types = DATA_SOURCE_TYPES;
  readonly meta = dataSourceType;

  readonly managed = computed(() => this.data()?.managed ?? []);
  readonly builtIn = computed(() => this.data()?.builtIn ?? []);
  readonly writable = computed(() => this.data()?.writable ?? false);
  readonly running = computed(() => this.managed().filter(item => item.enabled && item.applied).length);
  readonly attention = computed(() => this.managed()
    .filter(item => !!item.error || (item.enabled && !item.applied)).length);

  readonly filters = computed(() => {
    const counts: Record<string, number> = {all: this.managed().length};
    for (const item of this.managed()) {
      counts[item.type] = (counts[item.type] ?? 0) + 1;
    }
    return [
      {type: 'all', label: '全部', count: counts['all']},
      ...this.types.map(spec => ({type: spec.type, label: spec.label, count: counts[spec.type] ?? 0}))
    ];
  });

  readonly visible = computed(() => {
    const term = this.term().trim().toLowerCase();
    const type = this.typeFilter();
    return this.managed().filter(item => {
      if (type !== 'all' && item.type !== type) return false;
      if (!term) return true;
      return [item.name, item.description ?? '', this.address(item), item.type]
        .some(value => value.toLowerCase().includes(term));
    });
  });

  ngOnInit() {
    this.load();
  }

  load() {
    if (this.loading()) return;
    this.loading.set(true);
    this.error.set('');
    this.http.get<DataSourceList>('/datasources').subscribe({
      next: data => {
        this.data.set(data);
        this.loading.set(false);
      },
      error: reason => {
        this.error.set(this.app.errorText(reason));
        this.loading.set(false);
      }
    });
  }

  address(item: DataSourceItem): string {
    return this.meta(item.type).summary(item.properties ?? {});
  }

  status(item: DataSourceItem): {text: string; tone: StatusTone} {
    if (item.builtIn) return {text: '运行中', tone: 'ok'};
    if (item.error) return {text: '接入失败', tone: 'fail'};
    if (!item.enabled) return {text: '已停用', tone: 'off'};
    if (item.applied) return {text: '运行中', tone: 'ok'};
    return {text: '未接入', tone: 'fail'};
  }

  openCreate() {
    if (!this.writable()) return;
    this.openDialog();
  }

  openEdit(item: DataSourceItem) {
    if (!this.writable()) return;
    this.http.get<DataSourceDefinition>(`/datasources/${encodeURIComponent(item.name)}`).subscribe({
      next: source => this.openDialog(source),
      error: reason => this.app.showSnackBar(this.app.errorText(reason))
    });
  }

  testSaved(item: DataSourceItem) {
    if (this.testing()) return;
    this.testing.set(item.name);
    this.http.post<DataSourceTestResult>(`/datasources/${encodeURIComponent(item.name)}/test`, {}).subscribe({
      next: result => {
        this.testing.set(null);
        this.app.showSnackBar(result.ok
          ? `连接成功 · ${result.latencyMs} ms`
          : `测试失败：${result.message}`);
      },
      error: reason => {
        this.testing.set(null);
        this.app.showSnackBar(this.app.errorText(reason));
      }
    });
  }

  remove(item: DataSourceItem) {
    if (!this.writable()) return;
    this.dialog.open(ConfirmDialogComponent, {
      data: {
        title: '删除数据源？',
        msg: `确认删除连接「${item.name}」？\n删除后会从运行时移除，仍在引用该名称的数据流将无法连接。`
      }
    }).afterClosed().subscribe(confirmed => {
      if (!confirmed) return;
      this.http.delete<number>(`/datasources/${encodeURIComponent(item.name)}`).subscribe({
        next: count => {
          this.app.showSnackBar(count ? `已删除连接 ${item.name}` : `连接 ${item.name} 不存在`);
          this.load();
        },
        error: reason => this.app.showSnackBar(this.app.errorText(reason))
      });
    });
  }

  private openDialog(source?: DataSourceDefinition) {
    this.dialog.open(DatasourceEditDialogComponent, {
      data: source ? {source} : {},
      width: '700px',
      maxWidth: 'calc(100vw - 24px)',
      maxHeight: '92vh',
      ariaLabel: source ? '编辑数据源' : '新增数据源'
    }).afterClosed().subscribe((result: DataSourceSaveResult | undefined) => {
      if (!result) return;
      this.app.showSnackBar(result.message);
      this.load();
    });
  }
}
