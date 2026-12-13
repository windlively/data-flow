import {Component, inject, signal, ChangeDetectionStrategy} from '@angular/core';
import {FormsModule} from '@angular/forms';
import {HttpClient} from '@angular/common/http';
import {MAT_DIALOG_DATA, MatDialogRef} from '@angular/material/dialog';
import {AppService} from '../../service/app.service';
import {IconComponent} from '../../icon.component';
import {
  DATA_SOURCE_TYPES,
  DataSourceDefinition,
  DataSourceSaveResult,
  DataSourceTestResult,
  dataSourceType,
  defaultProperties
} from '../../model/datasource';

export interface DatasourceDialogData {
  source?: DataSourceDefinition;
}

interface SshFields {
  host: string;
  port: string;
  username: string;
  auth: 'key' | 'password';
  password: string;
  privateKey: string;
  passphrase: string;
}

const NAME_PATTERN = /^[A-Za-z0-9_.-]{1,64}$/;

@Component({
  selector: 'app-datasource-edit-dialog',
  imports: [FormsModule, IconComponent],
  templateUrl: './datasource-edit-dialog.component.html',
  changeDetection: ChangeDetectionStrategy.Eager,
  styleUrl: './datasource-edit-dialog.component.css'
})
export class DatasourceEditDialogComponent {
  readonly data = inject<DatasourceDialogData>(MAT_DIALOG_DATA);
  private readonly ref = inject(MatDialogRef<DatasourceEditDialogComponent>);
  private readonly http = inject(HttpClient);
  private readonly app = inject(AppService);

  readonly types = DATA_SOURCE_TYPES;
  readonly meta = dataSourceType;
  readonly editing = !!this.data.source;
  readonly testing = signal(false);
  readonly saving = signal(false);
  readonly result = signal<DataSourceTestResult | null>(null);
  readonly error = signal('');

  name = this.data.source?.name ?? '';
  type = this.data.source?.type ?? 'mysql';
  description = this.data.source?.description ?? '';
  enabled = this.data.source?.enabled ?? true;
  values: Record<string, string> = {
    ...defaultProperties(this.type),
    ...(this.data.source?.properties ?? {})
  };
  sshEnabled = !!this.data.source?.sshHost;
  ssh: SshFields = {
    host: this.data.source?.sshHost ?? '',
    port: this.data.source?.sshPort ?? '22',
    username: this.data.source?.sshUsername ?? '',
    auth: this.data.source?.sshAuth === 'password' ? 'password' : 'key',
    password: this.data.source?.sshPassword ?? '',
    privateKey: this.data.source?.sshPrivateKey ?? '',
    passphrase: this.data.source?.sshPassphrase ?? ''
  };

  get spec() {
    return dataSourceType(this.type);
  }

  choose(type: string) {
    if (this.editing || this.saving()) return;
    this.type = type;
    this.values = defaultProperties(type);
    this.result.set(null);
    this.error.set('');
  }

  test() {
    if (this.testing() || this.saving()) return;
    const error = this.validate(true);
    if (error) {
      this.error.set(error);
      return;
    }
    this.error.set('');
    this.testing.set(true);
    this.http.post<DataSourceTestResult>('/datasources/test', this.payload()).subscribe({
      next: result => {
        this.result.set(result);
        this.testing.set(false);
      },
      error: reason => {
        this.result.set({ok: false, latencyMs: 0, message: this.app.errorText(reason)});
        this.testing.set(false);
      }
    });
  }

  save() {
    if (this.saving()) return;
    const error = this.validate(true);
    if (error) {
      this.error.set(error);
      return;
    }
    this.error.set('');
    this.saving.set(true);
    const payload = this.payload();
    const request = this.editing
      ? this.http.put<DataSourceSaveResult>(`/datasources/${encodeURIComponent(payload.name)}`, payload)
      : this.http.post<DataSourceSaveResult>('/datasources', payload);
    request.subscribe({
      next: result => this.ref.close(result),
      error: reason => {
        this.error.set(this.app.errorText(reason));
        this.saving.set(false);
      }
    });
  }

  close() {
    if (!this.saving()) this.ref.close();
  }

  private validate(checkName: boolean): string {
    if (checkName) {
      const name = this.name.trim();
      if (!name) return '请填写连接名称';
      if (!NAME_PATTERN.test(name)) return '名称只能包含字母、数字、下划线、中划线和点，长度 1-64';
      if (name === 'master') return 'master 为内置数据源名称，不可占用';
    }
    const missing = this.spec.fields.filter(field => field.required && !(this.values[field.key] ?? '').trim());
    if (missing.length) return `请填写 ${missing.map(field => field.label).join('、')}`;
    if (this.sshEnabled) {
      if (!this.ssh.host.trim()) return '请填写 SSH 主机';
      const port = Number((this.ssh.port || '').trim() || '22');
      if (!Number.isInteger(port) || port < 1 || port > 65535) return 'SSH 端口必须在 1-65535 之间';
      if (!this.ssh.username.trim()) return '请填写 SSH 用户名';
      if (this.ssh.auth === 'password') {
        if (!this.ssh.password.trim()) return '请填写 SSH 密码';
      } else if (!this.ssh.privateKey.trim()) {
        return '请粘贴 SSH 私钥';
      }
    }
    return '';
  }

  private payload(): DataSourceDefinition {
    const properties: Record<string, string> = {};
    for (const field of this.spec.fields) {
      properties[field.key] = (this.values[field.key] ?? '').trim();
    }
    const payload: DataSourceDefinition = {
      name: this.name.trim(),
      type: this.type,
      description: this.description.trim(),
      enabled: this.enabled,
      properties
    };
    if (this.sshEnabled) {
      payload.sshHost = this.ssh.host.trim();
      payload.sshPort = (this.ssh.port || '').trim() || '22';
      payload.sshUsername = this.ssh.username.trim();
      payload.sshAuth = this.ssh.auth;
      payload.sshPassword = this.ssh.auth === 'password' ? this.ssh.password.trim() : '';
      payload.sshPrivateKey = this.ssh.auth === 'key' ? this.ssh.privateKey.trim() : '';
      payload.sshPassphrase = this.ssh.auth === 'key' ? this.ssh.passphrase.trim() : '';
    }
    return payload;
  }
}
