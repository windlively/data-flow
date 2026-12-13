import {Component, computed, HostListener, inject, OnInit, signal, ChangeDetectionStrategy} from '@angular/core';
import {Router, RouterLink, RouterLinkActive, RouterOutlet} from '@angular/router';
import {MatDialog, MatDialogClose} from '@angular/material/dialog';
import {AppService} from './service/app.service';
import {IconComponent, IconName} from './icon.component';
import {FlowEditorService} from './service/flow-editor.service';
import {ThemeService} from './service/theme.service';

const navigation: {path: string; label: string; icon: IconName; group?: string}[] = [
  {path: '/overview', label: '运行概览', icon: 'overview', group: '工作空间'},
  {path: '/dashboard', label: '数据大盘', icon: 'dashboard'},
  {path: '/flow-list', label: '数据流拓扑', icon: 'topology'},
  {path: '/config', label: '配置管理', icon: 'config'},
  {path: '/executions', label: '执行记录', icon: 'records', group: '运行分析'},
  {path: '/monitor', label: '集群监控', icon: 'monitor'},
  {path: '/datasources', label: '数据源管理', icon: 'plug', group: '接入治理'},
  {path: '/connectors', label: '接入管理', icon: 'database'},
  {path: '/audit', label: '操作审计', icon: 'shield'}
];

@Component({
  imports: [MatDialogClose, IconComponent, RouterLink],
  template: `
    <div class="palette">
      <label class="actions"><flow-icon name="search" />
        <input #input type="search" placeholder="搜索页面、数据流、节点或源表" aria-label="快速搜索"
               (input)="term.set(input.value)" (keydown.enter)="go()">
        <button mat-dialog-close>Esc</button>
      </label>
      @for (item of results(); track item.path + item.title) {
        <a [routerLink]="item.path" [queryParams]="item.params" mat-dialog-close>
          <flow-icon [name]="item.icon" />{{item.title}} <small>{{item.hint}}</small>
        </a>
      } @empty { <div class="empty">未找到匹配项</div> }
    </div>`,
  changeDetection: ChangeDetectionStrategy.Eager,
  styles: [`
    .palette { padding: 14px; overflow: auto; }
    label { padding: 5px 8px 14px; margin-bottom: 6px; border-bottom: 1px solid var(--line); }
    input { flex: 1; min-width: 0; border: 0; outline: 0; font-size: 16px; background: transparent; color: var(--ink); }
    button { border: 1px solid var(--line); border-radius: 8px; background: var(--surface-2); color: var(--muted); padding: 3px 8px; font-size: 12px; }
    a { display: flex; align-items: center; padding: 12px; gap: 12px; border-radius: 10px; overflow-wrap: anywhere; }
    a:hover, a:focus { background: var(--surface-2); color: var(--ink); }
    small { margin-left: auto; color: var(--faint); }
  `]
})
class SearchDialog {
  private readonly app = inject(AppService);
  private readonly router = inject(Router);
  private readonly dialogs = inject(MatDialog);
  readonly term = signal('');
  readonly results = computed(() => {
    const term = this.term().toLowerCase().trim();
    const pages = navigation.filter(item => item.label.includes(term))
      .map(item => ({...item, title: item.label, hint: '页面', params: {}}));
    const matches = this.app.flows().filter(flow =>
      [flow._id, flow.source, flow.schema, flow.name, ...flow.node_list.map(node => node.node_name)]
        .some(key => key.toLowerCase().includes(term)));
    return [...pages, ...matches.slice(0, 30).map(flow => ({title: flow._id, icon: 'topology' as const,
      path: '/flow-list', params: {flow: flow._id}, hint: flow.schema + '.' + flow.name}))];
  });
  go() {
    const first = this.results()[0];
    if (first) {
      this.dialogs.closeAll();
      this.router.navigate([first.path], {queryParams: first.params});
    }
  }
}

@Component({
  selector: 'app-root',
  imports: [RouterLink, RouterLinkActive, RouterOutlet, IconComponent],
  templateUrl: './app.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './app.component.css'
})
export class AppComponent implements OnInit {
  readonly app = inject(AppService);
  readonly editor = inject(FlowEditorService);
  readonly theme = inject(ThemeService);
  readonly links = navigation;
  private readonly dialog = inject(MatDialog);
  collapsed = false;
  mobileOpen = false;

  ngOnInit() {
    this.app.refreshAllFlowConfigList();
  }

  @HostListener('document:keydown', ['$event'])
  shortcut(event: KeyboardEvent) {
    if (event.key === 'Escape') this.mobileOpen = false;
    if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k' && !this.dialog.openDialogs.length) {
      event.preventDefault();
      this.search();
    }
  }

  search() {
    this.dialog.open(SearchDialog, {width: '560px', maxWidth: '95vw', maxHeight: '75dvh', ariaLabel: '快速搜索'});
  }
}
