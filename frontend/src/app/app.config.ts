import { registerLocaleData } from '@angular/common';
import localeRo from '@angular/common/locales/ro';
import localeEn from '@angular/common/locales/en';
import localeRu from '@angular/common/locales/ru';
import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
  provideZoneChangeDetection,
} from '@angular/core';
import { provideRouter, withInMemoryScrolling } from '@angular/router';
import { provideClientHydration, withEventReplay } from '@angular/platform-browser';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';

import { environment } from '../environments/environment';
import { routes } from './app.routes';
import { graphqlProvider } from './core/api/graphql.provider';
import { authInterceptor } from './core/api/auth.interceptor';

import { AuthService } from './service/auth.service';
import { UserSessionService } from './service/user-session.service';
import { CurrentUserLoaderService } from './service/current-user-loader.service';

async function initializeAuthentication(): Promise<void> {
  const authService = inject(AuthService);
  const userSession = inject(UserSessionService);
  const userLoader = inject(CurrentUserLoaderService);

  const authenticated = await authService.init();

  if (!authenticated) {
    return;
  }

  const subject = authService.getSubject();

  if (!subject) {
    userSession.clear();
    return;
  }

  // Restore cached user information.
  userSession.restore(subject);

  // Fetch the latest user information from GraphQL.
  try {
    await userLoader.load(subject);
  } catch (error) {
    console.error('Failed to load current user:', error);
  }
}

registerLocaleData(localeRo);
registerLocaleData(localeEn);
registerLocaleData(localeRu);

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZoneChangeDetection({ eventCoalescing: true }),

    provideAppInitializer(initializeAuthentication),

    provideRouter(routes, withInMemoryScrolling({ scrollPositionRestoration: 'top' })),
    ...(environment.production ? [provideClientHydration(withEventReplay())] : []),
    provideHttpClient(withFetch(), withInterceptors([authInterceptor])),

    ...graphqlProvider,
  ],
};
