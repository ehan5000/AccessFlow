import { Routes } from '@angular/router';
import { authGuard, guestGuard, roleGuard } from './core/auth/auth.guards';

export const routes: Routes = [
  {
    path: 'login',
    canActivate: [guestGuard],
    title: 'Sign in · AccessFlow',
    loadComponent: () => import('./features/auth/login.page').then((m) => m.LoginPage),
  },
  {
    path: '',
    canActivate: [authGuard],
    loadComponent: () => import('./layout/shell').then((m) => m.Shell),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'dashboard' },
      {
        path: 'dashboard',
        title: 'Dashboard · AccessFlow',
        loadComponent: () => import('./features/dashboard/dashboard.page').then((m) => m.DashboardPage),
      },
      {
        path: 'catalog',
        title: 'Resource catalog · AccessFlow',
        loadComponent: () => import('./features/catalog/catalog.page').then((m) => m.CatalogPage),
      },
      {
        path: 'requests',
        title: 'My requests · AccessFlow',
        data: { scope: 'MINE' },
        loadComponent: () => import('./features/requests/requests.page').then((m) => m.RequestsPage),
      },
      {
        path: 'access',
        title: 'My access · AccessFlow',
        data: { mine: true },
        loadComponent: () => import('./features/grants/grants.page').then((m) => m.GrantsPage),
      },
      {
        path: 'approvals',
        title: 'Approvals · AccessFlow',
        canActivate: [roleGuard('APPROVER')],
        data: { scope: 'REVIEW' },
        loadComponent: () => import('./features/requests/requests.page').then((m) => m.RequestsPage),
      },
      {
        path: 'grants',
        title: 'Access grants · AccessFlow',
        canActivate: [roleGuard('APPROVER')],
        data: { mine: false },
        loadComponent: () => import('./features/grants/grants.page').then((m) => m.GrantsPage),
      },
      {
        path: 'admin/resources',
        title: 'Resources · AccessFlow',
        canActivate: [roleGuard('ADMIN')],
        loadComponent: () => import('./features/admin/resources.page').then((m) => m.ResourcesPage),
      },
      {
        path: 'admin/users',
        title: 'Users · AccessFlow',
        canActivate: [roleGuard('ADMIN')],
        loadComponent: () => import('./features/admin/users.page').then((m) => m.UsersPage),
      },
      {
        path: 'audit',
        title: 'Audit log · AccessFlow',
        canActivate: [roleGuard('ADMIN')],
        loadComponent: () => import('./features/audit/audit-log.page').then((m) => m.AuditLogPage),
      },
      {
        path: '**',
        title: 'Not found · AccessFlow',
        loadComponent: () => import('./features/not-found.page').then((m) => m.NotFoundPage),
      },
    ],
  },
];
