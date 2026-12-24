import type { Routes } from '@angular/router';
import type { Messages } from './i18n/en';
import { Home } from './pages/home';

const title = (key: keyof Messages) => ({ title: key });

export const routes: Routes = [
  { path: '', component: Home, pathMatch: 'full' },
  {
    path: 'areas',
    data: title('areasTitle'),
    loadComponent: () => import('./pages/areas').then((m) => m.Areas),
  },
  {
    path: 'help',
    data: title('helpTitle'),
    loadComponent: () => import('./pages/help').then((m) => m.Help),
  },
  {
    // Not in the menu: only the admin needs it.
    path: 'admin',
    data: title('adminTitle'),
    loadComponent: () => import('./pages/admin').then((m) => m.Admin),
  },
  {
    path: '**',
    data: title('missingTitle'),
    loadComponent: () => import('./pages/missing').then((m) => m.Missing),
  },
];
