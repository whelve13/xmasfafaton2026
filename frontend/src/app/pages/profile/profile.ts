import { CommonModule, DatePipe, isPlatformBrowser } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, DestroyRef, effect, inject, PLATFORM_ID, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { MatIcon } from '@angular/material/icon';
import { combineLatest, finalize } from 'rxjs';

import { TranslatePipe } from '../../common/pipes/translate-pipe';
import { AuthService } from '../../service/auth.service';
import {
  formatVerifiedMinutes,
  PublicParticipationItem,
  PublicProfileResponse,
  PublicProfileService,
} from '../../service/public-profile.service';
import { ProfileOverview } from './profile-overview/profile-overview';
import { EditPersonalDetails } from './edit-personal-details/edit-personal-details';
import { ProfileSettingsComponent } from './profile-settings/profile-settings';

const CATEGORY_COLORS: Record<string, string> = {
  SOCIAL: '#0067cc',
  ENVIRONMENT: '#15803d',
  EDUCATION: '#7c3aed',
  HEALTH: '#dc2626',
  SPORT: '#ea580c',
  CULTURE: '#db2777',
  FESTIVALS: '#d97706',
  TECHNOLOGY: '#0284c7',
  ANIMAL_CARE: '#0d9488',
  CHILDREN_AND_YOUTH: '#2563eb',
  HUMAN_RIGHTS: '#4f46e5',
};

@Component({
  selector: 'app-profile',
  standalone: true,
  imports: [
    CommonModule,
    DatePipe,
    RouterLink,
    MatIcon,
    TranslatePipe,
    ProfileOverview,
    EditPersonalDetails,
    ProfileSettingsComponent,
  ],
  templateUrl: './profile.html',
  styleUrl: './profile.scss',
})
export class ProfileComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly authService = inject(AuthService);
  private readonly publicProfileService = inject(PublicProfileService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly platformId = inject(PLATFORM_ID);

  readonly routeUserId = signal<string | null>(null);
  readonly requestedProjectId = signal<string | null>(null);
  readonly publicProfile = signal<PublicProfileResponse | null>(null);
  readonly profileLoading = signal<boolean>(false);
  readonly profileError = signal<'private' | 'not-found' | 'error' | null>(null);

  readonly showPersonalDetails = signal(false);
  readonly showSettings = signal(false);
  readonly copiedProfileLink = signal(false);
  readonly expandedProjectId = signal<string | null>(null);
  readonly highlightedProjectId = signal<string | null>(null);

  private lastLoadedUserId: string | null = null;

  readonly isOwnProfile = computed(() => {
    const paramId = this.routeUserId();
    const currentId = this.authService.currentUser()?.id ?? null;
    if (!paramId) return true;
    return currentId !== null && paramId === currentId;
  });

  readonly targetUserId = computed(() => {
    return this.routeUserId() ?? this.authService.currentUser()?.id ?? null;
  });

  readonly backRoute = computed(() => (this.authService.isAuthenticated() ? '/' : '/guest'));

  readonly totalHoursFormatted = computed(() =>
    formatVerifiedMinutes(this.publicProfile()?.stats.totalVerifiedMinutes ?? 0)
  );

  readonly formatDuration = formatVerifiedMinutes;

  constructor() {
    combineLatest([this.route.paramMap, this.route.queryParamMap])
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(([params, queryParams]) => {
        const userId = params.get('userId')?.trim() || null;
        const projectId = queryParams.get('project')?.trim() || null;

        this.routeUserId.set(userId);
        this.requestedProjectId.set(projectId);

        if (userId) {
          this.showPersonalDetails.set(false);
          this.showSettings.set(false);
        }

        if (projectId && this.publicProfile()) {
          this.applyProjectHighlight(projectId, this.publicProfile()!.projects);
        }
      });

    effect(() => {
      const uid = this.targetUserId();
      if (!uid) return;
      if (uid !== this.lastLoadedUserId) {
        this.loadProfile(uid);
      }
    });
  }

  private loadProfile(userId: string): void {
    this.lastLoadedUserId = userId;
    this.profileLoading.set(true);
    this.profileError.set(null);
    this.publicProfile.set(null);
    this.highlightedProjectId.set(null);
    this.expandedProjectId.set(null);

    this.publicProfileService
      .getPublicProfile(userId)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.profileLoading.set(false))
      )
      .subscribe({
        next: (data) => {
          this.publicProfile.set(data);
          const requested = this.requestedProjectId();
          if (requested) {
            this.applyProjectHighlight(requested, data.projects);
          }
        },
        error: (err: unknown) => {
          if (err instanceof HttpErrorResponse) {
            if (err.status === 403) {
              this.profileError.set('private');
              return;
            }
            if (err.status === 404) {
              this.profileError.set('not-found');
              return;
            }
          }
          this.profileError.set('error');
        },
      });
  }

  private applyProjectHighlight(projectId: string, projects: PublicParticipationItem[]): void {
    const match = projects.find((p) => p.eventId === projectId);
    if (!match) {
      this.highlightedProjectId.set(null);
      return;
    }

    this.highlightedProjectId.set(projectId);
    this.expandedProjectId.set(projectId);

    if (isPlatformBrowser(this.platformId)) {
      setTimeout(() => {
        const el = document.getElementById(`project-card-${projectId}`);
        el?.scrollIntoView({ behavior: 'smooth', block: 'center' });
      }, 120);
    }
  }

  toggleProjectExpand(eventId: string): void {
    this.expandedProjectId.update((curr) => (curr === eventId ? null : eventId));
  }

  togglePersonalDetails(): void {
    const shouldShow = !this.showPersonalDetails();
    this.showPersonalDetails.set(shouldShow);
    this.showSettings.set(false);
  }

  toggleSettings(): void {
    const shouldShow = !this.showSettings();
    this.showSettings.set(shouldShow);
    this.showPersonalDetails.set(false);
  }

  async copyProfileLink(): Promise<void> {
    if (!isPlatformBrowser(this.platformId)) return;
    const uid = this.targetUserId();
    if (!uid) return;
    const url = `${window.location.origin}/profil/${encodeURIComponent(uid)}`;
    try {
      await navigator.clipboard.writeText(url);
      this.copiedProfileLink.set(true);
      setTimeout(() => this.copiedProfileLink.set(false), 2500);
    } catch {
      // Clipboard API unavailable
    }
  }

  categoryColor(category: string): string {
    return CATEGORY_COLORS[category] ?? '#0067cc';
  }

  statusKey(item: PublicParticipationItem): string {
    if (item.attendanceStatus === 'PRESENT') return 'PROFILE.PUBLIC.STATUS.PRESENT';
    if (item.attendanceStatus === 'LATE') return 'PROFILE.PUBLIC.STATUS.LATE';
    if (item.attendanceStatus === 'ABSENT') return 'PROFILE.PUBLIC.STATUS.ABSENT';
    if (item.enrollmentStatus === 'COMPLETED') return 'PROFILE.PUBLIC.STATUS.COMPLETED';
    if (item.enrollmentStatus === 'CONFIRMED') return 'PROFILE.PUBLIC.STATUS.CONFIRMED';
    return 'PROFILE.PUBLIC.STATUS.ENROLLED';
  }

  statusTone(item: PublicParticipationItem): string {
    if (item.attendanceStatus === 'PRESENT' || item.enrollmentStatus === 'CONFIRMED' || item.enrollmentStatus === 'COMPLETED') {
      return 'verified';
    }
    if (item.attendanceStatus === 'LATE') return 'late';
    if (item.attendanceStatus === 'ABSENT') return 'absent';
    return 'enrolled';
  }
}
