import { CommonModule, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { finalize } from 'rxjs';
import { ROUTE_HELPERS } from '../../config/routes.config';
import { USER_ROLES } from '../../config/roles.config';
import { AuthService } from '../../service/auth.service';
import {
  EnrolledVolunteerView,
  EnrolledVolunteersService,
  EnrollmentAttendanceStatus,
  EnrollmentImportSummary,
} from './enrolled-volunteers.service';

export type VolunteerStatusFilter = 'ALL' | EnrollmentAttendanceStatus;

@Component({
  selector: 'app-enrolled-volunteers',
  standalone: true,
  imports: [CommonModule, DatePipe, RouterLink, MatIconModule],
  templateUrl: './enrolled-volunteers.component.html',
  styleUrl: './enrolled-volunteers.component.scss',
})
export class EnrolledVolunteersComponent {
  private readonly api = inject(EnrolledVolunteersService);
  private readonly route = inject(ActivatedRoute);
  private readonly authService = inject(AuthService);
  private readonly destroyRef = inject(DestroyRef);

  readonly eventId = signal('');
  readonly volunteers = signal<EnrolledVolunteerView[]>([]);
  readonly loading = signal(false);
  readonly importing = signal(false);
  readonly errorMessage = signal('');
  readonly importSummary = signal<EnrollmentImportSummary | null>(null);
  readonly searchQuery = signal('');
  readonly statusFilter = signal<VolunteerStatusFilter>('ALL');

  readonly isOrganizer = computed(() => this.authService.hasRole(USER_ROLES.NGO));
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

  readonly shiftPlanUrl = computed(() => ROUTE_HELPERS.eventShifts(this.eventId()));
  readonly shiftImportUrl = computed(() => ROUTE_HELPERS.eventImport(this.eventId()));
  readonly backUrl = computed(() =>
    this.authService.hasRole(USER_ROLES.MODERATOR)
      ? ROUTE_HELPERS.moderation()
      : ROUTE_HELPERS.adminEvent(),
  );

  constructor() {
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const id = params.get('id')?.trim() ?? '';
      if (!id) {
        this.errorMessage.set('Missing event identifier in the URL.');
        return;
      }
      if (id !== this.eventId()) {
        this.eventId.set(id);
        this.importSummary.set(null);
        this.loadVolunteers();
      }
    });
  }

  loadVolunteers(): void {
    const id = this.eventId();
    if (!id) return;

    this.loading.set(true);
    this.errorMessage.set('');
    this.api
      .getEnrolledVolunteers(id)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.loading.set(false)),
      )
      .subscribe({
        next: (rows) => this.volunteers.set(rows),
        error: (err: unknown) => this.errorMessage.set(this.extractErrorMessage(err)),
      });
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file || this.importing()) return;

    const id = this.eventId();
    if (!id) return;

    this.importing.set(true);
    this.errorMessage.set('');
    this.importSummary.set(null);

    this.api
      .importCsv(id, file)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.importing.set(false)),
      )
      .subscribe({
        next: (summary) => {
          this.importSummary.set(summary);
          this.loadVolunteers();
        },
        error: (err: unknown) => this.errorMessage.set(this.extractErrorMessage(err)),
      });
  }

  setFilter(filter: VolunteerStatusFilter): void {
    this.statusFilter.set(filter);
  }

  onSearchInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.searchQuery.set(input.value);
  }

  dismissSummary(): void {
    this.importSummary.set(null);
  }

  sourceLabel(source: EnrolledVolunteerView['source']): string {
    switch (source) {
      case 'CSV':
        return 'CSV';
      case 'BOTH':
        return 'Portal + CSV';
      default:
        return 'Portal';
    }
  }

  statusLabel(status: EnrollmentAttendanceStatus): string {
    switch (status) {
      case 'PRESENT':
        return 'Present';
      case 'LATE':
        return 'Late';
      case 'ABSENT':
        return 'Absent';
      default:
        return 'Pending';
    }
  }

  private extractErrorMessage(err: unknown): string {
    if (err instanceof HttpErrorResponse) {
      const body = err.error as { message?: string } | string | null | undefined;
      if (body && typeof body === 'object' && typeof body.message === 'string' && body.message.trim()) {
        return body.message.trim();
      }
      if (typeof body === 'string' && body.trim()) {
        return body.trim();
      }
      if (err.status === 403) {
        return 'You do not have permission to view enrolled volunteers for this event.';
      }
      return err.message || 'Could not load enrolled volunteers.';
    }
    return 'An unexpected error occurred. Please try again.';
  }
}
