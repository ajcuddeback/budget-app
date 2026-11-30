import { Routes } from '@angular/router';

export const ASSETS_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/assets.page').then((m) => m.AssetsPage),
  },
];

export const NET_WORTH_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/net-worth.page').then((m) => m.NetWorthPage),
  },
];
