import {AfterViewInit, Component, effect, inject, ViewChild, ChangeDetectionStrategy} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {SelectionModel} from '@angular/cdk/collections';
import {MatDialog} from '@angular/material/dialog';
import {MatTableDataSource, MatTableModule} from '@angular/material/table';
import {MatSort, MatSortModule} from '@angular/material/sort';
import {MatPaginator, MatPaginatorIntl, MatPaginatorModule} from '@angular/material/paginator';
import {filter, switchMap} from 'rxjs';
import {FlowConfig} from '../../../model/flow-config';
import {AppService} from '../../../service/app.service';
import {FlowEditorService, Draft} from '../../../service/flow-editor.service';
import {RouterLink} from '@angular/router';
import {ConfirmDialogComponent} from '../../../dialog/confirm-dialog.component';

function paginatorLabels(): MatPaginatorIntl {
  const labels = new MatPaginatorIntl();
  labels.itemsPerPageLabel = '每页条数';
  labels.nextPageLabel = '下一页';
  labels.previousPageLabel = '上一页';
  labels.firstPageLabel = '首页';
  labels.lastPageLabel = '末页';
  labels.getRangeLabel = (page, size, length) =>
    length ? `${page * size + 1}–${Math.min((page + 1) * size, length)} / ${length}` : '共 0 条';
  return labels;
}

@Component({
  providers: [{provide: MatPaginatorIntl, useFactory: paginatorLabels}],
  selector: 'app-flow-config',
  imports: [RouterLink, MatTableModule, MatSortModule, MatPaginatorModule],
  templateUrl: './flow-config.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './flow-config.component.css'
})
export class FlowConfigComponent implements AfterViewInit {
  readonly app = inject(AppService);
  readonly editor = inject(FlowEditorService);
  private readonly dialog = inject(MatDialog);
  private readonly http = inject(HttpClient);
  readonly columns = [
    {field: '_id', label: '数据流 ID'}, {field: 'source', label: '数据源'},
    {field: 'schema', label: '数据库'}, {field: 'name', label: '源表'}
  ];
  readonly displayed = [...this.columns.map(c => c.field), 'operation'];
  readonly editable = ['select', ...this.displayed];
  readonly dataSource = new MatTableDataSource<FlowConfig>();
  readonly selection = new SelectionModel<FlowConfig>(true);
  @ViewChild(MatPaginator) paginator!: MatPaginator;
  @ViewChild(MatSort) sort!: MatSort;

  constructor() {
    effect(() => {
      this.dataSource.data = this.app.flows();
      this.selection.clear();
    });
  }

  ngAfterViewInit(): void {
    this.dataSource.paginator = this.paginator;
    this.dataSource.sort = this.sort;
  }

  applyFilter(value: string): void {
    this.selection.clear();
    this.dataSource.filter = value.trim().toLowerCase();
    this.paginator.firstPage();
  }

  isAllSelected(): boolean {
    return this.selection.hasValue() && this.selection.selected.length === this.dataSource.filteredData.length;
  }

  masterToggle(): void {
    if (this.isAllSelected()) this.selection.clear();
    else this.selection.select(...this.dataSource.filteredData);
  }

  deleteFlows(flows: FlowConfig[]): void {
    if (!flows.length || this.app.state.readOnly()) return;
    const flowIds = flows.map(flow => flow._id);
    this.dialog.open(ConfirmDialogComponent, {
      data: {title: '确认删除以下数据流？', msg: flowIds.join('\n')}
    }).afterClosed().pipe(
      filter(Boolean),
      switchMap(() => this.http.delete<number>('/flow-config', {params: {flowIds}}))
    ).subscribe({
      next: count => {
        this.app.showSnackBar(`已删除 ${count} 条配置，请重新加载服务端配置使变更生效`);
        this.app.refreshAllFlowConfigList();
      },
      error: error => this.app.showSnackBar(this.app.errorText(error))
    });
  }

  reloadServerFlow(): void {
    this.http.get<number>('/flow-config/reload').subscribe({
      next: () => this.app.showSnackBar('已发送重新加载请求'),
      error: error => this.app.showSnackBar(this.app.errorText(error))
    });
  }

  removeDraft(draft: Draft) {
    this.dialog.open(ConfirmDialogComponent, {
      data: {title: '删除本地草稿？', msg: draft.name}
    }).afterClosed().subscribe(ok => { if (ok) this.editor.remove(draft.id); });
  }

  async openVersions(flow: FlowConfig) {
    const {VersionHistoryComponent} = await import('./version-history.component');
    this.dialog.open(VersionHistoryComponent, {
      data: {flow, readOnly: this.app.state.readOnly()},
      width: '720px', maxWidth: '95vw', maxHeight: '92dvh', ariaLabel: '配置版本'
    });
  }
}
