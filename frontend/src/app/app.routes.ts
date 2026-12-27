import { Routes } from '@angular/router';
import { authGuard, instanceAdminGuard } from './core/auth.guards';

export const routes: Routes = [
  {
    path: 'setup',
    title: 'title.setup',
    loadChildren: () => import('./features/setup/setup.routes').then((m) => m.SETUP_ROUTES),
  },
  {
    path: 'login',
    title: 'title.login',
    loadChildren: () => import('./features/login/login.routes').then((m) => m.LOGIN_ROUTES),
  },
  {
    path: 'join',
    title: 'title.join',
    loadChildren: () => import('./features/join/join.routes').then((m) => m.JOIN_ROUTES),
  },
  {
    path: '',
    canActivate: [authGuard],
    children: [
      // Home answers "how is this month going, and does anything need me?", so '/' lands there.
      { path: '', pathMatch: 'full', redirectTo: 'home' },
      {
        path: 'home',
        title: 'title.home',
        loadChildren: () => import('./features/home/home.routes').then((m) => m.HOME_ROUTES),
      },
      {
        path: 'transactions',
        title: 'title.transactions',
        loadChildren: () =>
          import('./features/transactions/transactions.routes').then((m) => m.TRANSACTIONS_ROUTES),
      },
      {
        path: 'check-in',
        title: 'title.checkIn',
        loadChildren: () =>
          import('./features/check-in/check-in.routes').then((m) => m.CHECK_IN_ROUTES),
      },
      // Budget is a place (mobile-app.md, "Redesign (A)"): This month is /budget, its first tab.
      // 0.8.0's /budget opened Bills & income; /envelopes is kept for links and bookmarks.
      {
        path: 'budget',
        title: 'title.envelopes',
        loadChildren: () =>
          import('./features/envelopes/envelopes.routes').then((m) => m.ENVELOPES_ROUTES),
      },
      { path: 'envelopes', pathMatch: 'full', redirectTo: 'budget' },
      // A place with tabs opens on its first.
      { path: 'plans', pathMatch: 'full', redirectTo: 'goals' },
      { path: 'settings', pathMatch: 'full', redirectTo: 'preferences' },
      {
        path: 'bills',
        title: 'title.bills',
        loadChildren: () => import('./features/bills/bills.routes').then((m) => m.BILLS_ROUTES),
      },
      {
        path: 'planner',
        title: 'title.planner',
        loadChildren: () =>
          import('./features/planner/planner.routes').then((m) => m.PLANNER_ROUTES),
      },
      {
        path: 'debt-plan',
        title: 'title.debtPlan',
        loadChildren: () => import('./features/debt/debt.routes').then((m) => m.DEBT_ROUTES),
      },
      {
        path: 'goals',
        title: 'title.goals',
        loadChildren: () => import('./features/goals/goals.routes').then((m) => m.GOALS_ROUTES),
      },
      {
        path: 'assets',
        title: 'title.assets',
        loadChildren: () => import('./features/assets/assets.routes').then((m) => m.ASSETS_ROUTES),
      },
      {
        path: 'net-worth',
        title: 'title.netWorth',
        loadChildren: () =>
          import('./features/assets/assets.routes').then((m) => m.NET_WORTH_ROUTES),
      },
      {
        path: 'categories',
        title: 'title.categories',
        loadChildren: () =>
          import('./features/categories/categories.routes').then((m) => m.CATEGORIES_ROUTES),
      },
      {
        path: 'rules',
        title: 'title.rules',
        loadChildren: () => import('./features/rules/rules.routes').then((m) => m.RULES_ROUTES),
      },
      {
        path: 'accounts',
        title: 'title.accounts',
        loadChildren: () =>
          import('./features/accounts/accounts.routes').then((m) => m.ACCOUNTS_ROUTES),
      },
      {
        path: 'insights',
        title: 'title.insights',
        loadChildren: () =>
          import('./features/insights/insights.routes').then((m) => m.INSIGHTS_ROUTES),
      },
      {
        path: 'household',
        title: 'title.household',
        loadChildren: () =>
          import('./features/household/household.routes').then((m) => m.HOUSEHOLD_ROUTES),
      },
      {
        path: 'devices',
        title: 'title.devices',
        loadChildren: () =>
          import('./features/devices/devices.routes').then((m) => m.DEVICES_ROUTES),
      },
      // Needs you is a place of its own; /bank-connections/questions stays as its old address.
      {
        path: 'needs-you',
        title: 'bank.questions.title',
        loadComponent: () =>
          import('./features/bank/pages/questions.page').then((m) => m.BankQuestionsPage),
      },
      {
        path: 'bank-connections',
        title: 'bank.title',
        loadChildren: () => import('./features/bank/bank.routes').then((m) => m.BANK_ROUTES),
      },
      {
        path: 'admin',
        title: 'title.admin',
        canActivate: [instanceAdminGuard],
        loadChildren: () => import('./features/admin/admin.routes').then((m) => m.ADMIN_ROUTES),
      },
      {
        path: 'preferences',
        title: 'title.preferences',
        loadChildren: () =>
          import('./features/preferences/preferences.routes').then((m) => m.PREFERENCES_ROUTES),
      },
      {
        path: 'whats-new',
        title: 'title.whatsNew',
        loadChildren: () =>
          import('./features/whats-new/whats-new.routes').then((m) => m.WHATS_NEW_ROUTES),
      },
      {
        // A household page, not the admin console: importing is a household write by an owner or
        // a member (file-import.md decision 2, ADR-0029).
        path: 'import',
        title: 'title.import',
        loadChildren: () => import('./features/import/import.routes').then((m) => m.IMPORT_ROUTES),
      },
    ],
  },
  { path: '**', redirectTo: '' },
];
