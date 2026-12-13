import {Component, Input, ChangeDetectionStrategy} from '@angular/core';

const paths = {
  overview: 'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  topology: 'M8 3h8v5H8z M3 16h6v5H3z M15 16h6v5h-6z M12 8v4M6 16v-4h12v4',
  config: 'M3 6h4m4 0h10M7 4h4v4H7z M3 12h11m4 0h3M14 10h4v4h-4z M3 18h5m4 0h9M8 16h4v4H8z',
  monitor: 'M2 12h5l3-9 4 18 3-9h5',
  records: 'M5 3h10l4 4v14H5z M14 3v5h5M9 12h6m-6 4h6',
  search: 'M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 1 1 15 0M16 16l5 5',
  plus: 'M12 5v14M5 12h14',
  refresh: 'M20 10a8.3 8.3 0 0 0-14-4L3 9m0-5v5h5 M4 14a8.3 8.3 0 0 0 14 4l3-3m0 5v-5h-5',
  lock: 'M5 10h14v11H5z M8 10V7a4 4 0 0 1 8 0v3M12 15v2',
  server: 'M3 4h18v6H3z M3 14h18v6H3z M7 7h1m-1 10h1',
  arrow: 'M4 12h16m-6-6 6 6-6 6',
  more: 'M9 5l7 7-7 7',
  close: 'M6 6l12 12M6 18 18 6',
  menu: 'M4 6h16M4 12h16M4 18h16',
  layers: 'M12 3 2 8l10 5 10-5z M2 12l10 5 10-5 M2 16l10 5 10-5',
  clock: 'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0 M12 7v5l3 2',
  check: 'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0 M8 12l3 3 5-6',
  pause: 'M8 5v14M16 5v14',
  play: 'M6 4l13 8-13 8z',
  download: 'M12 3v12m-5-5 5 5 5-5M4 15v5h16v-5',
  upload: 'M12 15V3m-5 5 5-5 5 5M4 15v5h16v-5',
  copy: 'M9 9h12v12H9z M5 15H3V3h12v2',
  database: 'M4 6a8 3 0 1 0 16 0 8 3 0 1 0-16 0 M4 6v12a8 3 0 0 0 16 0V6M4 12a8 3 0 0 0 16 0',
  plug: 'M9 3v6M15 3v6M6 9h12v1a6 6 0 0 1-12 0z M12 16v5',
  code: 'M7 7l-5 5 5 5M17 7l5 5-5 5M14 4l-4 16',
  filter: 'M3 5h18l-7 8v5l-4 2v-7z',
  trash: 'M3 6h18M9 6V3h6v3M6 6l1 15h10l1-15M10 10v6m4-6v6',
  up: 'M5 14l7-7 7 7',
  down: 'M5 10l7 7 7-7',
  bolt: 'M14 2 4 14h7l-1 8 10-12h-7z',
  expand: 'M9 4H4v5m11-5h5v5M4 15v5h5m11-5v5h-5',
  edit: 'M4 16 16 4l4 4L8 20H4z M13 7l4 4',
  collapse: 'M3 4h18v16H3z M9 4v16 M16 9l-3 3 3 3',
  shield: 'M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z M9 12l2 2 4-4',
  moon: 'M20 14a8 8 0 1 1-10-10 7 7 0 0 0 10 10z',
  sun: 'M12 8a4 4 0 1 0 0 8 4 4 0 1 0 0-8z M12 2v2m0 16v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4',
  sparkle: 'M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z M19 16l.8 2.2L22 19l-2.2.8L19 22l-.8-2.2L16 19l2.2-.8z',
  alert: 'M12 9v4m0 4h.01M10.3 3.9L1.8 18.5a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z',
  dashboard: 'M3 3h8v10H3z M13 3h8v6h-8z M13 11h8v10h-8z M3 15h8v6H3z'
};
export type IconName = keyof typeof paths;

@Component({
  selector: 'flow-icon',
  template: `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"
    stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path [attr.d]="paths[name]" /></svg>`,
  changeDetection: ChangeDetectionStrategy.Eager,
  styles: [':host {display:inline-flex; width:18px; height:18px; flex:none} svg {width:100%;height:100%}']
})
export class IconComponent {
  @Input({required:true}) name!: IconName;
  readonly paths = paths;
}
