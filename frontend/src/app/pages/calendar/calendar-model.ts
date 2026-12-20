import { ROUTE_HELPERS } from '../../config/routes.config';
import { GetAllEventsQuery } from '../../core/graphql/services.private';
import { Enrollment } from '../../core/graphql/types';
import {
  CoordinatedCoverageSummary,
  CoordinatedEvent,
  CoordinatedNextShift,
  MyEventShifts,
} from '../../service/my-shifts.service';

export type GraphQlEvent = GetAllEventsQuery['getAllEvents'][number];

export type CalendarItemKind = 'enrolled' | 'shift' | 'coordinated' | 'organized';
export type CalendarFilter = 'all' | CalendarItemKind;
export type CalendarViewMode = 'month' | 'agenda';

export const EVENT_TIME_ZONE = 'Europe/Chisinau';
const ISO_DATE_RE = /^(\d{4})-(\d{2})-(\d{2})$/;

export interface ZonedDateParts {
  year: number;
  month: number; // 1..12
  day: number; // 1..31
  hour: number; // 0..23
  minute: number; // 0..59
  dateKey: string; // YYYY-MM-DD
  clock: string; // HH:MM
}

export interface FormattedSchedule {
  label: string;
  compactLabel: string;
  startClock: string | null;
  isMultiDay: boolean;
  hasInvalidEndDate: boolean;
  hasMissingEndDate: boolean;
}

export interface CalendarCoordinatorMeta {
  allShifts: boolean;
  shiftIds: string[];
  hasValidScope: boolean;
  authorizedShiftCount: number;
  planReady: boolean;
  shiftCount: number;
  nextShift: CoordinatedNextShift | null;
  coverage: CoordinatedCoverageSummary | null;
  checkInRoute: string | null;
}

export interface CalendarItem {
  id: string;
  kind: CalendarItemKind;
  roles: CalendarItemKind[];
  eventId: string;
  shiftId?: string;
  dateKey: string | null;
  sortTime: string;
  title: string;
  titleFallbackKey?: string;
  category?: string | null;
  subtitle?: string;
  startTimeRaw?: string | null;
  endTimeRaw?: string | null;
  shiftTimeRange?: string;
  location?: string | null;
  description?: string | null;
  enrollmentStatus?: string | null;
  shiftStatus?: string | null;
  eventStatus?: string | null;
  checkInCode?: string | null;
  canDownloadIcs: boolean;
  coordinator?: CalendarCoordinatorMeta | null;
  eventRouteLink?: string;
  checkInRouteLink?: string;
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

export interface CalendarBuildInput {
  enrollments: Enrollment[];
  myShifts: MyEventShifts[];
  coordinated: CoordinatedEvent[];
  orgEvents: GraphQlEvent[];
  eventsById: Map<string, GraphQlEvent>;
  timeZone?: string;
}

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

export function toZonedParts(date: Date, timeZone = EVENT_TIME_ZONE): ZonedDateParts {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(date);

  const map = new Map<string, string>();
  for (const part of parts) {
    if (part.type !== 'literal') map.set(part.type, part.value);
  }

  const year = Number(map.get('year'));
  const month = Number(map.get('month'));
  const day = Number(map.get('day'));
  const rawHour = Number(map.get('hour'));
  const hour = rawHour === 24 ? 0 : rawHour;
  const minute = Number(map.get('minute'));
  const pad = (n: number) => String(n).padStart(2, '0');

  return {
    year,
    month,
    day,
    hour,
    minute,
    dateKey: `${year}-${pad(month)}-${pad(day)}`,
    clock: `${pad(hour)}:${pad(minute)}`,
  };
}

export function extractDateKey(
  raw?: string | null,
  timeZone = EVENT_TIME_ZONE,
): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;
  if (ISO_DATE_RE.test(trimmed)) {
    return parseLocalDateFromKey(trimmed) ? trimmed : null;
  }
  const parsed = new Date(trimmed);
  if (Number.isNaN(parsed.getTime())) return null;
  return toZonedParts(parsed, timeZone).dateKey;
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
    const resolved = new Date(
      baseDate.getFullYear(),
      baseDate.getMonth(),
      baseDate.getDate() + diff,
    );
    return toLocalDateKey(resolved);
  }
  return extractDateKey(trimmed);
}

export function formatTimeFromIso(
  raw?: string | null,
  _locale = 'ro-RO',
  timeZone = EVENT_TIME_ZONE,
): string | null {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed || ISO_DATE_RE.test(trimmed)) return null;
  const parsed = new Date(trimmed);
  if (Number.isNaN(parsed.getTime())) return null;
  return toZonedParts(parsed, timeZone).clock;
}

function formatDateFromKey(
  dateKey: string,
  locale: string,
  includeYear: boolean,
): string {
  const local = parseLocalDateFromKey(dateKey);
  if (!local) return dateKey;
  return new Intl.DateTimeFormat(locale, {
    day: 'numeric',
    month: 'short',
    ...(includeYear ? { year: 'numeric' } : {}),
  }).format(local);
}

function parseRawTimestamp(
  raw: string | null | undefined,
  timeZone: string,
): { date: Date | null; dateKey: string | null; clock: string | null; isDateOnly: boolean } {
  if (!raw) return { date: null, dateKey: null, clock: null, isDateOnly: false };
  const trimmed = raw.trim();
  if (!trimmed) return { date: null, dateKey: null, clock: null, isDateOnly: false };
  if (ISO_DATE_RE.test(trimmed)) {
    const local = parseLocalDateFromKey(trimmed);
    if (!local) return { date: null, dateKey: null, clock: null, isDateOnly: true };
    return { date: local, dateKey: trimmed, clock: null, isDateOnly: true };
  }
  const parsed = new Date(trimmed);
  if (Number.isNaN(parsed.getTime())) {
    return { date: null, dateKey: null, clock: null, isDateOnly: false };
  }
  const zoned = toZonedParts(parsed, timeZone);
  return { date: parsed, dateKey: zoned.dateKey, clock: zoned.clock, isDateOnly: false };
}

/**
 * Formats an event's start and end timestamps in the project's event timezone (Europe/Chisinau).
 * - Same-day:   "31 dec. 2026 · 09:00–15:00"
 * - Overnight:  "31 dec. 2026, 23:51 – 1 ian. 2027, 15:52"
 * - Multi-day:  "28 dec. 2026, 09:00 – 30 dec. 2026, 18:00"
 * - Missing end: never invents an end date.
 * - Invalid end (< start or unparseable): never adds +1 day; flags `hasInvalidEndDate` and warns.
 */
export function formatEventSchedule(
  startRaw: string | null | undefined,
  endRaw: string | null | undefined,
  locale: string,
  timeZone = EVENT_TIME_ZONE,
  eventId?: string,
): FormattedSchedule {
  const start = parseRawTimestamp(startRaw, timeZone);
  if (!start.dateKey) {
    return {
      label: '',
      compactLabel: '',
      startClock: null,
      isMultiDay: false,
      hasInvalidEndDate: false,
      hasMissingEndDate: false,
    };
  }

  const hasEndInput = Boolean(endRaw && endRaw.trim().length > 0);
  const end = hasEndInput ? parseRawTimestamp(endRaw, timeZone) : null;

  let invalidEnd = false;
  if (hasEndInput && (!end || !end.dateKey || !end.date || !start.date)) {
    invalidEnd = true;
  } else if (end?.date && start.date) {
    const endMs = end.isDateOnly && !start.isDateOnly
      ? Date.parse(`${end.dateKey}T23:59:59Z`)
      : end.date.getTime();
    if (end.isDateOnly && start.isDateOnly) {
      invalidEnd = end.dateKey! < start.dateKey;
    } else {
      invalidEnd = endMs < start.date.getTime();
    }
  }

  if (invalidEnd) {
    console.warn(
      `[Calendar] Invalid end timestamp for event ${eventId ?? 'unknown'}: start=${startRaw ?? 'null'}, end=${endRaw ?? 'null'}`,
    );
  }

  const startDateFull = formatDateFromKey(start.dateKey, locale, true);
  const startDateShort = formatDateFromKey(start.dateKey, locale, false);

  if (!hasEndInput || invalidEnd || !end?.dateKey) {
    return {
      label: start.clock ? `${startDateFull} · ${start.clock}` : startDateFull,
      compactLabel: start.clock ? `${startDateShort} · ${start.clock}` : startDateShort,
      startClock: start.clock,
      isMultiDay: false,
      hasInvalidEndDate: invalidEnd,
      hasMissingEndDate: !hasEndInput,
    };
  }

  if (start.dateKey === end.dateKey) {
    const range = start.clock
      ? end.clock
        ? `${start.clock}–${end.clock}`
        : start.clock
      : null;
    return {
      label: range ? `${startDateFull} · ${range}` : startDateFull,
      compactLabel: range ? `${startDateShort} · ${range}` : startDateShort,
      startClock: start.clock,
      isMultiDay: false,
      hasInvalidEndDate: false,
      hasMissingEndDate: false,
    };
  }

  const crossesYear = start.dateKey.slice(0, 4) !== end.dateKey.slice(0, 4);
  const endDateFull = formatDateFromKey(end.dateKey, locale, true);
  const endDateCompact = formatDateFromKey(end.dateKey, locale, crossesYear);
  const startDateCompact = formatDateFromKey(start.dateKey, locale, crossesYear);

  const startFullPart = start.clock ? `${startDateFull}, ${start.clock}` : startDateFull;
  const endFullPart = end.clock ? `${endDateFull}, ${end.clock}` : endDateFull;
  const startCompactPart = start.clock ? `${startDateCompact}, ${start.clock}` : startDateCompact;
  const endCompactPart = end.clock ? `${endDateCompact}, ${end.clock}` : endDateCompact;

  return {
    label: `${startFullPart} – ${endFullPart}`,
    compactLabel: `${startCompactPart} – ${endCompactPart}`,
    startClock: start.clock,
    isMultiDay: true,
    hasInvalidEndDate: false,
    hasMissingEndDate: false,
  };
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

export function scopeTranslation(
  coord: Pick<CalendarCoordinatorMeta, 'allShifts' | 'shiftIds' | 'hasValidScope'>,
): { key: string; params?: Record<string, number> } {
  if (coord.allShifts) return { key: 'CALENDAR_PAGE.SCOPE.ALL_SHIFTS' };
  const count = coord.shiftIds.length;
  if (!coord.hasValidScope || count === 0) return { key: 'CALENDAR_PAGE.SCOPE.NO_SHIFTS' };
  return count === 1
    ? { key: 'CALENDAR_PAGE.SCOPE.ONE_SHIFT' }
    : { key: 'CALENDAR_PAGE.SCOPE.MANY_SHIFTS', params: { count } };
}

export function scopeShortTranslation(
  coord: Pick<CalendarCoordinatorMeta, 'allShifts' | 'shiftIds' | 'hasValidScope'>,
): { key: string; params?: Record<string, number> } {
  if (coord.allShifts) return { key: 'CALENDAR_PAGE.SCOPE.SHORT_ALL' };
  const count = coord.shiftIds.length;
  if (!coord.hasValidScope || count === 0) return { key: 'CALENDAR_PAGE.SCOPE.SHORT_NONE' };
  return count === 1
    ? { key: 'CALENDAR_PAGE.SCOPE.SHORT_ONE' }
    : { key: 'CALENDAR_PAGE.SCOPE.SHORT_MANY', params: { count } };
}

export function statusTranslationKey(rawStatus?: string | null): string | null {
  if (!rawStatus) return null;
  const normalized = rawStatus.trim().toUpperCase();
  if (!normalized) return null;
  return `CALENDAR_PAGE.STATUSES.${normalized}`;
}

function primaryKindForRoles(roles: CalendarItemKind[]): CalendarItemKind {
  if (roles.includes('enrolled')) return 'enrolled';
  if (roles.includes('coordinated')) return 'coordinated';
  if (roles.includes('organized')) return 'organized';
  return 'shift';
}

function normalizeRoleOrder(roles: Set<CalendarItemKind>): CalendarItemKind[] {
  const ordered: CalendarItemKind[] = [];
  for (const r of ['enrolled', 'coordinated', 'organized', 'shift'] as const) {
    if (roles.has(r)) ordered.push(r);
  }
  return ordered;
}

/**
 * Aggregates enrollments, coordinator grants, organizer events, and personal shifts into a unified list.
 * Event-level roles are grouped strictly by canonical `eventId` (never by title, location, or date).
 * Personal shifts remain separate items so multiple shifts per event/day and QR codes are preserved.
 */
export function buildCalendarItems(input: CalendarBuildInput): CalendarItem[] {
  const timeZone = input.timeZone ?? EVENT_TIME_ZONE;
  const shiftEventIds = new Set(
    input.myShifts.filter((ev) => ev.shifts.length > 0).map((ev) => ev.eventId),
  );

  interface EventAcc {
    eventId: string;
    roles: Set<CalendarItemKind>;
    title?: string | null;
    titleFallbackKey?: string;
    category?: string | null;
    startTimeRaw?: string | null;
    endTimeRaw?: string | null;
    location?: string | null;
    description?: string | null;
    enrollmentStatus?: string | null;
    eventStatus?: string | null;
    coordinator?: CalendarCoordinatorMeta | null;
    eventRouteLink?: string;
  }

  const eventsMap = new Map<string, EventAcc>();
  const ensureEvent = (eventId: string): EventAcc => {
    const existing = eventsMap.get(eventId);
    if (existing) return existing;
    const created: EventAcc = { eventId, roles: new Set<CalendarItemKind>() };
    eventsMap.set(eventId, created);
    return created;
  };

  // 1. Enrolled events
  const seenEnrolled = new Set<string>();
  for (const enr of input.enrollments) {
    if (!enr.eventId || seenEnrolled.has(enr.eventId)) continue;
    seenEnrolled.add(enr.eventId);
    const ev = input.eventsById.get(enr.eventId);
    if (!ev) continue;
    const acc = ensureEvent(ev.id);
    acc.roles.add('enrolled');
    acc.title = ev.details.title;
    acc.category = ev.category;
    acc.startTimeRaw = ev.details.startTime;
    acc.endTimeRaw = ev.details.endTime ?? null;
    acc.location = ev.details.location ?? null;
    acc.description = ev.details.description ?? null;
    acc.enrollmentStatus = enr.status;
    acc.eventStatus = ev.status;
    acc.eventRouteLink = ROUTE_HELPERS.projects();
  }

  // 2. Coordinated events (merged onto same eventId when also enrolled)
  const seenCoord = new Set<string>();
  for (const coord of input.coordinated) {
    if (!coord.eventId || seenCoord.has(coord.eventId)) continue;
    seenCoord.add(coord.eventId);
    const ev = input.eventsById.get(coord.eventId);
    const cleanShiftIds = [...new Set((coord.shiftIds ?? []).map((id) => id.trim()).filter(Boolean))].sort();
    const allShifts = coord.allShifts === true;
    // Empty shiftIds with allShifts !== true NEVER grants access to all shifts.
    const hasValidScope = allShifts || cleanShiftIds.length > 0;
    const acc = ensureEvent(coord.eventId);
    acc.roles.add('coordinated');
    acc.title = acc.title || ev?.details.title || coord.title || null;
    if (!acc.title) acc.titleFallbackKey = 'CALENDAR_PAGE.FALLBACK_COORDINATED_TITLE';
    acc.category = acc.category ?? ev?.category ?? null;
    acc.startTimeRaw = acc.startTimeRaw || ev?.details.startTime || coord.startDate || null;
    acc.endTimeRaw = acc.endTimeRaw ?? ev?.details.endTime ?? null;
    acc.location = acc.location || ev?.details.location || coord.location || null;
    acc.description = acc.description ?? ev?.details.description ?? null;
    acc.eventStatus = acc.eventStatus ?? ev?.status ?? null;
    acc.coordinator = {
      allShifts,
      shiftIds: cleanShiftIds,
      hasValidScope,
      authorizedShiftCount: allShifts ? (coord.shiftCount ?? 0) : cleanShiftIds.length,
      planReady: coord.planReady === true,
      shiftCount: coord.shiftCount ?? 0,
      nextShift: coord.nextShift ?? null,
      coverage: coord.coverage ?? null,
      checkInRoute: hasValidScope ? ROUTE_HELPERS.eventCheckIn(coord.eventId) : null,
    };
    if (!acc.eventRouteLink) {
      acc.eventRouteLink = ROUTE_HELPERS.projects();
    }
  }

  // 3. Organized events (NGO / Moderator owners)
  const seenOrg = new Set<string>();
  for (const ev of input.orgEvents) {
    if (!ev?.id || seenOrg.has(ev.id)) continue;
    seenOrg.add(ev.id);
    const acc = ensureEvent(ev.id);
    acc.roles.add('organized');
    acc.title = acc.title || ev.details.title;
    acc.category = acc.category ?? ev.category;
    acc.startTimeRaw = acc.startTimeRaw || ev.details.startTime;
    acc.endTimeRaw = acc.endTimeRaw ?? ev.details.endTime ?? null;
    acc.location = acc.location || ev.details.location || null;
    acc.description = acc.description ?? ev.details.description ?? null;
    acc.eventStatus = acc.eventStatus ?? ev.status;
    if (!acc.roles.has('enrolled')) {
      acc.eventRouteLink = ROUTE_HELPERS.eventShifts(ev.id);
    }
  }

  const items: CalendarItem[] = [];

  for (const acc of eventsMap.values()) {
    const roles = normalizeRoleOrder(acc.roles);
    const kind = primaryKindForRoles(roles);
    const dateKey = extractDateKey(acc.startTimeRaw, timeZone);
    const sortTime = formatTimeFromIso(acc.startTimeRaw, 'ro-RO', timeZone) ?? '00:00';
    items.push({
      id: `event:${acc.eventId}`,
      kind,
      roles,
      eventId: acc.eventId,
      dateKey,
      sortTime,
      title: acc.title || '',
      titleFallbackKey: acc.title ? undefined : (acc.titleFallbackKey ?? 'CALENDAR_PAGE.FALLBACK_EVENT_TITLE'),
      category: acc.category ?? null,
      startTimeRaw: acc.startTimeRaw ?? null,
      endTimeRaw: acc.endTimeRaw ?? null,
      location: acc.location ?? null,
      description: acc.description ?? null,
      enrollmentStatus: acc.enrollmentStatus ?? null,
      eventStatus: acc.eventStatus ?? null,
      canDownloadIcs: shiftEventIds.has(acc.eventId),
      coordinator: acc.coordinator ?? null,
      eventRouteLink: acc.eventRouteLink,
      checkInRouteLink: acc.coordinator?.checkInRoute ?? undefined,
    });
  }

  // 4. Individual personal shift assignments (preserved separately per shiftId)
  const seenShifts = new Set<string>();
  for (const ev of input.myShifts) {
    const gqlEvent = input.eventsById.get(ev.eventId);
    const baseDateRaw = ev.startDate || gqlEvent?.details.startTime || null;
    const eventTitle = ev.title || gqlEvent?.details.title || '';
    const location = ev.location || gqlEvent?.details.location || null;

    for (const s of ev.shifts) {
      const shiftKey = `shift:${ev.eventId}:${s.shift.shiftId}`;
      if (seenShifts.has(shiftKey)) continue;
      seenShifts.add(shiftKey);
      const dateKey = s.date
        ? extractDateKey(s.date, timeZone)
        : resolveClientShiftDate(s.shift.day, baseDateRaw);
      items.push({
        id: shiftKey,
        kind: 'shift',
        roles: ['shift'],
        eventId: ev.eventId,
        shiftId: s.shift.shiftId,
        dateKey,
        sortTime: s.shift.start,
        title: eventTitle,
        titleFallbackKey: eventTitle ? undefined : 'CALENDAR_PAGE.FALLBACK_EVENT_TITLE',
        subtitle: s.shift.post,
        shiftTimeRange: `${s.shift.start}–${s.shift.end}`,
        location,
        description: gqlEvent?.details.description ?? null,
        shiftStatus: s.status,
        checkInCode: s.checkInCode ?? null,
        canDownloadIcs: true,
        eventRouteLink: '/my-shifts',
      });
    }
  }

  return items;
}
