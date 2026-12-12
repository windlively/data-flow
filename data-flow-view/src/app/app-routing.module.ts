import {Routes} from '@angular/router';

export const routes: Routes = [
  {path: 'overview', title: '运行概览 · Data Flow',
    loadComponent: () => import('./views/overview/overview.component').then(m => m.OverviewComponent)},
  {path: 'dashboard', title: '数据大盘 · Data Flow',
    loadComponent: () => import('./views/dashboard/dashboard.component').then(m => m.DashboardComponent)},
  {path: 'executions', title: '执行记录 · Data Flow',
    loadComponent: () => import('./views/executions/executions.component').then(m => m.ExecutionsComponent)},
  {path: 'flow-list', title: '数据流拓扑 · Data Flow',
    loadComponent: () => import('./views/flow-list/flow-list.component').then(m => m.FlowListComponent)},
  {path: 'config', title: '配置管理 · Data Flow',
    loadComponent: () => import('./views/config/flow-config/flow-config.component').then(m => m.FlowConfigComponent)},
  {path: 'monitor', title: '集群监控 · Data Flow',
    loadComponent: () => import('./views/monitor/monitor.component').then(m => m.MonitorComponent)},
  {path: 'connectors', title: '接入管理 · Data Flow',
    loadComponent: () => import('./views/connectors/connectors.component').then(m => m.ConnectorsComponent)},
  {path: 'datasources', title: '数据源管理 · Data Flow',
    loadComponent: () => import('./views/datasources/datasources.component').then(m => m.DatasourcesComponent)},
  {path: 'audit', title: '操作审计 · Data Flow',
    loadComponent: () => import('./views/audit/audit.component').then(m => m.AuditComponent)},
  {path: '**', redirectTo: 'overview'}
];
