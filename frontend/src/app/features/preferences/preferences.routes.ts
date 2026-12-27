import { Routes } from '@angular/router';

export const PREFERENCES_ROUTES: Routes = [
  {
    path: '',
    loadComponent: () => import('./pages/preferences.page').then((m) => m.PreferencesPage),
  },
  {
    path: 'notifications',
    title: 'title.notifications',
    loadComponent: () => import('./pages/notifications.page').then((m) => m.NotificationsPage),
  },
  {
    path: 'calendar',
    title: 'title.calendar',
    loadComponent: () => import('./pages/calendar.page').then((m) => m.CalendarPage),
  },
];
