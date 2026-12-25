import type { Routes } from '@angular/router';
import type { Purpose } from './api/account';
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
    path: 'places',
    data: title('navPlaces'),
    loadComponent: () => import('./pages/places').then((m) => m.Places),
  },
  {
    path: 'account',
    data: title('accountTitle'),
    loadComponent: () => import('./pages/account').then((m) => m.Account),
  },
  {
    path: 'sign-up',
    data: { ...title('signUp'), purpose: 'signUp' satisfies Purpose },
    loadComponent: () => import('./pages/code').then((m) => m.Code),
  },
  {
    path: 'new-password',
    data: { ...title('resetTitle'), purpose: 'reset' satisfies Purpose },
    loadComponent: () => import('./pages/code').then((m) => m.Code),
  },
  {
    path: 'privacy',
    data: title('privacyTitle'),
    loadComponent: () => import('./pages/privacy').then((m) => m.Privacy),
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
