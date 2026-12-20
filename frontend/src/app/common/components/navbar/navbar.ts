import { Component, inject, computed, signal, ElementRef, HostListener, viewChild } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { MatToolbarModule } from '@angular/material/toolbar';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { UpperCasePipe } from '@angular/common';
import { MatMenuModule } from '@angular/material/menu';
import { MatDividerModule } from '@angular/material/divider';
import { TranslationService, SupportedLanguage } from "../../../service/translation.service";
import { AuthService } from '../../../service/auth.service';
import { PwaInstallService } from '../../../service/pwa-install.service';
import { TranslatePipe } from '../../pipes/translate-pipe';
import { USER_ROLES } from '../../../config/roles.config';

const SUPPORTED_LANGUAGES: readonly SupportedLanguage[] = ['ro', 'en', 'ru'];

@Component({
  selector: 'app-navbar',
  imports: [
    RouterLink,
    MatToolbarModule,
    MatButtonModule,
    MatIconModule,
    UpperCasePipe,
    MatMenuModule,
    MatDividerModule,
    TranslatePipe
  ],
  templateUrl: './navbar.html',
  styleUrl: './navbar.scss'
})
export class NavbarComponent {
  readonly translationService = inject(TranslationService);
  readonly authService = inject(AuthService);
  readonly pwaInstall = inject(PwaInstallService);
  private readonly router = inject(Router);
  readonly USER_ROLES = USER_ROLES;

  readonly brandRoute = computed(() => this.authService.isAuthenticated() ? '/' : '/guest');
  readonly projectsRoute = computed(() => this.authService.isAuthenticated() ? '/' : '/guest');
  readonly shiftsRoute = computed(() =>
    this.authService.canManageEvents() ? '/administrare-eveniment' : '/my-shifts'
  );
  readonly isLangMenuOpen = signal(false);
  readonly authNoticeVisible = signal(false);
  readonly otherLanguages = computed(() =>
    SUPPORTED_LANGUAGES.filter((lang) => lang !== this.translationService.currentLang())
  );

  addEventMenuLabel(): string {
    return this.translationService.translate('NAV.ADD_EVENT').replace(/^\+\s*/, '');
  }

  private readonly langContainer = viewChild<ElementRef<HTMLElement>>('langContainer');
  private authNoticeTimer: ReturnType<typeof setTimeout> | null = null;

  toggleLangMenu(event: Event): void {
    event.stopPropagation();
    this.isLangMenuOpen.update((open) => !open);
  }

  changeLanguage(lang: SupportedLanguage): void {
    this.translationService.setLanguage(lang);
    this.isLangMenuOpen.set(false);
  }

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    const container = this.langContainer()?.nativeElement;
    if (container && !container.contains(event.target as Node)) {
      this.isLangMenuOpen.set(false);
    }
  }

  @HostListener('document:keydown.escape')
  onEscapeKey(): void {
    this.isLangMenuOpen.set(false);
    this.dismissAuthNotice();
    this.pwaInstall.closeGuide();
  }

  onProtectedNavClick(event: Event, route: string): void {
    event.preventDefault();
    if (this.authService.isAuthenticated()) {
      void this.router.navigateByUrl(route);
      return;
    }

    this.authNoticeVisible.set(true);
    if (this.authNoticeTimer) {
      clearTimeout(this.authNoticeTimer);
    }
    this.authNoticeTimer = setTimeout(() => {
      this.authNoticeVisible.set(false);
      this.authNoticeTimer = null;
    }, 5000);
  }

  dismissAuthNotice(): void {
    this.authNoticeVisible.set(false);
    if (this.authNoticeTimer) {
      clearTimeout(this.authNoticeTimer);
      this.authNoticeTimer = null;
    }
  }

  login(): void {
    this.dismissAuthNotice();
    this.authService.login();
  }

  logout(): void {
    this.authService.logout();
  }

  installApp(): void {
    void this.pwaInstall.install();
  }
}
