import { Routes } from '@angular/router';

export const ADMIN_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/admin.page').then((m) => m.AdminPage),
  },
  {
    // System health (ADR-0070). Under /admin, so the administrator guard on the parent covers it.
    path: 'health',
    title: 'title.systemHealth',
    loadComponent: () => import('./pages/system-health.page').then((m) => m.SystemHealthPage),
  },
];
