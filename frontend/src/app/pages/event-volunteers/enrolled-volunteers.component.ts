import { CommonModule, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { finalize, firstValueFrom, Subscription, timeout } from 'rxjs';
import {
  CoordinatorGrantDialogComponent,
  GrantTarget,
  scopeKey,
} from '../shift-planning/organizer-console/coordinator-grant-dialog';
import {
  CoordinatorEntry,
  OrganizerConsoleService,
  organizerError,
  ScopeShift,
} from '../shift-planning/organizer-console/organizer-console.service';
import { ROUTE_HELPERS } from '../../config/routes.config';
import { USER_ROLES } from '../../config/roles.config';
import { AuthService } from '../../service/auth.service';
import { TranslatePipe } from '../../common/pipes/translate-pipe';
import { TranslationService } from '../../service/translation.service';
import { ShiftWorkflowNavComponent } from '../shift-planning/shift-workflow-nav.component';
import {
  EnrolledVolunteerView,
  EnrolledVolunteersService,
  EnrollmentAttendanceStatus,
} from './enrolled-volunteers.service';

export type VolunteerStatusFilter = 'ALL' | EnrollmentAttendanceStatus;

/** Whether the coordinator column can be shown: it needs the shift plan and organizer rights. */
export type CoordinatorAccessState = 'idle' | 'loading' | 'ready' | 'no-plan' | 'forbidden' | 'error';

interface GrantDialogState {
  target: GrantTarget;
  existing: CoordinatorEntry | null;
  revoke: boolean;
}

@Component({
  selector: 'app-enrolled-volunteers',
  standalone: true,
  imports: [
    CommonModule,
    DatePipe,
    RouterLink,
    MatIconModule,
    TranslatePipe,
    ShiftWorkflowNavComponent,
    CoordinatorGrantDialogComponent,
  ],
  templateUrl: './enrolled-volunteers.component.html',
  styleUrl: './enrolled-volunteers.component.scss',
})
export class EnrolledVolunteersComponent {
  private readonly api = inject(EnrolledVolunteersService);
  private readonly route = inject(ActivatedRoute);
  private readonly authService = inject(AuthService);
  private readonly translationService = inject(TranslationService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly access = inject(OrganizerConsoleService);

  readonly eventId = signal('');
  readonly volunteers = signal<EnrolledVolunteerView[]>([]);
  readonly loading = signal(false);
  readonly errorMessage = signal('');
  readonly successMessage = signal('');
  readonly searchQuery = signal('');
  readonly statusFilter = signal<VolunteerStatusFilter>('ALL');

  private activeLoadSub: Subscription | null = null;

  readonly isOrganizer = computed(
    () =>
      this.authService.hasRole(USER_ROLES.NGO) ||
      this.authService.hasRole(USER_ROLES.MODERATOR) ||
      this.authService.hasRole(USER_ROLES.ADMIN),
  );
  readonly currentUserId = signal<string | null>(null);

  readonly coordinatorState = signal<CoordinatorAccessState>('idle');
  readonly coordinators = signal<CoordinatorEntry[]>([]);
  readonly scopeShifts = signal<ScopeShift[]>([]);
  readonly grantDialog = signal<GrantDialogState | null>(null);
  readonly coordinatorNotice = signal('');

  /** Grants that give access now, by account id. */
  readonly activeGrants = computed(
    () => new Map(this.coordinators().filter((c) => c.active !== false).map((c) => [c.userId, c])),
  );
  /** Stored grants that give no access (withdrawn, disabled account or re-enrolled). */
  readonly pausedGrants = computed(() => this.coordinators().filter((c) => c.active === false));
  readonly showRoles = computed(() => this.coordinatorState() === 'ready');
  readonly hasCsvOnly = computed(() => this.volunteers().some((v) => !v.userId));
  readonly shiftPlanUrl = computed(() => ROUTE_HELPERS.eventShifts(this.eventId()));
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
    this.fromModeration()
      ? ROUTE_HELPERS.moderation()
      : ROUTE_HELPERS.adminEvent(),
  );
  readonly fromModeration = signal(false);

  constructor() {
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((qp) => {
      this.fromModeration.set(qp.get('from') === 'moderation');
    });
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const id = params.get('id')?.trim() ?? '';
      if (!id) {
        this.errorMessage.set(this.translationService.translate('ENROLLED_VOLUNTEERS.ERRORS.MISSING_EVENT_ID'));
        return;
      }
      if (id !== this.eventId()) {
        this.eventId.set(id);
        this.loadVolunteers();
        void this.loadCoordinators();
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

  /** Coordinator grants and the shift list. Organizers only; the server checks ownership again. */
  async loadCoordinators(): Promise<void> {
    const id = this.eventId();
    if (!id || !this.isOrganizer()) return;
    this.currentUserId.set(this.authService.getSubject());
    this.coordinatorState.set('loading');
    try {
      const [view, shifts] = await Promise.all([
        firstValueFrom(this.access.access(id)),
        firstValueFrom(this.access.scopeShifts(id)),
      ]);
      this.coordinators.set(view.coordinators);
      this.scopeShifts.set(shifts);
      this.coordinatorState.set('ready');
    } catch (err) {
      const problem = organizerError(err, '');
      this.coordinators.set([]);
      this.coordinatorState.set(
        problem.code === 'NO_PLAN' ? 'no-plan' : problem.status === 403 ? 'forbidden' : 'error',
      );
    }
  }

  grantOf(volunteer: EnrolledVolunteerView): CoordinatorEntry | null {
    return volunteer.userId ? (this.activeGrants().get(volunteer.userId) ?? null) : null;
  }

  isSelf(volunteer: EnrolledVolunteerView): boolean {
    return volunteer.userId !== null && volunteer.userId === this.currentUserId();
  }

  scopeText(grant: CoordinatorEntry): string {
    const { key, params } = scopeKey(grant);
    return this.translationService.translate(key, params);
  }

  openGrant(volunteer: EnrolledVolunteerView, revoke = false): void {
    if (!volunteer.userId || this.isSelf(volunteer)) return;
    this.coordinatorNotice.set('');
    this.grantDialog.set({
      target: { name: volunteer.fullName, userId: volunteer.userId },
      existing: this.grantOf(volunteer),
      revoke,
    });
  }

  openPaused(grant: CoordinatorEntry, revoke: boolean): void {
    this.coordinatorNotice.set('');
    this.grantDialog.set({
      target: { name: grant.name ?? grant.userId, userId: grant.userId },
      existing: grant,
      revoke,
    });
  }

  closeGrantDialog(): void {
    this.grantDialog.set(null);
  }

  async onGrantSaved(entry: CoordinatorEntry): Promise<void> {
    const dialog = this.grantDialog();
    const name = dialog?.target.name ?? entry.name ?? '';
    const wasActive = dialog?.existing?.active !== false && dialog?.existing != null;
    this.grantDialog.set(null);
    this.coordinatorNotice.set(
      this.translationService.translate(wasActive ? 'COORDINATOR.PAGE.UPDATED' : 'COORDINATOR.PAGE.GRANTED', { name }),
    );
    await this.loadCoordinators();
  }

  async onGrantRevoked(): Promise<void> {
    const name = this.grantDialog()?.target.name ?? '';
    this.grantDialog.set(null);
    this.coordinatorNotice.set(this.translationService.translate('COORDINATOR.PAGE.REVOKED', { name }));
    await this.loadCoordinators();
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
