import { RenderMode, ServerRoute } from '@angular/ssr';

export const serverRoutes: ServerRoute[] = [
  {
    path: 'editeaza-eveniment/:id',
    renderMode: RenderMode.Client,
  },
  {
    path: 'administrare-eveniment/:id',
    renderMode: RenderMode.Client,
  },
  {
    path: 'events/:id/**',
    renderMode: RenderMode.Client,
  },
  {
    path: 'schedule/:publicId',
    renderMode: RenderMode.Client,
  },
  {
    path: 'program/:publicId',
    renderMode: RenderMode.Client,
  },
  {
    path: 'profil/:userId',
    renderMode: RenderMode.Client,
  },
  {
    path: 'eveniment/:id',
    renderMode: RenderMode.Client,
  },
  {
    path: '**',
    renderMode: RenderMode.Prerender,
  },
];
