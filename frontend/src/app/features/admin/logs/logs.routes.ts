import { Routes } from '@angular/router';

/**
 * Admin → Logs (docs/features/logs.md). Mounted under `/admin`, so the administrator guard on the
 * parent covers it. Everything the screen needs lives in this folder.
 */
export const LOGS_ROUTES: Routes = [
  {
    path: '',
    title: 'title.logs',
    loadComponent: () => import('./pages/logs.page').then((m) => m.LogsPage),
  },
];
