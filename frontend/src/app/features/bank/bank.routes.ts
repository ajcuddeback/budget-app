import { Routes } from '@angular/router';

export const BANK_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/connections.page').then((m) => m.BankConnectionsPage),
  },
  // Needs you lists more than the bank's questions now; the old address still opens it.
  { path: 'questions', pathMatch: 'full', redirectTo: '/needs-you' },
  {
    path: ':id/accounts',
    title: 'bank.linkAccounts',
    loadComponent: () => import('./pages/link-accounts.page').then((m) => m.LinkAccountsPage),
  },
];
