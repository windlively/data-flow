import {inject, Injectable, signal} from '@angular/core';

type Theme = 'light' | 'dark';

@Injectable({providedIn: 'root'})
export class ThemeService {
  private readonly key = 'data-flow.theme';
  readonly theme = signal<Theme>(this.load());

  constructor() {
    this.apply(this.theme());
  }

  toggle() {
    this.theme.update(value => value === 'light' ? 'dark' : 'light');
    localStorage.setItem(this.key, this.theme());
    this.apply(this.theme());
  }

  private load(): Theme {
    const saved = localStorage.getItem(this.key);
    return saved === 'dark' ? 'dark' : 'light';
  }

  private apply(theme: Theme) {
    document.documentElement.dataset.theme = theme;
  }
}
