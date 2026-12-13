import {Component, inject, OnInit, ChangeDetectionStrategy} from '@angular/core';
import {HttpClient} from '@angular/common/http';
import {forkJoin} from 'rxjs';
import {provideEchartsCore} from 'ngx-echarts';
import {StatisticsTemplateComponent} from './statistics-template.component';
import {AppService} from '../../service/app.service';

@Component({
  selector: 'app-monitor',
  imports: [StatisticsTemplateComponent],
  providers: [provideEchartsCore({echarts: () => import('./charts')})],
  styleUrl: './monitor.component.css',
  changeDetection: ChangeDetectionStrategy.Eager,
  templateUrl: './monitor.component.html'
})
export class MonitorComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly app = inject(AppService);
  readonly cluster = {name: '__all', active: true};
  instances: {name: string; active: boolean}[] = [];
  selected = this.cluster;
  loading = false;

  ngOnInit(): void {
    this.getInstanceList();
  }

  getInstanceList(): void {
    if (this.loading) return;
    this.loading = true;
    forkJoin({
      all: this.http.get<string[]>('/monitor/all-instance'),
      active: this.http.get<string[]>('/monitor/active-instance')
    }).subscribe({
      next: ({all, active}) => {
        const online = new Set(active);
        this.instances = [...new Set([...active, ...all])].map(name => ({name, active: online.has(name)}));
        this.selected = this.instances.find(i => i.name === this.selected.name) ?? this.cluster;
        this.loading = false;
      },
      error: error => {
        this.app.showSnackBar(this.app.errorText(error));
        this.loading = false;
      }
    });
  }
}
