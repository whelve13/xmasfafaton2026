import type { Routes } from '@angular/router';

// Mount as children of events/:id/shifts. The shell owns authentication and navigation.
export const INTAKE_ROUTES: Routes = [
  { path: 'import', loadComponent: () => import('./intake').then((m) => m.IntakePage) },
];

export default INTAKE_ROUTES;
