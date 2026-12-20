import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TranslationService } from '../../../service/translation.service';
import { CoordinatedEvent, CoordinatorEventsComponent, formatDay, scopeLabel } from './coordinator-events';

describe('scopeLabel', () => {
  it('describes full and partial access', () => {
    expect(scopeLabel({ allShifts: true, shiftIds: [] }).key).toBe('COORDINATOR.SCOPE.ALL');
    expect(scopeLabel({ allShifts: false, shiftIds: ['a'] }).key).toBe('COORDINATOR.SCOPE.ONE');
    expect(scopeLabel({ allShifts: false, shiftIds: ['a', 'b'] })).toEqual({
      key: 'COORDINATOR.SCOPE.MANY',
      params: { count: 2 },
    });
  });

  it('formats a plain date without shifting the day', () => {
    expect(formatDay('2026-12-20', 'en-GB')).toContain('20');
    expect(formatDay(null, 'en-GB')).toBeNull();
    expect(formatDay('soon', 'en-GB')).toBeNull();
  });
});

describe('coordinator dashboard', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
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

  const ready: CoordinatedEvent = {
    eventId: 'e1',
    title: 'Winter Fair',
    allShifts: false,
    shiftIds: ['S1', 'S2'],
    startDate: '2026-12-20',
    location: 'Central Hall',
    planReady: true,
    shiftCount: 2,
    nextShift: {
      shift: { shiftId: 'S1', day: 'SAT', start: '08:00', end: '12:00', post: 'Registration', min: 6, max: 6 },
      date: '2026-12-20',
      assigned: 5,
      missing: 1,
    },
    coverage: {
      shifts: 2, understaffedShifts: 1, missingPeople: 1, assigned: 9,
      present: 4, late: 1, absent: 1, pending: 3,
    },
  };

  it('shows title, place, next shift and staffing for each event', async () => {
    const fixture = TestBed.createComponent(CoordinatorEventsComponent);
    fixture.detectChanges();
    http.expectOne('/api/v1/shifts/coordinated').flush([
      ready,
      { eventId: 'e2', title: 'Later', allShifts: true, shiftIds: [], planReady: false },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();
    const text: string = fixture.nativeElement.textContent;
    expect(text).toContain('Winter Fair');
    expect(text).toContain('Central Hall');
    expect(text).toContain('08:00–12:00');
    expect(text).toContain('Registration');
    expect(text).toContain('COORDINATOR.DASHBOARD.MANAGED_SHIFTS');
    expect(text).toContain('COORDINATOR.DASHBOARD.ATTENDANCE');
    expect(text).toContain('COORDINATOR.DASHBOARD.STAFFING_COVERAGE');
    expect(text).toContain('COORDINATOR.DASHBOARD.CHECKED_IN_OF:{"present":5,"total":9}');
    expect(text).toContain('COORDINATOR.DASHBOARD.UNDERSTAFFED:{"count":1}');
    expect(text).toContain('COORDINATOR.DASHBOARD.NO_PLAN');
    const links = fixture.nativeElement.querySelectorAll('a.coord-open');
    expect(links).toHaveLength(2);
    expect(links[0].getAttribute('href')).toBe('/events/e1/check-in');
  });

  it('never shows the raw event id when the title is missing', async () => {
    const fixture = TestBed.createComponent(CoordinatorEventsComponent);
    fixture.detectChanges();
    http.expectOne('/api/v1/shifts/coordinated').flush([
      { eventId: '6b26fb92a1b9291005672edf', title: '  ', allShifts: true, shiftIds: [], planReady: false },
    ]);
    await fixture.whenStable();
    fixture.detectChanges();
    const heading: string = fixture.nativeElement.querySelector('h2').textContent;
    expect(heading).toContain('COORDINATOR.DASHBOARD.UNTITLED');
    expect(heading).not.toContain('6b26fb92');
  });

  it('uses a preset list without asking the server again', () => {
    const fixture = TestBed.createComponent(CoordinatorEventsComponent);
    fixture.componentRef.setInput('preset', [ready]);
    fixture.componentRef.setInput('embedded', true);
    fixture.detectChanges();
    http.expectNone('/api/v1/shifts/coordinated');
    expect(fixture.nativeElement.querySelector('h1')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain('Winter Fair');
  });

  it('offers a retry when loading fails', async () => {
    const fixture = TestBed.createComponent(CoordinatorEventsComponent);
    fixture.detectChanges();
    http.expectOne('/api/v1/shifts/coordinated').flush('x', { status: 500, statusText: 'Error' });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('COORDINATOR.DASHBOARD.ERROR');
  });
});
