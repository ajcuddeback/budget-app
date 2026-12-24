import { Routes } from '@angular/router';

export const BANK_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/connections.page').then((m) => m.BankConnectionsPage),
  },
  {
    path: 'questions',
    title: 'bank.questions.title',
    loadComponent: () => import('./pages/questions.page').then((m) => m.BankQuestionsPage),
  },
  {
    path: ':id/accounts',
    title: 'bank.linkAccounts',
    loadComponent: () => import('./pages/link-accounts.page').then((m) => m.LinkAccountsPage),
  },
];
