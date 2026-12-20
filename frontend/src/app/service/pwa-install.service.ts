import { inject, Injectable, PLATFORM_ID, signal } from '@angular/core';
import { isPlatformBrowser } from '@angular/common';

export type InstallPlatform = 'ios' | 'android' | 'desktop';

interface BeforeInstallPromptEvent extends Event {
  prompt(): Promise<void>;
  readonly userChoice: Promise<{ outcome: 'accepted' | 'dismissed'; platform: string }>;
}

@Injectable({
  providedIn: 'root',
})
export class PwaInstallService {
  private readonly platformId = inject(PLATFORM_ID);
  private deferredPrompt: BeforeInstallPromptEvent | null = null;
  private initialized = false;

  readonly canPromptInstall = signal(false);
  readonly isInstalled = signal(false);
  readonly showGuide = signal(false);
  readonly platform = signal<InstallPlatform>('desktop');

  constructor() {
    this.init();
  }

  init(): void {
    if (this.initialized || !isPlatformBrowser(this.platformId)) {
      return;
    }
    this.initialized = true;

    this.platform.set(this.detectPlatform());
    this.isInstalled.set(this.detectStandalone());

    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.register('/sw.js').catch(() => {
        // Non-fatal: manual install instructions remain available.
      });
    }

    window.addEventListener('beforeinstallprompt', (event: Event) => {
      event.preventDefault();
      this.deferredPrompt = event as BeforeInstallPromptEvent;
      this.canPromptInstall.set(true);
    });

    window.addEventListener('appinstalled', () => {
      this.deferredPrompt = null;
      this.canPromptInstall.set(false);
      this.isInstalled.set(true);
      this.showGuide.set(false);
    });
  }

  async install(): Promise<'prompted-accepted' | 'prompted-dismissed' | 'guide'> {
    if (this.deferredPrompt) {
      const promptEvent = this.deferredPrompt;
      this.deferredPrompt = null;
      this.canPromptInstall.set(false);

      try {
        await promptEvent.prompt();
        const choice = await promptEvent.userChoice;
        if (choice.outcome === 'accepted') {
          this.isInstalled.set(true);
          return 'prompted-accepted';
        }
        return 'prompted-dismissed';
      } catch {
        this.showGuide.set(true);
        return 'guide';
      }
    }

    this.showGuide.set(true);
    return 'guide';
  }

  closeGuide(): void {
    this.showGuide.set(false);
  }

  private detectStandalone(): boolean {
    const standaloneMedia =
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(display-mode: standalone)').matches;
    const iosStandalone = (navigator as { standalone?: boolean }).standalone === true;
    return standaloneMedia || iosStandalone;
  }

  private detectPlatform(): InstallPlatform {
    const ua = navigator.userAgent || '';
    const isIpadOs = navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1;
    if (/iPhone|iPad|iPod/i.test(ua) || isIpadOs) {
      return 'ios';
    }
    if (/Android/i.test(ua)) {
      return 'android';
    }
    return 'desktop';
  }
}
