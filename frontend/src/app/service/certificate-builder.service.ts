import { isPlatformBrowser } from '@angular/common';
import { inject, Injectable, PLATFORM_ID } from '@angular/core';
import { CertificateRenderInput } from '../core/utils/certificate-renderer';
import { AuthService } from './auth.service';
import { TranslationService } from './translation.service';

export interface CertificateSourceEvent {
  eventId: string;
  title: string;
  startTime?: string | null;
  location?: string | null;
  enrollmentStatus?: string | null;
  attendanceStatus?: string | null;
  verifiedMinutes?: number;
}

@Injectable({
  providedIn: 'root',
})
export class CertificateBuilderService {
  private readonly authService = inject(AuthService);
  private readonly i18n = inject(TranslationService);
  private readonly platformId = inject(PLATFORM_ID);

  buildInput(source: CertificateSourceEvent): CertificateRenderInput | null {
    const user = this.authService.currentUser();
    const userId = user?.id ?? this.authService.getSubject();
    if (!userId) return null;

    const fullName = user
      ? `${user.firstName} ${user.lastName}`.trim()
      : this.authService.getName() || 'Volunteer';

    const locale = this.i18n.currentLocale();
    let formattedDate: string | null = null;
    if (source.startTime) {
      const parsed = new Date(source.startTime);
      formattedDate = isNaN(parsed.getTime())
        ? source.startTime
        : parsed.toLocaleDateString(locale, {
            day: 'numeric',
            month: 'long',
            year: 'numeric',
          });
    }

    const verifiedMinutes = Math.max(0, Math.round(source.verifiedMinutes ?? 0));
    const statusKey = this.resolveStatusKey(
      source.enrollmentStatus ?? null,
      source.attendanceStatus ?? null,
      verifiedMinutes
    );

    const origin = isPlatformBrowser(this.platformId)
      ? window.location.origin
      : 'https://cluster.iustinr3.workers.dev';

    return {
      userId,
      eventId: source.eventId,
      volunteerName: fullName,
      eventTitle: source.title,
      eventDate: formattedDate,
      location: source.location ?? null,
      verifiedMinutes,
      origin,
      locale,
      labels: {
        title: this.i18n.translate('CERTIFICATE.TITLE'),
        awardedTo: this.i18n.translate('CERTIFICATE.AWARDED_TO'),
        forProject: this.i18n.translate('CERTIFICATE.FOR_PROJECT'),
        dateLabel: this.i18n.translate('CERTIFICATE.DATE_LABEL'),
        locationLabel: this.i18n.translate('CERTIFICATE.LOCATION_LABEL'),
        statusLabel: this.i18n.translate('CERTIFICATE.STATUS_LABEL'),
        verifiedHoursLabel: this.i18n.translate('CERTIFICATE.VERIFIED_HOURS_LABEL'),
        statusText: this.i18n.translate(statusKey),
        qrCaption: this.i18n.translate('CERTIFICATE.QR_CAPTION'),
        issuedBy: this.i18n.translate('CERTIFICATE.ISSUED_BY'),
        issuedOnPrefix: this.i18n.translate('CERTIFICATE.ISSUED_ON'),
      },
    };
  }

  private resolveStatusKey(
    enrollmentStatus: string | null,
    attendanceStatus: string | null,
    verifiedMinutes: number
  ): string {
    if (attendanceStatus === 'PRESENT' || verifiedMinutes > 0) {
      return 'PROFILE.PUBLIC.STATUS.PRESENT';
    }
    if (attendanceStatus === 'LATE') {
      return 'PROFILE.PUBLIC.STATUS.LATE';
    }
    if (attendanceStatus === 'ABSENT') {
      return 'PROFILE.PUBLIC.STATUS.ABSENT';
    }
    if (enrollmentStatus === 'COMPLETED') {
      return 'PROFILE.PUBLIC.STATUS.COMPLETED';
    }
    if (enrollmentStatus === 'CONFIRMED') {
      return 'PROFILE.PUBLIC.STATUS.CONFIRMED';
    }
    return 'PROFILE.PUBLIC.STATUS.ENROLLED';
  }
}
