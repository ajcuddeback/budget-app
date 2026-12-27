import { Routes } from '@angular/router';
import { PlannerListStore } from './data/planner-list.store';

/**
 * One page with the scenario list, and the open scenario as its child: on a desktop the list stays
 * beside the scenario, on a phone the scenario is a page of its own. The URLs are unchanged.
 */
export const PLANNER_ROUTES: Routes = [
  {
    path: '',
    providers: [PlannerListStore],
    loadComponent: () => import('./pages/planner.page').then((m) => m.PlannerPage),
    children: [
      {
        path: ':id',
        title: 'title.scenario',
        loadComponent: () => import('./pages/scenario.page').then((m) => m.ScenarioPage),
      },
    ],
  },
];
