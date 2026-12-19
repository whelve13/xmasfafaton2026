import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { TranslatePipe } from '../../common/pipes/translate-pipe';
import { ROUTE_HELPERS } from '../../config/routes.config';
import {
  GetAllEventsGQL,
  GetAllEventsQuery,
  GetEventByIdGQL,
  GetEventsCreatedByCurrentUserGQL,
} from '../../core/graphql/services.private';
import { AuthService } from '../../service/auth.service';
import { EnrollmentService } from '../../service/enrollment.service';
import {
  CoordinatedEvent,
  extractIcsFileName,
  MyEventShifts,
  MyShiftsService,
  saveBlobFile,
} from '../../service/my-shifts.service';
import { TranslationService } from '../../service/translation.service';

type GraphQlEvent = GetAllEventsQuery['getAllEvents'][number];

export type CalendarItemKind = 'enrolled' | 'shift' | 'coordinated' | 'organized';
export type CalendarFilter = 'all' | CalendarItemKind;
export type CalendarViewMode = 'month' | 'agenda';

export interface CalendarItem {
  id: string;
  kind: CalendarItemKind;
  eventId: string;
  shiftId?: string;
  dateKey: string | null;
  sortTime: string;
  title: string;
  subtitle?: string;
  subtitleKey?: string;
  timeRange?: string;
  location?: string | null;
  description?: string | null;
  statusLabel: string;
  checkInCode?: string | null;
  canDownloadIcs: boolean;
  routeLink?: string;
}

export interface CalendarCell {
  date: Date;
  dateKey: string;
  dayNumber: number;
  inCurrentMonth: boolean;
  isToday: boolean;
  items: CalendarItem[];
}

export interface AgendaGroup {
  dateKey: string;
  label: string;
  isToday: boolean;
  items: CalendarItem[];
}

const ISO_DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/;

export function toLocalDateKey(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function parseLocalDateFromKey(dateKey: string): Date | null {
  const match = ISO_DATE_RE.exec(dateKey.trim());
  if (!match) return null;
  const year = Number(match[1]);
  const month = Number(match[2]) - 1;
  const day = Number(match[3]);
  const d = new Date(year, month, day);
  if (d.getFullYear() !== year || d.getMonth() !== month || d.getDate() !== day) {
    return null;
  }
  return d;
}

export function extractDateKey(raw?: string | null): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  if (ISO_DATE_RE.test(trimmed)) {
    return parseLocalDateFromKey(trimmed) ? trimmed : null;
  }
  const parsed = new Date(trimmed);
  if (Number.isNaN(parsed.getTime())) return null;
  return toLocalDateKey(parsed);
}

export function resolveClientShiftDate(day: string, baseDateRaw?: string | null): string | null {
  const trimmed = day.trim();
  const upper = trimmed.toUpperCase();
  if (upper === 'SAT' || upper === 'SUN') {
    const baseKey = extractDateKey(baseDateRaw);
    if (!baseKey) return null;
    const baseDate = parseLocalDateFromKey(baseKey);
    if (!baseDate) return null;
    const targetDow = upper === 'SAT' ? 6 : 0;
    const diff = (targetDow - baseDate.getDay() + 7) % 7;
    const resolved = new Date(baseDate.getFullYear(), baseDate.getMonth(), baseDate.getDate() + diff);
    return toLocalDateKey(resolved);
  }
  return extractDateKey(trimmed);
}

export function formatTimeFromIso(raw?: string | null, locale = 'ro-RO'): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed || ISO_DATE_RE.test(trimmed)) return null;
  const parsed = new Date(trimmed);
  if (Number.isNaN(parsed.getTime())) return null;
  return parsed.toLocaleTimeString(locale, { hour: '2-digit', minute: '2-digit', hour12: false });
}

export function buildMonthDates(year: number, monthIndex: number): Date[] {
  const firstOfMonth = new Date(year, monthIndex, 1);
  const lastOfMonth = new Date(year, monthIndex + 1, 0);
  // Monday-first week: Mon=0 ... Sun=6
  const startOffset = (firstOfMonth.getDay() + 6) % 7;
  const endOffset = (6 - ((lastOfMonth.getDay() + 6) % 7) + 7) % 7;
  const totalCells = startOffset + lastOfMonth.getDate() + endOffset;
  const dates: Date[] = [];
  for (let i = -startOffset; i < totalCells - startOffset; i++) {
    dates.push(new Date(year, monthIndex, 1 + i));
  }
  return dates;
}

@Component({
  selector: 'app-calendar',
  standalone: true,
  imports: [CommonModule, RouterLink, MatIconModule, MatProgressSpinnerModule, TranslatePipe],
  templateUrl: './calendar.html',
  styleUrl: './calendar.scss',
})
export class CalendarComponent implements OnInit {
  readonly authService = inject(AuthService);
  private readonly enrollmentService = inject(EnrollmentService);
  private readonly myShiftsService = inject(MyShiftsService);
  private readonly getAllEventsGQL = inject(GetAllEventsGQL);
  private readonly getEventByIdGQL = inject(GetEventByIdGQL);
  private readonly getEventsCreatedByCurrentUserGQL = inject(GetEventsCreatedByCurrentUserGQL);
  readonly translationService = inject(TranslationService);

  readonly todayKey = toLocalDateKey(new Date());

  readonly isLoading = signal(false);
  readonly loadError = signal<string | null>(null);
  readonly icsError = signal<string | null>(null);
  readonly downloadingKey = signal<string | null>(null);

  readonly viewMode = signal<CalendarViewMode>('month');
  readonly activeFilter = signal<CalendarFilter>('all');

  private readonly now = new Date();
  readonly viewYear = signal(this.now.getFullYear());
  readonly viewMonth = signal(this.now.getMonth());
  readonly selectedDateKey = signal(this.todayKey);
  readonly selectedItemId = signal<string | null>(null);

  readonly allItems = signal<CalendarItem[]>([]);
  readonly hasShifts = computed(() => this.allItems().some((i) => i.kind === 'shift'));
  readonly hasCoordinated = computed(() => this.allItems().some((i) => i.kind === 'coordinated'));
  readonly hasOrganized = computed(() => this.allItems().some((i) => i.kind === 'organized'));

  readonly filteredItems = computed(() => {
    const filter = this.activeFilter();
    const items = this.allItems();
    const subset = filter === 'all' ? items : items.filter((item) => item.kind === filter);
    return [...subset].sort(
      (a, b) =>
        (a.dateKey ?? '9999-99-99').localeCompare(b.dateKey ?? '9999-99-99') ||
        a.sortTime.localeCompare(b.sortTime) ||
        a.title.localeCompare(b.title),
    );
  });

  readonly itemsByDate = computed(() => {
    const map = new Map<string, CalendarItem[]>();
    for (const item of this.filteredItems()) {
      if (!item.dateKey) continue;
      const list = map.get(item.dateKey);
      if (list) {
        list.push(item);
      } else {
        map.set(item.dateKey, [item]);
      }
    }
    return map;
  });

  readonly unscheduledItems = computed(() =>
    this.filteredItems().filter((item) => item.dateKey === null),
  );

  readonly weekdayLabels = computed(() => {
    const locale = this.translationService.currentLocale();
    const mondayRef = new Date(2026, 11, 14); // 2026-12-14 is a Monday
    return Array.from({ length: 7 }, (_, i) => {
      const d = new Date(mondayRef.getFullYear(), mondayRef.getMonth(), mondayRef.getDate() + i);
      return new Intl.DateTimeFormat(locale, { weekday: 'short' }).format(d);
    });
  });

  readonly monthTitle = computed(() => {
    const locale = this.translationService.currentLocale();
    const d = new Date(this.viewYear(), this.viewMonth(), 1);
    return new Intl.DateTimeFormat(locale, { month: 'long', year: 'numeric' }).format(d);
  });

  readonly calendarCells = computed<CalendarCell[]>(() => {
    const year = this.viewYear();
    const month = this.viewMonth();
    const byDate = this.itemsByDate();
    return buildMonthDates(year, month).map((date) => {
      const dateKey = toLocalDateKey(date);
      return {
        date,
        dateKey,
        dayNumber: date.getDate(),
        inCurrentMonth: date.getMonth() === month && date.getFullYear() === year,
        isToday: dateKey === this.todayKey,
        items: byDate.get(dateKey) ?? [],
      };
    });
  });

  readonly selectedDayLabel = computed(() => {
    const parsed = parseLocalDateFromKey(this.selectedDateKey());
    if (!parsed) return this.selectedDateKey();
    const locale = this.translationService.currentLocale();
    return new Intl.DateTimeFormat(locale, {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
      year: 'numeric',
    }).format(parsed);
  });

  readonly selectedDayItems = computed(
    () => this.itemsByDate().get(this.selectedDateKey()) ?? [],
  );

  readonly upcomingItems = computed(() =>
    this.filteredItems()
      .filter((item) => item.dateKey !== null && item.dateKey >= this.todayKey)
      .slice(0, 6),
  );

  readonly agendaGroups = computed<AgendaGroup[]>(() => {
    const locale = this.translationService.currentLocale();
    const groups: AgendaGroup[] = [];
    for (const [dateKey, items] of this.itemsByDate().entries()) {
      const parsed = parseLocalDateFromKey(dateKey);
      const label = parsed
        ? new Intl.DateTimeFormat(locale, {
            weekday: 'long',
            day: 'numeric',
            month: 'long',
            year: 'numeric',
          }).format(parsed)
        : dateKey;
      groups.push({
        dateKey,
        label,
        isToday: dateKey === this.todayKey,
        items,
      });
    }
    return groups.sort((a, b) => a.dateKey.localeCompare(b.dateKey));
  });

  readonly totalScheduledCount = computed(() => this.filteredItems().length);

  ngOnInit(): void {
    if (this.authService.isAuthenticated()) {
      void this.loadCalendar();
    }
  }

  login(): void {
    void this.authService.login();
  }

  async loadCalendar(): Promise<void> {
    this.isLoading.set(true);
    this.loadError.set(null);

    try {
      const locale = this.translationService.currentLocale();
      const eventsById = new Map<string, GraphQlEvent>();

      const [enrollmentsResult, allEventsResult, shiftsResult, coordResult, orgEventsResult] =
        await Promise.allSettled([
          this.enrollmentService.isVolunteer()
            ? this.enrollmentService.fetchCurrentUserEnrollments()
            : Promise.resolve([]),
          firstValueFrom(this.getAllEventsGQL.fetch({ fetchPolicy: 'network-only' })),
          firstValueFrom(this.myShiftsService.getMine()),
          firstValueFrom(this.myShiftsService.getCoordinated()),
          this.authService.canManageEvents()
            ? firstValueFrom(this.getEventsCreatedByCurrentUserGQL.fetch({ fetchPolicy: 'network-only' }))
            : Promise.resolve(null),
        ]);

      if (allEventsResult.status === 'fulfilled') {
        for (const ev of allEventsResult.value.data?.getAllEvents ?? []) {
          if (ev?.id) eventsById.set(ev.id, ev);
        }
      }

      const orgEvents: GraphQlEvent[] =
        orgEventsResult.status === 'fulfilled' && orgEventsResult.value
          ? ((orgEventsResult.value.data?.getEventsCreatedByCurrentUser ?? []) as GraphQlEvent[])
          : [];
      for (const ev of orgEvents) {
        if (ev?.id) eventsById.set(ev.id, ev);
      }

      const enrollments =
        enrollmentsResult.status === 'fulfilled' ? enrollmentsResult.value : [];
      const myShifts: MyEventShifts[] =
        shiftsResult.status === 'fulfilled' ? shiftsResult.value : [];
      const coordinated: CoordinatedEvent[] =
        coordResult.status === 'fulfilled' ? coordResult.value : [];

      // Fetch missing event details for enrolled or coordinated events not in getAllEvents.
      const neededIds = new Set<string>();
      for (const enr of enrollments) {
        if (enr.eventId && !eventsById.has(enr.eventId)) neededIds.add(enr.eventId);
      }
      for (const ev of myShifts) {
        if (ev.eventId && !eventsById.has(ev.eventId)) neededIds.add(ev.eventId);
      }
      for (const c of coordinated) {
        if (c.eventId && !eventsById.has(c.eventId)) neededIds.add(c.eventId);
      }

      if (neededIds.size > 0) {
        const fetched = await Promise.allSettled(
          [...neededIds].map((id) =>
            firstValueFrom(this.getEventByIdGQL.fetch({ variables: { id }, fetchPolicy: 'cache-first' })),
          ),
        );
        for (const res of fetched) {
          if (res.status === 'fulfilled') {
            const ev = res.value.data?.getEventById as GraphQlEvent | undefined;
            if (ev?.id) eventsById.set(ev.id, ev);
          }
        }
      }

      const items: CalendarItem[] = [];

      // 1. Volunteer assigned shifts
      for (const ev of myShifts) {
        const gqlEvent = eventsById.get(ev.eventId);
        const baseDateRaw = ev.startDate || gqlEvent?.details.startTime || null;
        const eventTitle = ev.title || gqlEvent?.details.title || 'Volunteer event';
        const location = ev.location || gqlEvent?.details.location || null;

        for (const s of ev.shifts) {
          const dateKey = s.date ? extractDateKey(s.date) : resolveClientShiftDate(s.shift.day, baseDateRaw);
          items.push({
            id: `shift:${ev.eventId}:${s.shift.shiftId}`,
            kind: 'shift',
            eventId: ev.eventId,
            shiftId: s.shift.shiftId,
            dateKey,
            sortTime: s.shift.start,
            title: eventTitle,
            subtitle: s.shift.post,
            timeRange: `${s.shift.start}–${s.shift.end}`,
            location,
            description: gqlEvent?.details.description ?? null,
            statusLabel: s.status,
            checkInCode: s.checkInCode ?? null,
            canDownloadIcs: true,
          });
        }
      }

      // 2. Volunteer enrolled events
      const seenEnrolled = new Set<string>();
      for (const enr of enrollments) {
        if (!enr.eventId || seenEnrolled.has(enr.eventId)) continue;
        seenEnrolled.add(enr.eventId);
        const ev = eventsById.get(enr.eventId);
        if (!ev) continue;
        const dateKey = extractDateKey(ev.details.startTime);
        const startClock = formatTimeFromIso(ev.details.startTime, locale);
        const endClock = formatTimeFromIso(ev.details.endTime, locale);
        const timeRange = startClock ? (endClock ? `${startClock}–${endClock}` : startClock) : undefined;
        items.push({
          id: `enrolled:${ev.id}`,
          kind: 'enrolled',
          eventId: ev.id,
          dateKey,
          sortTime: startClock ?? '00:00',
          title: ev.details.title,
          subtitleKey: `PROFILE.TAGLINE_CATEGORY.${ev.category}`,
          timeRange,
          location: ev.details.location ?? null,
          description: ev.details.description ?? null,
          statusLabel: enr.status,
          canDownloadIcs: myShifts.some((m) => m.eventId === ev.id && m.shifts.length > 0),
          routeLink: ROUTE_HELPERS.projects(),
        });
      }

      // 3. Coordinated events
      for (const coord of coordinated) {
        const ev = eventsById.get(coord.eventId);
        const startRaw = coord.startDate || ev?.details.startTime || null;
        const dateKey = extractDateKey(startRaw);
        const startClock = formatTimeFromIso(ev?.details.startTime, locale);
        items.push({
          id: `coord:${coord.eventId}`,
          kind: 'coordinated',
          eventId: coord.eventId,
          dateKey,
          sortTime: startClock ?? '00:00',
          title: coord.title || ev?.details.title || 'Coordinated event',
          subtitle:
            coord.allShifts
              ? 'All shifts'
              : coord.shiftIds.length > 0
                ? `${coord.shiftIds.length} shift${coord.shiftIds.length === 1 ? '' : 's'}`
                : undefined,
          timeRange: startClock ?? undefined,
          location: coord.location || ev?.details.location || null,
          description: ev?.details.description ?? null,
          statusLabel: 'COORDINATOR',
          canDownloadIcs: false,
          routeLink: ROUTE_HELPERS.eventCheckIn(coord.eventId),
        });
      }

      // 4. Organized events (NGO / Moderator)
      for (const ev of orgEvents) {
        if (!ev?.id) continue;
        const dateKey = extractDateKey(ev.details.startTime);
        const startClock = formatTimeFromIso(ev.details.startTime, locale);
        const endClock = formatTimeFromIso(ev.details.endTime, locale);
        const timeRange = startClock ? (endClock ? `${startClock}–${endClock}` : startClock) : undefined;
        items.push({
          id: `org:${ev.id}`,
          kind: 'organized',
          eventId: ev.id,
          dateKey,
          sortTime: startClock ?? '00:00',
          title: ev.details.title,
          subtitleKey: `PROFILE.TAGLINE_CATEGORY.${ev.category}`,
          timeRange,
          location: ev.details.location ?? null,
          description: ev.details.description ?? null,
          statusLabel: ev.status,
          canDownloadIcs: false,
          routeLink: ROUTE_HELPERS.eventShifts(ev.id),
        });
      }

      this.allItems.set(items);
      this.focusRelevantDate(items);
    } catch {
      this.loadError.set(this.translationService.translate('CALENDAR_PAGE.ERRORS.LOAD_FAILED'));
    } finally {
      this.isLoading.set(false);
    }
  }

  private focusRelevantDate(items: CalendarItem[]): void {
    const dated = items
      .filter((i): i is CalendarItem & { dateKey: string } => i.dateKey !== null)
      .sort((a, b) => a.dateKey.localeCompare(b.dateKey));
    if (dated.length === 0) return;

    const currentMonthPrefix = this.todayKey.slice(0, 7);
    const hasToday = dated.some((i) => i.dateKey === this.todayKey);
    if (hasToday) {
      this.jumpToDate(this.todayKey);
      return;
    }

    const inCurrentMonth = dated.find((i) => i.dateKey.startsWith(currentMonthPrefix) && i.dateKey >= this.todayKey)
      ?? dated.find((i) => i.dateKey.startsWith(currentMonthPrefix));
    if (inCurrentMonth) {
      this.jumpToDate(inCurrentMonth.dateKey);
      return;
    }

    const nextUpcoming = dated.find((i) => i.dateKey >= this.todayKey);
    this.jumpToDate((nextUpcoming ?? dated[dated.length - 1]).dateKey);
  }

  prevMonth(): void {
    const month = this.viewMonth();
    if (month === 0) {
      this.viewYear.update((y) => y - 1);
      this.viewMonth.set(11);
    } else {
      this.viewMonth.set(month - 1);
    }
  }

  nextMonth(): void {
    const month = this.viewMonth();
    if (month === 11) {
      this.viewYear.update((y) => y + 1);
      this.viewMonth.set(0);
    } else {
      this.viewMonth.set(month + 1);
    }
  }

  goToToday(): void {
    this.jumpToDate(this.todayKey);
  }

  jumpToDate(dateKey: string, highlightItemId?: string): void {
    const parsed = parseLocalDateFromKey(dateKey);
    if (!parsed) return;
    this.viewYear.set(parsed.getFullYear());
    this.viewMonth.set(parsed.getMonth());
    this.selectedDateKey.set(dateKey);
    if (highlightItemId) {
      this.selectedItemId.set(highlightItemId);
    }
  }

  selectCell(cell: CalendarCell): void {
    this.selectedDateKey.set(cell.dateKey);
    this.selectedItemId.set(null);
    if (!cell.inCurrentMonth) {
      this.viewYear.set(cell.date.getFullYear());
      this.viewMonth.set(cell.date.getMonth());
    }
  }

  selectChip(item: CalendarItem, event: Event): void {
    event.stopPropagation();
    if (item.dateKey) {
      this.jumpToDate(item.dateKey, item.id);
    } else {
      this.selectedItemId.set(item.id);
    }
  }

  setFilter(filter: CalendarFilter): void {
    this.activeFilter.set(filter);
  }

  setViewMode(mode: CalendarViewMode): void {
    this.viewMode.set(mode);
  }

  formatShortDate(dateKey: string | null): string {
    if (!dateKey) return '';
    const parsed = parseLocalDateFromKey(dateKey);
    if (!parsed) return dateKey;
    return new Intl.DateTimeFormat(this.translationService.currentLocale(), {
      day: 'numeric',
      month: 'short',
    }).format(parsed);
  }

  isDownloading(key: string): boolean {
    return this.downloadingKey() === key;
  }

  async downloadIcs(eventId?: string, shiftId?: string): Promise<void> {
    const key = eventId && shiftId ? `${eventId}:${shiftId}` : eventId ? `event:${eventId}` : 'all';
    if (this.downloadingKey() !== null) return;
    this.downloadingKey.set(key);
    this.icsError.set(null);

    const fallback = shiftId
      ? `shift-${shiftId}.ics`
      : eventId
        ? 'event-shifts.ics'
        : 'volunteer-shifts.ics';

    try {
      const response = await firstValueFrom(this.myShiftsService.downloadIcs(eventId, shiftId));
      const blob = response.body;
      if (!blob) {
        this.icsError.set('The calendar file was empty. Please try again.');
        return;
      }
      const fileName = extractIcsFileName(response.headers.get('Content-Disposition'), fallback);
      saveBlobFile(blob, fileName);
    } catch (err: unknown) {
      this.icsError.set(await this.extractIcsError(err));
    } finally {
      this.downloadingKey.set(null);
    }
  }

  private async extractIcsError(err: unknown): Promise<string> {
    if (err instanceof HttpErrorResponse) {
      if (err.error instanceof Blob) {
        try {
          const parsed = JSON.parse(await err.error.text()) as { message?: string };
          if (parsed?.message?.trim()) {
            return parsed.message.trim();
          }
        } catch {
          // Fall through to generic message.
        }
      }
      if (err.status === 409) {
        return 'This event is missing a start date for calendar export.';
      }
      if (err.status === 404) {
        return 'No scheduled shifts were found to export.';
      }
    }
    return 'Could not download the calendar file. Please try again.';
  }
}
