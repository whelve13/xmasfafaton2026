import { describe, expect, it, vi } from 'vitest';
import { EnrollmentStatus, EventCategory, EventDressCode, EventStatus } from '../../core/graphql/types';
import {
  buildCalendarItems,
  EVENT_TIME_ZONE,
  extractDateKey,
  formatEventSchedule,
  formatTimeFromIso,
  GraphQlEvent,
  resolveClientShiftDate,
  scopeTranslation,
  statusTranslationKey,
} from './calendar-model';

it('compares a date-only end against the start day in Chisinau', () => {
  const warning = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
  try {
    const range = formatEventSchedule('2026-12-31T23:00:00Z', '2026-12-31', 'ro-RO', EVENT_TIME_ZONE, 'test');
    expect(range.hasInvalidEndDate).toBe(true);
  } finally {
    warning.mockRestore();
  }
});

function makeEvent(id: string, title: string, startTime: string, endTime: string | null = null): GraphQlEvent {
  return {
    id,
    category: EventCategory.Social,
    status: EventStatus.Published,
    createdAt: '2026-12-01T10:00:00Z',
    createdBy: 'org-1',
    details: {
      title,
      description: 'Community event',
      startTime,
      endTime,
      location: 'Chișinău',
      nrVolunteers: 10,
      contactPhone: null,
      contactEmail: null,
      dressCode: EventDressCode.Casual,
    },
    files: [],
  };
}

describe('calendar-model date/time & timezone formatting', () => {
  it('formats same-day events in Europe/Chisinau timezone', () => {
    // 2026-12-31 UTC+2 (winter EET): 07:00Z -> 09:00, 13:00Z -> 15:00
    const sched = formatEventSchedule('2026-12-31T07:00:00Z', '2026-12-31T13:00:00Z', 'ro-RO', EVENT_TIME_ZONE, 'e1');
    expect(sched.isMultiDay).toBe(false);
    expect(sched.hasInvalidEndDate).toBe(false);
    expect(sched.hasMissingEndDate).toBe(false);
    expect(sched.label).toContain('2026');
    expect(sched.label).toContain('09:00–15:00');
  });

  it('formats overnight events across year boundary with both dates', () => {
    // Screenshot case: 2026-12-31 23:51 EET -> 2027-01-01 15:52 EET
    const sched = formatEventSchedule('2026-12-31T21:51:00Z', '2027-01-01T13:52:00Z', 'ro-RO', EVENT_TIME_ZONE, 'e2');
    expect(sched.isMultiDay).toBe(true);
    expect(sched.hasInvalidEndDate).toBe(false);
    expect(sched.label).toContain('2026, 23:51');
    expect(sched.label).toContain('2027, 15:52');
    expect(sched.compactLabel).toContain('2026, 23:51');
    expect(sched.compactLabel).toContain('2027, 15:52');
  });

  it('formats multi-day events across month boundaries', () => {
    const sched = formatEventSchedule('2026-11-29T07:00:00Z', '2026-12-02T16:00:00Z', 'en-US', EVENT_TIME_ZONE, 'e3');
    expect(sched.isMultiDay).toBe(true);
    expect(sched.label).toContain('Nov 29, 2026, 09:00');
    expect(sched.label).toContain('Dec 2, 2026, 18:00');
  });

  it('handles Europe/Chisinau DST (summer UTC+3 vs winter UTC+2)', () => {
    // July 15 is EEST (UTC+3): 06:00Z -> 09:00
    expect(formatTimeFromIso('2026-07-15T06:00:00Z', 'ro-RO', EVENT_TIME_ZONE)).toBe('09:00');
    // Dec 15 is EET (UTC+2): 06:00Z -> 08:00
    expect(formatTimeFromIso('2026-12-15T06:00:00Z', 'ro-RO', EVENT_TIME_ZONE)).toBe('08:00');
    // Late UTC night crosses into next local day in Chisinau
    expect(extractDateKey('2026-12-31T22:30:00Z', EVENT_TIME_ZONE)).toBe('2027-01-01');
  });

  it('does not invent missing end dates', () => {
    const sched = formatEventSchedule('2026-12-31T07:00:00Z', null, 'ro-RO', EVENT_TIME_ZONE, 'e4');
    expect(sched.hasMissingEndDate).toBe(true);
    expect(sched.hasInvalidEndDate).toBe(false);
    expect(sched.label).toContain('09:00');
    expect(sched.label).not.toContain('–');
  });

  it('flags invalid end dates earlier than start without adding a day', () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const sched = formatEventSchedule('2026-12-31T15:00:00Z', '2026-12-31T09:00:00Z', 'ro-RO', EVENT_TIME_ZONE, 'bad-1');
    expect(sched.hasInvalidEndDate).toBe(true);
    expect(sched.isMultiDay).toBe(false);
    expect(sched.label).toContain('17:00');
    expect(sched.label).not.toContain('–');
    expect(warnSpy).toHaveBeenCalledWith(expect.stringContaining('bad-1'));
    warnSpy.mockRestore();
  });

  it('resolves weekend shift days and validates ISO dates', () => {
    expect(resolveClientShiftDate('SAT', '2026-12-31')).toBe('2027-01-02');
    expect(resolveClientShiftDate('SUN', '2026-12-31')).toBe('2027-01-03');
    expect(resolveClientShiftDate('2026-12-22', null)).toBe('2026-12-22');
    expect(extractDateKey('2026-02-30')).toBeNull();
  });
});

describe('buildCalendarItems aggregation', () => {
  it('merges enrolled and coordinated roles for the same eventId into one item', () => {
    const ev = makeEvent('evt-1', 'Winter Charity Festival', '2026-12-31T21:51:00Z', '2027-01-01T13:52:00Z');
    const items = buildCalendarItems({
      enrollments: [{ id: 'enr-1', eventId: 'evt-1', userId: 'u1', status: EnrollmentStatus.Enrolled }],
      coordinated: [
        {
          eventId: 'evt-1',
          title: 'Winter Charity Festival',
          allShifts: true,
          shiftIds: [],
          startDate: '2026-12-31',
          location: 'Chișinău',
          planReady: true,
          shiftCount: 2,
          coverage: {
            shifts: 2,
            understaffedShifts: 1,
            missingPeople: 1,
            assigned: 3,
            present: 1,
            late: 0,
            absent: 0,
            pending: 2,
            expectedStaffing: 3,
          },
          nextShift: {
            shift: { shiftId: 'S1', day: 'SAT', start: '09:00', end: '12:00', post: 'Înregistrare', min: 3, max: 3 },
            date: '2027-01-02',
            assigned: 2,
            missing: 1,
          },
        },
      ],
      myShifts: [],
      orgEvents: [],
      eventsById: new Map([['evt-1', ev]]),
    });

    expect(items).toHaveLength(1);
    expect(items[0].id).toBe('event:evt-1');
    expect(items[0].roles).toEqual(['enrolled', 'coordinated']);
    expect(items[0].coordinator?.allShifts).toBe(true);
    expect(items[0].coordinator?.hasValidScope).toBe(true);
    expect(items[0].checkInRouteLink).toBe('/events/evt-1/check-in');
    expect(items[0].eventRouteLink).toBe('/proiecte');
  });

  it('never merges unrelated events with identical titles', () => {
    const ev1 = makeEvent('evt-a', 'Charity Drive', '2026-12-31T08:00:00Z', '2026-12-31T12:00:00Z');
    const ev2 = makeEvent('evt-b', 'Charity Drive', '2026-12-31T08:00:00Z', '2026-12-31T12:00:00Z');
    const items = buildCalendarItems({
      enrollments: [{ id: 'enr-1', eventId: 'evt-a', userId: 'u1', status: EnrollmentStatus.Confirmed }],
      coordinated: [{ eventId: 'evt-b', title: 'Charity Drive', allShifts: true, shiftIds: [] }],
      myShifts: [],
      orgEvents: [],
      eventsById: new Map([['evt-a', ev1], ['evt-b', ev2]]),
    });

    expect(items).toHaveLength(2);
    expect(items.find((i) => i.eventId === 'evt-a')?.roles).toEqual(['enrolled']);
    expect(items.find((i) => i.eventId === 'evt-b')?.roles).toEqual(['coordinated']);
  });

  it('supports coordinator-only entries and treats empty shiftIds without allShifts as invalid scope', () => {
    const ev = makeEvent('evt-c', 'Restricted Event', '2026-12-20T08:00:00Z');
    const items = buildCalendarItems({
      enrollments: [],
      coordinated: [
        { eventId: 'evt-c', title: 'Restricted Event', allShifts: false, shiftIds: [] },
      ],
      myShifts: [],
      orgEvents: [],
      eventsById: new Map([['evt-c', ev]]),
    });

    expect(items).toHaveLength(1);
    expect(items[0].kind).toBe('coordinated');
    expect(items[0].roles).toEqual(['coordinated']);
    expect(items[0].coordinator?.hasValidScope).toBe(false);
    expect(items[0].checkInRouteLink).toBeUndefined();
    expect(scopeTranslation(items[0].coordinator!)).toEqual({ key: 'CALENDAR_PAGE.SCOPE.NO_SHIFTS' });
  });

  it('preserves restricted shiftIds count and multiple same-day personal shifts', () => {
    const ev = makeEvent('evt-d', 'Multi Shift Day', '2026-12-20T07:00:00Z', '2026-12-20T18:00:00Z');
    const items = buildCalendarItems({
      enrollments: [{ id: 'enr-1', eventId: 'evt-d', userId: 'u1', status: EnrollmentStatus.Confirmed }],
      coordinated: [{ eventId: 'evt-d', title: 'Multi Shift Day', allShifts: false, shiftIds: ['S2', 'S1', 'S2'] }],
      myShifts: [
        {
          eventId: 'evt-d',
          title: 'Multi Shift Day',
          totalMinutes: 360,
          total: '6 h',
          startDate: '2026-12-20',
          location: 'Chișinău',
          shifts: [
            {
              shift: { shiftId: 'S1', day: '2026-12-20', start: '09:00', end: '12:00', post: 'Registration', min: 1, max: 2 },
              status: 'PENDING',
              minutes: 0,
              checkInCode: 'QR-1',
              date: '2026-12-20',
            },
            {
              shift: { shiftId: 'S2', day: '2026-12-20', start: '13:00', end: '16:00', post: 'Stage', min: 1, max: 2 },
              status: 'PRESENT',
              minutes: 180,
              checkInCode: 'QR-2',
              date: '2026-12-20',
            },
          ],
        },
      ],
      orgEvents: [],
      eventsById: new Map([['evt-d', ev]]),
    });

    expect(items).toHaveLength(3);
    const unified = items.find((i) => i.id === 'event:evt-d')!;
    expect(unified.roles).toEqual(['enrolled', 'coordinated']);
    expect(unified.coordinator?.shiftIds).toEqual(['S1', 'S2']);
    expect(scopeTranslation(unified.coordinator!)).toEqual({
      key: 'CALENDAR_PAGE.SCOPE.MANY_SHIFTS',
      params: { count: 2 },
    });
    expect(unified.canDownloadIcs).toBe(true);
    expect(items.filter((i) => i.kind === 'shift').map((i) => i.checkInCode)).toEqual(['QR-1', 'QR-2']);
  });

  it('maps statuses to translation keys instead of raw enums', () => {
    expect(statusTranslationKey('ENROLLED')).toBe('CALENDAR_PAGE.STATUSES.ENROLLED');
    expect(statusTranslationKey('pending')).toBe('CALENDAR_PAGE.STATUSES.PENDING');
    expect(statusTranslationKey(null)).toBeNull();
  });
});
