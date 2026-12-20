import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TranslationService } from '../../../service/translation.service';
import { CheckInComponent, formatDuration, suggestLateTime } from './check-in';
import {
  EventCapabilities,
  LiveCoverage,
  ReplacementCandidate,
  RosterRow,
  RosterView,
} from './check-in.service';

describe('CheckInComponent helpers', () => {
  it('formats worked minutes accurately for rehearsal scenarios', () => {
    expect(formatDuration(0)).toBe('0 min');
    expect(formatDuration(60)).toBe('1 h');
    expect(formatDuration(165)).toBe('2 h 45 min');
    expect(formatDuration(225)).toBe('3 h 45 min'); // 60 + 165 + 0
    expect(formatDuration(405)).toBe('6 h 45 min'); // after correcting Rae to present
  });

  it('clamps negative minutes to 0 min', () => {
    expect(formatDuration(-15)).toBe('0 min');
  });

  it('suggests default late arrival 15 minutes after shift start', () => {
    expect(suggestLateTime('09:00')).toBe('09:15');
    expect(suggestLateTime('13:50')).toBe('14:05');
    expect(suggestLateTime('invalid')).toBe('09:15');
  });
});

const eventId = 'evt-1';
const base = `/api/v1/events/${eventId}/shifts`;
const shift = { shiftId: 'S1', day: 'SAT', start: '08:00', end: '12:00', post: 'Registration desk', min: 6, max: 6 };
const shift2 = { ...shift, shiftId: 'S2', start: '12:00', end: '16:00' };
const settle = () => new Promise<void>((resolve) => setTimeout(resolve));

const coordinatorCaps: EventCapabilities = {
  eventId, title: 'Winter Fair', role: 'COORDINATOR', allShifts: true, shiftIds: [],
  recordAttendance: true, scanCodes: true, coverAbsences: true, approveSwaps: false,
  eventHours: false, exportHours: false, manageAccess: false, publish: false, editShifts: false,
  configureSwaps: false,
};
const organizerCaps: EventCapabilities = {
  ...coordinatorCaps, role: 'ORGANIZER', approveSwaps: false, eventHours: true, exportHours: true,
  manageAccess: true, publish: true, editShifts: true, configureSwaps: true,
};

function row(personId: string, label: string, status: RosterRow['status'], extra: Partial<RosterRow> = {}): RosterRow {
  return { personId, label, status, arrival: null, departure: null, minutes: 0, rev: 1, ...extra };
}

function view(rows: RosterRow[], s = shift): RosterView {
  const count = (st: RosterRow['status']) => rows.filter((r) => r.status === st).length;
  return {
    shift: s,
    rows,
    counts: { pending: count('PENDING'), present: count('PRESENT'), late: count('LATE'), absent: count('ABSENT') },
  };
}

function coverage(now: number, uncovered: { personId: string; label: string }[]): LiveCoverage {
  return {
    minRequired: 6, maxAllowed: 6, originallyAssigned: 6, presentCount: now, lateCount: 0,
    absentCount: uncovered.length, pendingCount: 0, confirmedReplacements: 0,
    expectedEffectiveStaffing: now, remainingReplacementNeed: 6 - now, uncoveredAbsentVolunteers: uncovered,
  };
}

const twoAbsent = [
  row('p-ana', 'Ana P.', 'ABSENT'),
  row('p-bob', 'Bob R.', 'ABSENT'),
  row('p-cy', 'Cy D.', 'PRESENT'),
];
const ranked: ReplacementCandidate[] = [
  { personId: 'p-vic', label: 'Victor M.', rank: 1, bestMatch: true, preferredPostMatch: true, reasons: ['AVAILABLE_FULL_SHIFT', 'PREFERRED_POST_MATCH'] },
  { personId: 'p-ada', label: 'Ada B.', rank: 2, bestMatch: false, preferredPostMatch: false, reasons: ['AVAILABLE_FULL_SHIFT'] },
];

describe('check-in for coordinators', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<CheckInComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: eventId }) } } },
        {
          provide: TranslationService,
          useValue: {
            translate: (key: string, params?: Record<string, unknown>) =>
              params ? `${key}:${JSON.stringify(params)}` : key,
            currentLocale: signal('en-GB'),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function boot(caps: EventCapabilities, rows: RosterRow[] = twoAbsent, cov = coverage(4, [
    { personId: 'p-ana', label: 'Ana P.' },
    { personId: 'p-bob', label: 'Bob R.' },
  ])) {
    fixture = TestBed.createComponent(CheckInComponent);
    fixture.detectChanges();
    http.expectOne(`${base}/access/me`).flush(caps);
    await settle();
    http.expectOne(`${base}/roster`).flush([
      { shift, assigned: rows.length, counts: view(rows).counts },
      { shift: shift2, assigned: 0, counts: { pending: 0, present: 0, late: 0, absent: 0 } },
    ]);
    await settle();
    if (caps.eventHours) {
      http.expectOne(`${base}/hours`).flush({ totalMinutes: 0, totalLabel: '0 min', pending: 0, present: 0, late: 0, absent: 0, provisional: true });
    }
    http.expectOne(`${base}/roster/S1`).flush(view(rows));
    await settle();
    http.expectOne(`${base}/S1/live-coverage`).flush(cov);
    await settle();
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  const text = () => fixture.nativeElement.textContent as string;

  it('leaves out organizer tools and organizer requests in coordinator mode', async () => {
    await boot(coordinatorCaps);
    http.expectNone(`${base}/hours`);
    expect(fixture.nativeElement.querySelector('app-shift-workflow-nav')).toBeNull();
    expect(fixture.nativeElement.querySelector('.export-csv-btn')).toBeNull();
    expect(fixture.nativeElement.querySelector('app-swap-panel')).toBeNull();
    expect(text()).toContain('COORDINATOR.CHECKIN.MODE');
    expect(fixture.nativeElement.querySelector('.scan-btn')).not.toBeNull();
  });

  it('keeps the organizer tools for the organizer', async () => {
    await boot(organizerCaps);
    expect(fixture.nativeElement.querySelector('.export-csv-btn')).not.toBeNull();
    expect(text()).not.toContain('COORDINATOR.CHECKIN.MODE');
  });

  it('shows live coverage and warns when the shift is short', async () => {
    await boot(coordinatorCaps);
    expect(text()).toContain('4 / 6');
    expect(text()).toContain('COORDINATOR.CHECKIN.UNDERSTAFFED_OTHER:{"count":2}');
    expect(fixture.nativeElement.querySelector('.find-btn')).not.toBeNull();
  });

  it('separates coverage from physical check-ins when replacements are pending', async () => {
    const cov: LiveCoverage = {
      minRequired: 5, maxAllowed: 5, originallyAssigned: 5,
      presentCount: 0, lateCount: 0, absentCount: 2, pendingCount: 3,
      confirmedReplacements: 2, replacementsAwaitingCheckIn: 2,
      actualAttendanceCount: 0, expectedEffectiveStaffing: 5,
      remainingReplacementNeed: 0, uncoveredAbsentVolunteers: [],
    };
    await boot(coordinatorCaps, twoAbsent, cov);
    expect(statValues()).toEqual(['0 / 5', '5', '0', '0', '2', '5']);
    expect(text()).toContain('COORDINATOR.CHECKIN.STAT_REPLACEMENTS: 2');
    expect(text()).toContain('COORDINATOR.CHECKIN.AWAITING_CHECKIN:{"count":2}');
    expect(fixture.nativeElement.querySelector('.coverage-strip.short')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('.find-btn')).toBeNull();
  });

  function statValues() {
    return Array.from(fixture.nativeElement.querySelectorAll('.coverage-stat dd'), (el) =>
      (el as HTMLElement).textContent?.trim(),
    );
  }

  it('shows three arrivals and seven expected against a minimum of six', async () => {
    await boot(coordinatorCaps, twoAbsent, {
      ...coverage(6, []), originallyAssigned: 10, maxAllowed: 10,
      presentCount: 3, pendingCount: 4, absentCount: 3, expectedEffectiveStaffing: 7,
    });
    expect(statValues()).toEqual(['3 / 6', '7', '3', '0', '3', '4']);
    expect(text()).toContain('CHECKIN.LIMITS:{"min":6,"max":10}');
    expect(text()).toContain('CHECKIN.MISSING_CHECKINS:{"count":3}');
    expect(text()).not.toContain('7 / 6');
    expect(fixture.nativeElement.querySelector('.coverage-strip.short')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('.coverage-strip.over, .find-btn')).toBeNull();
  });

  it('counts late arrivals and treats the exact maximum as valid', async () => {
    await boot(organizerCaps, twoAbsent, {
      ...coverage(6, []), originallyAssigned: 7, maxAllowed: 7,
      presentCount: 6, lateCount: 1, expectedEffectiveStaffing: 7,
    });
    expect(statValues()[0]).toBe('7');
    expect(fixture.nativeElement.querySelector('.coverage-strip.short, .coverage-strip.over')).toBeNull();
  });

  it('flags an estimate above the maximum without hiding the actual count', async () => {
    await boot(coordinatorCaps, twoAbsent, {
      ...coverage(6, []), pendingCount: 1, expectedEffectiveStaffing: 7,
    });
    expect(statValues().slice(0, 2)).toEqual(['6 / 6', '7']);
    expect(fixture.nativeElement.querySelector('.coverage-strip.over')).not.toBeNull();
    expect(text()).toContain('CHECKIN.ABOVE_MAX:{"max":6}');
  });

  it('uses singular wording when one volunteer is missing and one absence is uncovered', async () => {
    await boot(coordinatorCaps, twoAbsent, coverage(5, [{ personId: 'p-ana', label: 'Ana P.' }]));
    expect(text()).toContain('COORDINATOR.CHECKIN.UNDERSTAFFED_ONE');
    expect(text()).toContain('COORDINATOR.CHECKIN.UNCOVERED_ONE');
  });

  it('replaces the chosen absence, keeps the ranking order and refreshes from the server', async () => {
    const cmp = await boot(coordinatorCaps);
    const triggers = fixture.nativeElement.querySelectorAll('.absence-extra .replacement-trigger');
    expect(triggers).toHaveLength(2);

    const opening = cmp.openReplacements({ personId: 'p-bob', label: 'Bob R.' });
    const list = http.expectOne((r) => r.url === `${base}/roster/S1/replacements`);
    expect(list.request.params.get('absentPersonId')).toBe('p-bob');
    list.flush(ranked);
    await opening;
    fixture.detectChanges();

    expect(text()).toContain('COORDINATOR.REPLACE.TITLE:{"name":"Bob R."}');
    const names = Array.from(fixture.nativeElement.querySelectorAll('.cand-name strong')).map(
      (el) => (el as HTMLElement).textContent?.trim(),
    );
    expect(names).toEqual(['Victor M.', 'Ada B.']);
    expect(fixture.nativeElement.querySelectorAll('.best-badge')).toHaveLength(1);
    expect(text()).toContain('COORDINATOR.REPLACE.REASON.PREFERRED_POST_MATCH');

    const first = cmp.assignReplacement(ranked[0]);
    const second = cmp.assignReplacement(ranked[1]);
    const cover = http.expectOne(`${base}/roster/S1/cover`);
    expect(cover.request.body).toEqual({ personId: 'p-vic', absentPersonId: 'p-bob' });
    cover.flush(view([
      row('p-ana', 'Ana P.', 'ABSENT'),
      row('p-bob', 'Bob R.', 'ABSENT', { coveredBy: 'Victor M.' }),
      row('p-cy', 'Cy D.', 'PRESENT'),
      row('p-vic', 'Victor M.', 'PENDING', { replacing: 'Bob R.' }),
    ]));
    await Promise.all([first, second]);
    http.expectOne(`${base}/S1/live-coverage`).flush(coverage(5, [{ personId: 'p-ana', label: 'Ana P.' }]));
    await settle();
    fixture.detectChanges();

    expect(cmp.replaceTarget()).toBeNull();
    expect(cmp.noticeMessage()).toContain('COORDINATOR.REPLACE.DONE');
    expect(text()).toContain('COORDINATOR.CHECKIN.COVERED_BY:{"name":"Victor M."}');
    expect(text()).toContain('COORDINATOR.CHECKIN.REPLACING:{"name":"Bob R."}');
    expect(text()).toContain('5 / 6');
    // Ana is still open on her own; Bob no longer offers a second replacement.
    expect(fixture.nativeElement.querySelectorAll('.absence-extra .replacement-trigger')).toHaveLength(1);
  });

  it('ignores a slow answer for an absence that is no longer selected', async () => {
    const cmp = await boot(coordinatorCaps);
    const forAna = cmp.openReplacements({ personId: 'p-ana', label: 'Ana P.' });
    const forBob = cmp.openReplacements({ personId: 'p-bob', label: 'Bob R.' });
    const [anaReq, bobReq] = http.match((r) => r.url === `${base}/roster/S1/replacements`);
    bobReq.flush([ranked[1]]);
    anaReq.flush([ranked[0]]);
    await Promise.all([forAna, forBob]);
    expect(cmp.replaceTarget()?.personId).toBe('p-bob');
    expect(cmp.replacements().map((c) => c.personId)).toEqual(['p-ada']);
  });

  it('closes the list and reloads when the absence was covered elsewhere', async () => {
    const cmp = await boot(coordinatorCaps);
    const opening = cmp.openReplacements({ personId: 'p-ana', label: 'Ana P.' });
    http.expectOne((r) => r.url === `${base}/roster/S1/replacements`).flush(ranked);
    await opening;

    const assigning = cmp.assignReplacement(ranked[0]);
    http.expectOne(`${base}/roster/S1/cover`).flush(
      { code: 'VACANCY_ALREADY_FILLED', message: 'x' },
      { status: 409, statusText: 'Conflict' },
    );
    await settle();
    http.expectOne(`${base}/roster/S1`).flush(view([
      row('p-ana', 'Ana P.', 'ABSENT', { coveredBy: 'Ada B.' }),
      row('p-bob', 'Bob R.', 'ABSENT'),
    ]));
    await settle();
    http.expectOne(`${base}/S1/live-coverage`).flush(coverage(5, [{ personId: 'p-bob', label: 'Bob R.' }]));
    await assigning;
    expect(cmp.replaceTarget()).toBeNull();
    expect(cmp.noticeMessage()).toBe('COORDINATOR.REPLACE.ALREADY_COVERED');
  });

  it('reloads the ranked list when the candidate can no longer take the shift', async () => {
    const cmp = await boot(coordinatorCaps);
    const opening = cmp.openReplacements({ personId: 'p-ana', label: 'Ana P.' });
    http.expectOne((r) => r.url === `${base}/roster/S1/replacements`).flush(ranked);
    await opening;

    const assigning = cmp.assignReplacement(ranked[0]);
    http.expectOne(`${base}/roster/S1/cover`).flush(
      { code: 'NOT_AVAILABLE', message: 'x' },
      { status: 409, statusText: 'Conflict' },
    );
    await settle();
    http.expectOne(`${base}/roster/S1`).flush(view(twoAbsent));
    await settle();
    http.expectOne(`${base}/S1/live-coverage`).flush(coverage(4, []));
    await settle();
    http.expectOne((r) => r.url === `${base}/roster/S1/replacements`).flush([ranked[1]]);
    await assigning;
    expect(cmp.replaceTarget()?.personId).toBe('p-ana');
    expect(cmp.replacements().map((c) => c.personId)).toEqual(['p-ada']);
    expect(cmp.noticeMessage()).toBe('COORDINATOR.REPLACE.NOT_ELIGIBLE');
  });

  it('clears the selection when another shift is opened', async () => {
    const cmp = await boot(coordinatorCaps);
    const opening = cmp.openReplacements({ personId: 'p-ana', label: 'Ana P.' });
    http.expectOne((r) => r.url === `${base}/roster/S1/replacements`).flush(ranked);
    await opening;
    const switching = cmp.selectShift('S2');
    expect(cmp.replaceTarget()).toBeNull();
    expect(cmp.replacements()).toEqual([]);
    http.expectOne(`${base}/roster/S2`).flush(view([], shift2));
    await switching;
    http.expectOne(`${base}/S2/live-coverage`).flush(coverage(6, []));
  });

  it('drops everything and explains when access is revoked mid-shift', async () => {
    const cmp = await boot(coordinatorCaps);
    const marking = cmp.markStatus(cmp.roster()!.rows[2], 'LATE', '08:20');
    http.expectOne(`${base}/attendance`).flush(
      { code: 'FORBIDDEN', message: 'x' },
      { status: 403, statusText: 'Forbidden' },
    );
    await marking;
    fixture.detectChanges();
    expect(cmp.accessEnded()).toBe('revoked');
    expect(cmp.roster()).toBeNull();
    expect(cmp.shifts()).toEqual([]);
    expect(text()).toContain('COORDINATOR.CHECKIN.REVOKED_TITLE');
    expect(text()).not.toContain('Ana P.');
    const back = fixture.nativeElement.querySelector('a.access-link.primary') as HTMLAnchorElement;
    expect(back.getAttribute('href')).toBe('/coordinator');
  });

  it('shows the no-access state when the server refuses from the start', async () => {
    fixture = TestBed.createComponent(CheckInComponent);
    fixture.detectChanges();
    http.expectOne(`${base}/access/me`).flush(
      { code: 'FORBIDDEN', message: 'x' },
      { status: 403, statusText: 'Forbidden' },
    );
    await settle();
    fixture.detectChanges();
    http.expectNone(`${base}/roster`);
    expect(fixture.componentInstance.accessEnded()).toBe('none');
    expect(text()).toContain('COORDINATOR.CHECKIN.NO_ACCESS_TITLE');
  });
});
