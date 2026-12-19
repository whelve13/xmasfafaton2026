import { Component, signal, inject, computed, HostListener, OnInit, PLATFORM_ID } from '@angular/core';
import { CommonModule, isPlatformBrowser } from '@angular/common';
import { NavigationEnd, Router, RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { filter } from 'rxjs';
import { TranslatePipe } from '../../pipes/translate-pipe';
import { AuthService } from '../../../service/auth.service';
import { environment } from '../../../../environments/environment';

@Component({
  selector: 'app-footer',
  standalone: true,
  imports: [
    CommonModule,
    RouterLink,
    MatIconModule,
    TranslatePipe
  ],
  templateUrl: './footer.html',
  styleUrl: './footer.scss'
})
export class FooterComponent implements OnInit {
  private readonly platformId = inject(PLATFORM_ID);
  private readonly router = inject(Router);
  readonly authService = inject(AuthService);
  readonly brandRoute = computed(() => this.authService.isAuthenticated() ? '/' : '/guest');
  readonly currentYear = new Date().getFullYear();
  readonly apkDownloadUrl = environment.apkDownloadUrl;
  readonly showScrollTop = signal<boolean>(false);
  private readonly onCheckInRoute = signal<boolean>(false);

  ngOnInit(): void {
    this.onCheckInRoute.set(this.isCheckInUrl(this.router.url));
    this.router.events
      .pipe(filter((e): e is NavigationEnd => e instanceof NavigationEnd))
      .subscribe((e) => {
        this.onCheckInRoute.set(this.isCheckInUrl(e.urlAfterRedirects));
        this.checkScrollPosition();
      });
    this.checkScrollPosition();
  }

  @HostListener('window:scroll')
  onWindowScroll(): void {
    this.checkScrollPosition();
  }

  private isCheckInUrl(url: string): boolean {
    return /\/check-in(?:[/?#]|$)/.test(url);
  }

  private checkScrollPosition(): void {
    if (isPlatformBrowser(this.platformId)) {
      this.showScrollTop.set(!this.onCheckInRoute() && window.scrollY > 250);
    }
  }

  scrollToTop(): void {
    if (isPlatformBrowser(this.platformId)) {
      window.scrollTo({ top: 0, behavior: 'smooth' });
    }
  }
}
