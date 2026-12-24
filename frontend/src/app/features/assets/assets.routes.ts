import { Routes } from '@angular/router';

export const ASSETS_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/assets.page').then((m) => m.AssetsPage),
  },
  {
    path: ':id/entries',
    loadComponent: () => import('./pages/metal-entries.page').then((m) => m.MetalEntriesPage),
  },
  {
    path: ':id/holdings',
    loadComponent: () =>
      import('./pages/investment-holdings.page').then((m) => m.InvestmentHoldingsPage),
  },
  {
    path: ':id/values',
    loadComponent: () => import('./pages/value-entries.page').then((m) => m.ValueEntriesPage),
  },
];

export const NET_WORTH_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/net-worth.page').then((m) => m.NetWorthPage),
  },
];
