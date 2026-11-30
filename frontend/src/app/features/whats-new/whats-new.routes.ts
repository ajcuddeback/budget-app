import { Routes } from '@angular/router';

export const WHATS_NEW_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/whats-new.page').then((m) => m.WhatsNewPage),
  },
];
