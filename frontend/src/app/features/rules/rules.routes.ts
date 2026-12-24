import { Routes } from '@angular/router';

export const RULES_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/rules.page').then((m) => m.RulesPage),
  },
];
