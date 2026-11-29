import { Routes } from '@angular/router';

export const ACCOUNTS_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/accounts.page').then((m) => m.AccountsPage),
  },
  {
    // A card's page, by the account's id: its unpaid items, terms and payments.
    path: ':id/card',
    title: 'title.card',
    loadComponent: () => import('./pages/card.page').then((m) => m.CardPage),
  },
];
