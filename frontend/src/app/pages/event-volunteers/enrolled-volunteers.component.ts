import { CommonModule, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { finalize, Subscription, timeout } from 'rxjs';
import { ROUTE_HELPERS } from '../../config/routes.config';
import { USER_ROLES } from '../../config/roles.config';
import { AuthService } from '../../service/auth.service';
import { TranslatePipe } from '../../common/pipes/translate-pipe';
import { TranslationService } from '../../service/translation.service';
import {
  EnrolledVolunteerView,
  EnrolledVolunteersService,
  EnrollmentAttendanceStatus,
} from './enrolled-volunteers.service';

export type VolunteerStatusFilter = 'ALL' | EnrollmentAttendanceStatus;

@Component({
  selector: 'app-enrolled-volunteers',
  standalone: true,
  imports: [CommonModule, DatePipe, RouterLink, MatIconModule, TranslatePipe],
  templateUrl: './enrolled-volunteers.component.html',
  styleUrl: './enrolled-volunteers.component.scss',
})
export class EnrolledVolunteersComponent {
  private readonly api = inject(EnrolledVolunteersService);
  private readonly route = inject(ActivatedRoute);
  private readonly authService = inject(AuthService);
  private readonly translationService = inject(TranslationService);
  private readonly destroyRef = inject(DestroyRef);

  readonly eventId = signal('');
  readonly volunteers = signal<EnrolledVolunteerView[]>([]);
  readonly loading = signal(false);
  readonly errorMessage = signal('');
  readonly successMessage = signal('');
  readonly searchQuery = signal('');
  readonly statusFilter = signal<VolunteerStatusFilter>('ALL');

  private activeLoadSub: Subscription | null = null;

  readonly hasEmailColumn = computed(() => this.volunteers().some((v) => Boolean(v.email)));

  readonly counts = computed(() => {
    const list = this.volunteers();
    return {
      ALL: list.length,
      PENDING: list.filter((v) => v.status === 'PENDING').length,
      PRESENT: list.filter((v) => v.status === 'PRESENT').length,
      LATE: list.filter((v) => v.status === 'LATE').length,
      ABSENT: list.filter((v) => v.status === 'ABSENT').length,
    };
  });

  readonly filteredVolunteers = computed(() => {
    const filter = this.statusFilter();
    const query = this.searchQuery().trim().toLowerCase();

    return this.volunteers().filter((v) => {
      if (filter !== 'ALL' && v.status !== filter) return false;
      if (!query) return true;
      return (
        v.fullName.toLowerCase().includes(query) ||
        v.source.toLowerCase().includes(query) ||
        (v.email ? v.email.toLowerCase().includes(query) : false)
      );
    });
  });

  readonly backUrl = computed(() =>
    this.authService.hasRole(USER_ROLES.MODERATOR)
      ? ROUTE_HELPERS.moderation()
      : ROUTE_HELPERS.adminEvent(),
  );

  constructor() {
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const id = params.get('id')?.trim() ?? '';
      if (!id) {
        this.errorMessage.set(this.translationService.translate('ENROLLED_VOLUNTEERS.ERRORS.MISSING_EVENT_ID'));
        return;
      }
      if (id !== this.eventId()) {
        this.eventId.set(id);
        this.loadVolunteers();
      }
    });
  }

  loadVolunteers(): void {
    const id = this.eventId();
    if (!id) return;

    this.activeLoadSub?.unsubscribe();
    this.loading.set(true);
    this.errorMessage.set('');
    this.activeLoadSub = this.api
      .getEnrolledVolunteers(id)
      .pipe(
        timeout(15000),
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (rows) => this.volunteers.set(rows),
        error: (err: unknown) => this.errorMessage.set(this.extractErrorMessage(err)),
      });
  }

  dismissError(): void {
    this.errorMessage.set('');
  }

  dismissSuccess(): void {
    this.successMessage.set('');
  }

  setFilter(filter: VolunteerStatusFilter): void {
    this.statusFilter.set(filter);
  }

  onSearchInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.searchQuery.set(input.value);
  }

  sourceLabelKey(source: EnrolledVolunteerView['source']): string {
    switch (source) {
      case 'CSV':
        return 'ENROLLED_VOLUNTEERS.SOURCES.CSV';
      case 'BOTH':
        return 'ENROLLED_VOLUNTEERS.SOURCES.BOTH';
      default:
        return 'ENROLLED_VOLUNTEERS.SOURCES.PORTAL';
    }
  }

  statusLabelKey(status: EnrollmentAttendanceStatus): string {
    switch (status) {
      case 'PRESENT':
        return 'ENROLLED_VOLUNTEERS.STATUSES.PRESENT';
      case 'LATE':
        return 'ENROLLED_VOLUNTEERS.STATUSES.LATE';
      case 'ABSENT':
        return 'ENROLLED_VOLUNTEERS.STATUSES.ABSENT';
      default:
        return 'ENROLLED_VOLUNTEERS.STATUSES.PENDING';
    }
  }

  private extractErrorMessage(err: unknown): string {
    if (err instanceof HttpErrorResponse) {
      if (err.status === 0) {
        return this.translationService.translate('ENROLLED_VOLUNTEERS.ERRORS.LOAD_FAILED');
      }
      const body = err.error as { message?: string } | string | null | undefined;
      if (body && typeof body === 'object' && typeof body.message === 'string' && body.message.trim()) {
        return body.message.trim();
      }
      if (typeof body === 'string' && body.trim()) {
        return body.trim();
      }
      if (err.status === 403) {
        return this.translationService.translate('ENROLLED_VOLUNTEERS.ERRORS.FORBIDDEN');
      }
      return this.translationService.translate('ENROLLED_VOLUNTEERS.ERRORS.LOAD_FAILED');
    }
    return this.translationService.translate('ENROLLED_VOLUNTEERS.ERRORS.LOAD_FAILED');
  }
}
