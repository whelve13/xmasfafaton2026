import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { TranslatePipe } from '../../common/pipes/translate-pipe';
import {
  GetAllEventsGQL,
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
import {
  AgendaGroup,
  buildCalendarItems,
  buildMonthDates,
  CalendarCell,
  CalendarCoordinatorMeta,
  CalendarFilter,
  CalendarItem,
  CalendarItemKind,
  CalendarViewMode,
  EVENT_TIME_ZONE,
  extractDateKey,
  FormattedSchedule,
  formatEventSchedule,
  formatTimeFromIso,
  GraphQlEvent,
  parseLocalDateFromKey,
  resolveClientShiftDate,
  scopeShortTranslation,
  scopeTranslation,
  statusTranslationKey,
  toLocalDateKey,
} from './calendar-model';

export {
  buildCalendarItems,
  buildMonthDates,
  EVENT_TIME_ZONE,
  extractDateKey,
  formatEventSchedule,
  formatTimeFromIso,
  parseLocalDateFromKey,
  resolveClientShiftDate,
  scopeShortTranslation,
  scopeTranslation,
  statusTranslationKey,
  toLocalDateKey,
};
export type {
  AgendaGroup,
  CalendarCell,
  CalendarCoordinatorMeta,
  CalendarFilter,
  CalendarItem,
  CalendarItemKind,
  CalendarViewMode,
  FormattedSchedule,
};

export interface CoordinatorQuickStats {
  nextShiftPost: string | null;
  nextShiftTime: string | null;
  nextShiftDate: string | null;
  plannedAssigned: number;
  plannedRequired: number;
  confirmedArrived: number;
  missingPeople: number;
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

  readonly todayKey = extractDateKey(new Date().toISOString())!;

  readonly isLoading = signal(false);
  private readonly errorKey = signal<string | null>(null);
  readonly loadError = computed(() => {
    const key = this.errorKey();
    return key ? this.translationService.translate(key) : null;
  });
  private loadVersion = 0;
  readonly icsError = signal<string | null>(null);
  readonly downloadingKey = signal<string | null>(null);

  readonly viewMode = signal<CalendarViewMode>('month');
  readonly activeFilter = signal<CalendarFilter>('all');

  private readonly now = parseLocalDateFromKey(this.todayKey)!;
  readonly viewYear = signal(this.now.getFullYear());
  readonly viewMonth = signal(this.now.getMonth());
  readonly selectedDateKey = signal(this.todayKey);
  readonly selectedItemId = signal<string | null>(null);

  readonly allItems = signal<CalendarItem[]>([]);

  readonly filterCounts = computed(() => {
    const items = this.allItems();
    return {
      all: items.length,
      enrolled: items.filter((i) => i.roles.includes('enrolled')).length,
      shift: items.filter((i) => i.roles.includes('shift')).length,
      coordinated: items.filter((i) => i.roles.includes('coordinated')).length,
      organized: items.filter((i) => i.roles.includes('organized')).length,
    };
  });

  readonly hasEnrolled = computed(() => this.filterCounts().enrolled > 0);
  readonly hasShifts = computed(() => this.filterCounts().shift > 0);
  readonly hasCoordinated = computed(() => this.filterCounts().coordinated > 0);
  readonly hasOrganized = computed(() => this.filterCounts().organized > 0);

  readonly filteredItems = computed(() => {
    const filter = this.activeFilter();
    const items = this.allItems();
    const subset = filter === 'all' ? items : items.filter((item) => item.roles.includes(filter));
    return [...subset].sort(
      (a, b) =>
        (a.dateKey ?? '9999-99-99').localeCompare(b.dateKey ?? '9999-99-99') ||
        a.sortTime.localeCompare(b.sortTime) ||
        this.displayTitle(a).localeCompare(this.displayTitle(b)),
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
    const version = ++this.loadVersion;
    this.errorKey.set(null);

    try {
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

      if (version !== this.loadVersion) return;
      if (
        allEventsResult.status === 'rejected' &&
        shiftsResult.status === 'rejected' &&
        coordResult.status === 'rejected'
      ) {
        this.errorKey.set('CALENDAR_PAGE.ERRORS.LOAD_FAILED');
      } else if ([enrollmentsResult, allEventsResult, shiftsResult, coordResult, orgEventsResult]
        .some(result => result.status === 'rejected')) {
        this.errorKey.set('CALENDAR_PAGE.ERRORS.PARTIAL');
      }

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
            firstValueFrom(this.getEventByIdGQL.fetch({ variables: { id }, fetchPolicy: 'network-only' })),
          ),
        );
        if (version !== this.loadVersion) return;
        for (const res of fetched) {
          if (res.status === 'fulfilled') {
            const ev = res.value.data?.getEventById as GraphQlEvent | undefined;
            if (ev?.id) eventsById.set(ev.id, ev);
          }
        }
      }

      const items = buildCalendarItems({
        enrollments,
        myShifts,
        coordinated,
        orgEvents,
        eventsById,
      });

      const firstLoad = !this.allItems().length;
      this.allItems.set(items);
      this.ensureValidFilter(items);
      if (firstLoad) this.focusRelevantDate(this.filteredItems());
    } catch {
      if (version !== this.loadVersion) return;
      this.allItems.set([]);
      this.errorKey.set('CALENDAR_PAGE.ERRORS.LOAD_FAILED');
    } finally {
      if (version === this.loadVersion) this.isLoading.set(false);
    }
  }

  private ensureValidFilter(items: CalendarItem[]): void {
    const active = this.activeFilter();
    if (active === 'all') return;
    if (!items.some((i) => i.roles.includes(active))) {
      this.activeFilter.set('all');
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

  displayTitle(item: CalendarItem): string {
    return item.title || (item.titleFallbackKey ? this.translationService.translate(item.titleFallbackKey) : '');
  }

  roleBadgeKey(role: CalendarItemKind): string {
    switch (role) {
      case 'enrolled': return 'CALENDAR_PAGE.ROLES.ENROLLED';
      case 'coordinated': return 'CALENDAR_PAGE.ROLES.COORDINATOR';
      case 'organized': return 'CALENDAR_PAGE.ROLES.ORGANIZED';
      case 'shift': return 'CALENDAR_PAGE.ROLES.SHIFT';
    }
  }

  roleIcon(role: CalendarItemKind): string {
    switch (role) {
      case 'enrolled': return 'how_to_reg';
      case 'coordinated': return 'assignment_ind';
      case 'organized': return 'manage_accounts';
      case 'shift': return 'schedule';
    }
  }

  cardAccentKind(item: CalendarItem): string {
    if (item.roles.includes('enrolled') && item.roles.includes('coordinated')) {
      return 'dual';
    }
    return item.kind;
  }

  scheduleOf(item: CalendarItem): FormattedSchedule {
    if (item.kind === 'shift') {
      const dateStr = this.formatFullDate(item.dateKey);
      const label = item.shiftTimeRange
        ? `${dateStr} · ${item.shiftTimeRange}`
        : dateStr;
      return {
        label,
        compactLabel: item.shiftTimeRange
          ? `${this.formatShortDate(item.dateKey)} · ${item.shiftTimeRange}`
          : this.formatShortDate(item.dateKey),
        startClock: item.sortTime || null,
        isMultiDay: false,
        hasInvalidEndDate: false,
        hasMissingEndDate: false,
      };
    }
    return formatEventSchedule(
      item.startTimeRaw,
      item.endTimeRaw,
      this.translationService.currentLocale(),
      EVENT_TIME_ZONE,
      item.eventId,
    );
  }

  scopeText(coord: CalendarCoordinatorMeta): string {
    const t = scopeTranslation(coord);
    return this.translationService.translate(t.key, t.params);
  }

  scopeShortText(coord: CalendarCoordinatorMeta): string {
    const t = scopeShortTranslation(coord);
    return this.translationService.translate(t.key, t.params);
  }

  categoryText(category?: string | null): string | null {
    if (!category) return null;
    const key = `PROFILE.TAGLINE_CATEGORY.${category}`;
    const translated = this.translationService.translate(key);
    return translated === key ? category : translated;
  }

  statusText(raw?: string | null): string | null {
    const key = statusTranslationKey(raw);
    if (!key) return null;
    const translated = this.translationService.translate(key);
    return translated === key ? null : translated;
  }

  quickStats(item: CalendarItem): CoordinatorQuickStats | null {
    const coord = item.coordinator;
    if (!coord || !coord.hasValidScope || !coord.planReady || !coord.coverage) return null;
    const cov = coord.coverage;
    const plannedAssigned = cov.expectedStaffing ?? cov.assigned;
    const plannedRequired = plannedAssigned + cov.missingPeople;
    const confirmedArrived = cov.present + cov.late;
    const next = coord.nextShift;
    return {
      nextShiftPost: next?.shift.post ?? null,
      nextShiftTime: next ? `${next.shift.start}–${next.shift.end}` : null,
      nextShiftDate: next?.date ? this.formatShortDate(next.date) : null,
      plannedAssigned,
      plannedRequired,
      confirmedArrived,
      missingPeople: cov.missingPeople,
    };
  }

  missingVolunteersText(count: number): string {
    return count === 1
      ? this.translationService.translate('CALENDAR_PAGE.COORD_INFO.MISSING_ONE')
      : this.translationService.translate('CALENDAR_PAGE.COORD_INFO.MISSING_MANY', { count });
  }

  upcomingMeta(item: CalendarItem): string {
    const parts: string[] = [];
    const sched = this.scheduleOf(item);
    if (sched.compactLabel) parts.push(sched.compactLabel);
    if (item.kind === 'shift' && item.subtitle) {
      parts.push(item.subtitle);
    } else {
      const cat = this.categoryText(item.category);
      if (cat) parts.push(cat);
      if (item.coordinator) parts.push(this.scopeShortText(item.coordinator));
    }
    return parts.join(' · ');
  }

  chipTitle(item: CalendarItem): string {
    const title = this.displayTitle(item);
    if (item.kind === 'shift' && item.subtitle) return `${title} — ${item.subtitle}`;
    const roles = item.roles.map((r) => this.translationService.translate(this.roleBadgeKey(r))).join(', ');
    return `${title} (${roles})`;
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
    if (!this.itemsByDate().has(this.selectedDateKey())) this.focusRelevantDate(this.filteredItems());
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

  formatFullDate(dateKey: string | null): string {
    if (!dateKey) return '';
    const parsed = parseLocalDateFromKey(dateKey);
    if (!parsed) return dateKey;
    return new Intl.DateTimeFormat(this.translationService.currentLocale(), {
      day: 'numeric',
      month: 'short',
      year: 'numeric',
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
        this.icsError.set(this.translationService.translate('CALENDAR_PAGE.ERRORS.ICS_EMPTY'));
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
          // Fall through to localized fallback.
        }
      }
      if (err.status === 409) {
        return this.translationService.translate('CALENDAR_PAGE.ERRORS.ICS_MISSING_DATE');
      }
      if (err.status === 404) {
        return this.translationService.translate('CALENDAR_PAGE.ERRORS.ICS_NO_SHIFTS');
      }
    }
    return this.translationService.translate('CALENDAR_PAGE.ERRORS.ICS_FAILED');
  }
}
