import { CommonModule, isPlatformBrowser } from '@angular/common';
import { Component, computed, inject, input, output, PLATFORM_ID, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import {
  CertificateRenderInput,
  renderCertificatePng,
  triggerPngDownload,
} from '../../../core/utils/certificate-renderer';
import { TranslatePipe } from '../../pipes/translate-pipe';

@Component({
  selector: 'app-certificate-preview-modal',
  standalone: true,
  imports: [CommonModule, RouterLink, MatIconModule, TranslatePipe],
  template: `
    @if (certificate(); as cert) {
      <div class="cert-backdrop" (click)="close.emit()">
        <div class="cert-modal" role="dialog" aria-modal="true" (click)="$event.stopPropagation()">
          <header class="cert-header">
            <div>
              <h2 class="cert-title">{{ 'CERTIFICATE.MODAL_TITLE' | translate }}</h2>
              <p class="cert-subtitle">{{ 'CERTIFICATE.MODAL_SUBTITLE' | translate }}</p>
            </div>
            <button
              type="button"
              class="cert-close"
              (click)="close.emit()"
              [attr.aria-label]="'MY_PROJECTS_NGO.PREVIEW_MODAL.CLOSE_ARIA' | translate"
            >
              <mat-icon>close</mat-icon>
            </button>
          </header>

          <div class="cert-preview-body">
            <img [src]="cert.dataUrl" [alt]="'CERTIFICATE.MODAL_TITLE' | translate" class="cert-img" />
          </div>

          <footer class="cert-footer">
            <div class="cert-footer-left">
              <button type="button" class="cert-btn-secondary" (click)="copyLink(cert.qrUrl)">
                <mat-icon>{{ copied() ? 'check' : 'content_copy' }}</mat-icon>
                <span>{{ (copied() ? 'PROFILE.PUBLIC.LINK_COPIED' : 'CERTIFICATE.COPY_LINK') | translate }}</span>
              </button>

              @if (data(); as d) {
                <a
                  class="cert-btn-secondary"
                  [routerLink]="['/profil', d.userId]"
                  [queryParams]="{ project: d.eventId }"
                  (click)="close.emit()"
                >
                  <mat-icon>open_in_new</mat-icon>
                  <span>{{ 'CERTIFICATE.OPEN_PROFILE' | translate }}</span>
                </a>
              }
            </div>

            <button type="button" class="cert-btn-primary" (click)="download(cert.dataUrl, cert.fileName)">
              <mat-icon>download</mat-icon>
              <span>{{ 'CERTIFICATE.DOWNLOAD_PNG' | translate }}</span>
            </button>
          </footer>
        </div>
      </div>
    }
  `,
  styles: `
    .cert-backdrop {
      position: fixed;
      inset: 0;
      z-index: 1200;
      background: rgba(11, 22, 65, 0.62);
      backdrop-filter: blur(4px);
      display: flex;
      align-items: center;
      justify-content: center;
      padding: 20px;
    }

    .cert-modal {
      background: #ffffff;
      border-radius: 18px;
      max-width: 920px;
      width: 100%;
      max-height: 92vh;
      display: flex;
      flex-direction: column;
      overflow: hidden;
      box-shadow: 0 24px 60px rgba(11, 22, 65, 0.3);
    }

    .cert-header {
      display: flex;
      align-items: flex-start;
      justify-content: space-between;
      gap: 16px;
      padding: 18px 24px;
      border-bottom: 1px solid var(--color-subtle-edge, #e0e0e1);
    }

    .cert-title {
      margin: 0 0 2px;
      font-size: 1.2rem;
      font-weight: 800;
      color: var(--color-ink, #0b1641);
    }

    .cert-subtitle {
      margin: 0;
      font-size: 0.85rem;
      color: var(--color-muted, #4b4c52);
    }

    .cert-close {
      width: 36px;
      height: 36px;
      border-radius: 50%;
      border: none;
      background: #f3f4f6;
      color: #4b5563;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      cursor: pointer;
      flex-shrink: 0;

      &:hover {
        background: #e5e7eb;
        color: #111827;
      }
    }

    .cert-preview-body {
      padding: 20px 24px;
      background: #f5f7fa;
      overflow-y: auto;
      display: flex;
      align-items: center;
      justify-content: center;
    }

    .cert-img {
      width: 100%;
      height: auto;
      max-height: 62vh;
      object-fit: contain;
      border-radius: 10px;
      box-shadow: 0 10px 30px rgba(11, 22, 65, 0.14);
    }

    .cert-footer {
      display: flex;
      align-items: center;
      justify-content: space-between;
      flex-wrap: wrap;
      gap: 10px;
      padding: 16px 24px;
      border-top: 1px solid var(--color-subtle-edge, #e0e0e1);
      background: #ffffff;
    }

    .cert-footer-left {
      display: flex;
      align-items: center;
      flex-wrap: wrap;
      gap: 8px;
    }

    .cert-btn-secondary,
    .cert-btn-primary {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      gap: 6px;
      height: 40px;
      padding: 0 16px;
      border-radius: 10px;
      font-size: 0.86rem;
      font-weight: 600;
      text-decoration: none;
      cursor: pointer;
      transition: background-color 0.15s ease, border-color 0.15s ease;

      mat-icon {
        font-size: 18px;
        width: 18px;
        height: 18px;
        flex-shrink: 0;
      }
    }

    .cert-btn-secondary {
      background: #ffffff;
      color: var(--color-ink, #0b1641);
      border: 1px solid #d1d5db;

      &:hover {
        background: #f3f4f6;
      }
    }

    .cert-btn-primary {
      background: var(--color-blue, #0067cc);
      color: #ffffff;
      border: none;

      &:hover {
        background: var(--color-blue-deep, #00398f);
      }
    }

    @media (max-width: 640px) {
      .cert-backdrop {
        padding: 10px;
      }

      .cert-footer {
        flex-direction: column;
        align-items: stretch;
      }

      .cert-footer-left {
        flex-direction: column;
        align-items: stretch;
      }

      .cert-btn-secondary,
      .cert-btn-primary {
        width: 100%;
      }
    }
  `,
})
export class CertificatePreviewModalComponent {
  private readonly platformId = inject(PLATFORM_ID);

  readonly data = input<CertificateRenderInput | null>(null);
  readonly close = output<void>();

  readonly copied = signal(false);

  readonly certificate = computed(() => {
    const inputData = this.data();
    if (!inputData || !isPlatformBrowser(this.platformId)) return null;
    try {
      return renderCertificatePng(inputData);
    } catch {
      return null;
    }
  });

  download(dataUrl: string, fileName: string): void {
    if (!isPlatformBrowser(this.platformId)) return;
    triggerPngDownload(dataUrl, fileName);
  }

  async copyLink(url: string): Promise<void> {
    if (!isPlatformBrowser(this.platformId)) return;
    try {
      await navigator.clipboard.writeText(url);
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 2500);
    } catch {
      // Clipboard unavailable
    }
  }
}
