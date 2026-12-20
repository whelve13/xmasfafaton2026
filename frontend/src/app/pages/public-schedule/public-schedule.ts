import { CommonModule, isPlatformBrowser } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, OnInit, PLATFORM_ID, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { TranslatePipe } from '../../common/pipes/translate-pipe';
import { PublicSchedule, PublicScheduleService, PublicShift } from './public-schedule.service';

export type ScheduleViewMode = 'timeline' | 'agenda';
export type CoverageFilter = 'ALL' | 'SHORTAGE' | 'COVERED';

export interface PositionedShift {
  shift: PublicShift;
  startMin: number;
  endMin: number;
  topPercent: number;
  heightPercent: number;
  lane: number;
  totalLanes: number;
}

const DAY_ORDER: Record<string, number> = {
  MONDAY: 1,
  TUESDAY: 2,
  WEDNESDAY: 3,
  THURSDAY: 4,
  FRIDAY: 5,
  SATURDAY: 6,
  SUNDAY: 7,
  MON: 1,
  TUE: 2,
  WED: 3,
  THU: 4,
  FRI: 5,
  SAT: 6,
  SUN: 7,
};

const DAY_LABELS: Record<string, string> = {
  MON: 'Monday',
  TUE: 'Tuesday',
  WED: 'Wednesday',
  THU: 'Thursday',
  FRI: 'Friday',
  SAT: 'Saturday',
  SUN: 'Sunday',
};

export function parseTimeToMinutes(hhmm: string): number {
  const m = /^(\d{1,2}):(\d{2})$/.exec(hhmm.trim());
  if (!m) {
    return 9 * 60;
  }
  return Number(m[1]) * 60 + Number(m[2]);
}

export function formatDayLabel(day: string): string {
  const clean = day.trim();
  if (!clean) {
    return 'Day';
  }
  const known = DAY_LABELS[clean.toUpperCase()];
  if (known) {
    return known;
  }
  return clean.charAt(0).toUpperCase() + clean.slice(1).toLowerCase();
}

export function initialsOf(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return 'V';
  }
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return (parts[0][0] + parts[1][0]).toUpperCase();
}

/**
 * Assigns non-overlapping horizontal lanes for shifts on the same day
 * and computes vertical percentage positions within [rangeStart, rangeEnd].
 */
export function layoutDayShifts(
  shifts: PublicShift[],
  rangeStartMin: number,
  rangeEndMin: number
): PositionedShift[] {
  const span = Math.max(60, rangeEndMin - rangeStartMin);
  const items = shifts
    .map((shift) => {
      const startMin = parseTimeToMinutes(shift.start);
      const endMin = Math.max(startMin + 30, parseTimeToMinutes(shift.end));
      return { shift, startMin, endMin };
    })
    .sort((a, b) => a.startMin - b.startMin || a.endMin - b.endMin);

  const laneEnds: number[] = [];
  const placed: Array<{ shift: PublicShift; startMin: number; endMin: number; lane: number }> = [];

  for (const item of items) {
    let assignedLane = laneEnds.findIndex((end) => end <= item.startMin);
    if (assignedLane === -1) {
      assignedLane = laneEnds.length;
      laneEnds.push(item.endMin);
    } else {
      laneEnds[assignedLane] = item.endMin;
    }
    placed.push({ ...item, lane: assignedLane });
  }

  const totalLanes = Math.max(1, laneEnds.length);

  return placed.map((p) => ({
    shift: p.shift,
    startMin: p.startMin,
    endMin: p.endMin,
    lane: p.lane,
    totalLanes,
    topPercent: ((p.startMin - rangeStartMin) / span) * 100,
    heightPercent: Math.max(8, ((p.endMin - p.startMin) / span) * 100),
  }));
}

@Component({
  selector: 'app-public-schedule',
  standalone: true,
  imports: [CommonModule, FormsModule, TranslatePipe],
  templateUrl: './public-schedule.html',
  styleUrl: './public-schedule.scss',
})
export class PublicScheduleComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly api = inject(PublicScheduleService);
  private readonly platformId = inject(PLATFORM_ID);

  readonly publicIdInput = signal<string>('');
  readonly loading = signal<boolean>(false);
  readonly errorMessage = signal<string | null>(null);
  readonly schedule = signal<PublicSchedule | null>(null);

  readonly viewMode = signal<ScheduleViewMode>('timeline');
  readonly selectedDay = signal<string>('');
  readonly searchQuery = signal<string>('');
  readonly coverageFilter = signal<CoverageFilter>('ALL');
  readonly activeShift = signal<PublicShift | null>(null);
  readonly copiedLink = signal<boolean>(false);
  readonly refreshing = signal<boolean>(false);

  readonly formatDay = formatDayLabel;
  readonly getInitials = initialsOf;

  readonly days = computed(() => {
    const sched = this.schedule();
    if (!sched) {
      return [];
    }
    const unique = Array.from(new Set(sched.shifts.map((s) => s.day)));
    return unique.sort((a, b) => {
      const oa = DAY_ORDER[a.toUpperCase()] ?? 99;
      const ob = DAY_ORDER[b.toUpperCase()] ?? 99;
      return oa - ob || a.localeCompare(b);
    });
  });

  readonly filteredShifts = computed(() => {
    const sched = this.schedule();
    if (!sched) {
      return [];
    }
    const q = this.searchQuery().trim().toLowerCase();
    const filter = this.coverageFilter();
    return sched.shifts.filter((s) => {
      if (filter === 'SHORTAGE' && s.covered) {
        return false;
      }
      if (filter === 'COVERED' && !s.covered) {
        return false;
      }
      if (q) {
        const inPost = s.post.toLowerCase().includes(q);
        const inVol = s.volunteers.some((v) => v.toLowerCase().includes(q));
        if (!inPost && !inVol) {
          return false;
        }
      }
      return true;
    });
  });

  readonly activeDayShifts = computed(() => {
    const day = this.selectedDay();
    return this.filteredShifts().filter((s) => !day || s.day === day);
  });

  readonly timelineBounds = computed(() => {
    const list = this.activeDayShifts();
    if (list.length === 0) {
      return { startHour: 8, endHour: 18 };
    }
    let minStart = 24 * 60;
    let maxEnd = 0;
    for (const s of list) {
      minStart = Math.min(minStart, parseTimeToMinutes(s.start));
      maxEnd = Math.max(maxEnd, parseTimeToMinutes(s.end));
    }
    const startHour = Math.max(0, Math.floor(minStart / 60) - 1);
    const endHour = Math.min(24, Math.ceil(maxEnd / 60) + 1);
    return { startHour, endHour: Math.max(startHour + 4, endHour) };
  });

  readonly hourTicks = computed(() => {
    const { startHour, endHour } = this.timelineBounds();
    const ticks: string[] = [];
    for (let h = startHour; h <= endHour; h++) {
      ticks.push(`${String(h).padStart(2, '0')}:00`);
    }
    return ticks;
  });

  readonly positionedShifts = computed(() => {
    const { startHour, endHour } = this.timelineBounds();
    return layoutDayShifts(this.activeDayShifts(), startHour * 60, endHour * 60);
  });

  readonly minSeats = computed(() =>
    (this.schedule()?.shifts ?? []).reduce((sum, s) => sum + s.min, 0),
  );

  readonly maxSeats = computed(() =>
    (this.schedule()?.shifts ?? []).reduce((sum, s) => sum + s.max, 0),
  );

  readonly requiredFilled = computed(() =>
    (this.schedule()?.shifts ?? []).reduce((sum, s) => sum + Math.min(s.volunteers.length, s.min), 0),
  );

  readonly totalAssigned = computed(() =>
    (this.schedule()?.shifts ?? []).reduce((sum, s) => sum + s.volunteers.length, 0),
  );

  readonly coveragePercent = computed(() => {
    const min = this.minSeats();
    if (min === 0) {
      return 100;
    }
    return Math.min(100, Math.round((this.requiredFilled() / min) * 100));
  });

  readonly publishedDateLabel = computed(() => {
    const ts = this.schedule()?.publishedAt;
    if (!ts) {
      return '';
    }
    return new Date(ts).toLocaleString();
  });

  ngOnInit(): void {
    const paramId =
      this.route.snapshot.paramMap.get('publicId') ??
      this.route.snapshot.paramMap.get('id') ??
      this.route.snapshot.queryParamMap.get('publicId') ??
      this.route.snapshot.queryParamMap.get('id');

    if (isPlatformBrowser(this.platformId) && window.matchMedia?.('(max-width: 640px)').matches) {
      this.viewMode.set('agenda');
    }

    if (paramId) {
      this.publicIdInput.set(paramId);
      void this.loadSchedule(paramId);
    }
  }

  async loadSchedule(publicId?: string): Promise<void> {
    const id = (publicId ?? this.publicIdInput()).trim();
    if (!id) {
      this.errorMessage.set('Enter a published schedule ID to view.');
      return;
    }
    this.loading.set(true);
    this.errorMessage.set(null);
    this.activeShift.set(null);
    try {
      const data = await firstValueFrom(this.api.getSchedule(id));
      this.schedule.set(data);
      const availableDays = this.days();
      this.selectedDay.set(availableDays[0] ?? '');
    } catch (err) {
      this.schedule.set(null);
      if (err instanceof HttpErrorResponse && err.status === 404) {
        this.errorMessage.set('This schedule is not available. The link may be wrong or the organizer withdrew it.');
      } else {
        this.errorMessage.set('Could not load the public schedule. Please check the link and try again.');
      }
    } finally {
      this.loading.set(false);
    }
  }

  /** Refetches the published schedule; worked hours update live, names stay frozen until republished. */
  async refresh(): Promise<void> {
    const id = this.schedule()?.publicId ?? this.publicIdInput().trim();
    if (!id || this.refreshing()) {
      return;
    }
    this.refreshing.set(true);
    const day = this.selectedDay();
    try {
      const data = await firstValueFrom(this.api.getSchedule(id));
      this.schedule.set(data);
      this.errorMessage.set(null);
      this.selectedDay.set(this.days().includes(day) ? day : (this.days()[0] ?? ''));
    } catch (err) {
      this.schedule.set(null);
      this.errorMessage.set(
        err instanceof HttpErrorResponse && err.status === 404
          ? 'This schedule is not available. The link may be wrong or the organizer withdrew it.'
          : 'Could not refresh the schedule. Please try again.'
      );
    } finally {
      this.refreshing.set(false);
    }
  }

  selectShift(shift: PublicShift): void {
    this.activeShift.set(shift);
  }

  closeDrawer(): void {
    this.activeShift.set(null);
  }

  async copyPublicLink(): Promise<void> {
    if (!isPlatformBrowser(this.platformId)) {
      return;
    }
    try {
      await navigator.clipboard.writeText(window.location.href);
      this.copiedLink.set(true);
      setTimeout(() => this.copiedLink.set(false), 2000);
    } catch {
      this.copiedLink.set(false);
    }
  }
}
