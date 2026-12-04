import { Routes } from '@angular/router';

export const PLANNER_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/planner.page').then((m) => m.PlannerPage),
  },
  {
    path: ':id',
    title: 'title.scenario',
    loadComponent: () => import('./pages/scenario.page').then((m) => m.ScenarioPage),
  },
];
