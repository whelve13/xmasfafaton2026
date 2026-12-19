import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import {
  GetAllEventsGQL,
  GetEventByIdGQL,
  GetEventsCreatedByCurrentUserGQL,
} from '../../core/graphql/services.private';
import { EnrollmentStatus, EventCategory, EventDressCode, EventStatus } from '../../core/graphql/types';
import { AuthService } from '../../service/auth.service';
import { EnrollmentService } from '../../service/enrollment.service';
import { MyShiftsService } from '../../service/my-shifts.service';
import { TranslationService } from '../../service/translation.service';
import {
  buildMonthDates,
  CalendarComponent,
  resolveClientShiftDate,
} from './calendar';

describe('CalendarComponent', () => {
  it('resolves weekend shift days and builds Monday-first month grids', () => {
    expect(resolveClientShiftDate('SAT', '2026-12-18')).toBe('2026-12-19');
    expect(resolveClientShiftDate('SUN', '2026-12-18')).toBe('2026-12-20');
    expect(resolveClientShiftDate('2026-12-22', null)).toBe('2026-12-22');

    const dec2026 = buildMonthDates(2026, 11);
    expect(dec2026.length % 7).toBe(0);
    // Dec 1, 2026 is Tuesday -> Monday Nov 30 starts the grid.
    expect(dec2026[0].getDay()).toBe(1);
    expect(dec2026[0].getDate()).toBe(30);
    expect(dec2026[dec2026.length - 1].getDay()).toBe(0);
  });

  function setup(options: {
    authenticated?: boolean;
    volunteer?: boolean;
    canManage?: boolean;
  } = {}) {
    const authenticated = options.authenticated ?? true;
    const volunteer = options.volunteer ?? true;
    const canManage = options.canManage ?? false;

    const authMock = {
      isAuthenticated: signal(authenticated),
      canManageEvents: () => canManage,
      login: vi.fn(),
    };

    const enrollmentMock = {
      isVolunteer: () => volunteer,
      fetchCurrentUserEnrollments: vi.fn().mockResolvedValue([
        { id: 'enr-1', eventId: 'evt-1', userId: 'u1', status: EnrollmentStatus.Confirmed },
        { id: 'enr-2', eventId: 'evt-2', userId: 'u1', status: EnrollmentStatus.Enrolled },
      ]),
    };

    const myShiftsMock = {
      getMine: vi.fn().mockReturnValue(
        of([
          {
            eventId: 'evt-1',
            title: 'Winter Aid',
            totalMinutes: 180,
            total: '3 h',
            startDate: '2026-12-18',
            location: 'Chisinau Arena',
            shifts: [
              {
                shift: {
                  shiftId: 'S1',
                  day: 'SAT',
                  start: '09:00',
                  end: '12:00',
                  post: 'Registration',
                  min: 1,
                  max: 2,
                },
                status: 'PENDING',
                minutes: 0,
                checkInCode: 'QR-123',
                date: '2026-12-19',
              },
            ],
          },
        ]),
      ),
      getCoordinated: vi.fn().mockReturnValue(of([])),
      downloadIcs: vi.fn(),
    };

    const getAllEventsMock = {
      fetch: vi.fn().mockReturnValue(
        of({
          data: {
            getAllEvents: [
              {
                id: 'evt-1',
                category: EventCategory.Social,
                status: EventStatus.Published,
                createdAt: '2026-12-01T10:00:00Z',
                createdBy: 'org-1',
                details: {
                  title: 'Winter Aid',
                  description: 'Help distribute winter supplies',
                  startTime: '2026-12-18T10:00:00Z',
                  endTime: '2026-12-18T16:00:00Z',
                  location: 'Chisinau Arena',
                  nrVolunteers: 10,
                  contactPhone: null,
                  contactEmail: null,
                  dressCode: EventDressCode.Casual,
                },
                files: [],
              },
            ],
          },
        }),
      ),
    };

    const getEventByIdMock = {
      fetch: vi.fn().mockReturnValue(
        of({
          data: {
            getEventById: {
              id: 'evt-2',
              category: EventCategory.Environment,
              status: EventStatus.InProgress,
              createdAt: '2026-12-02T10:00:00Z',
              createdBy: 'org-2',
              details: {
                title: 'Park Cleanup',
                description: 'Fallback single-event fetch for enrolled event',
                startTime: '2026-12-22T09:00:00Z',
                endTime: null,
                location: 'Valea Morilor',
                nrVolunteers: 5,
                contactPhone: null,
                contactEmail: null,
                dressCode: EventDressCode.Casual,
              },
              files: [],
            },
          },
        }),
      ),
    };

    const getCreatedEventsMock = {
      fetch: vi.fn().mockReturnValue(of({ data: { getEventsCreatedByCurrentUser: [] } })),
    };

    const translationMock = {
      currentLocale: signal('en-US'),
      translate: (key: string) => key,
    };

    TestBed.configureTestingModule({
      imports: [CalendarComponent],
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: authMock },
        { provide: EnrollmentService, useValue: enrollmentMock },
        { provide: MyShiftsService, useValue: myShiftsMock },
        { provide: GetAllEventsGQL, useValue: getAllEventsMock },
        { provide: GetEventByIdGQL, useValue: getEventByIdMock },
        { provide: GetEventsCreatedByCurrentUserGQL, useValue: getCreatedEventsMock },
        { provide: TranslationService, useValue: translationMock },
      ],
    });

    const fixture = TestBed.createComponent(CalendarComponent);
    return {
      fixture,
      component: fixture.componentInstance,
      authMock,
      enrollmentMock,
      myShiftsMock,
      getEventByIdMock,
    };
  }

  it('shows sign-in card without querying APIs when unauthenticated', () => {
    const { fixture, enrollmentMock, myShiftsMock } = setup({ authenticated: false });
    fixture.detectChanges();

    expect(enrollmentMock.fetchCurrentUserEnrollments).not.toHaveBeenCalled();
    expect(myShiftsMock.getMine).not.toHaveBeenCalled();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('CALENDAR_PAGE.AUTH_TITLE');
  });

  it('automatically loads all enrolled events and assigned shifts onto the calendar without an eventId input', async () => {
    const { fixture, component, getEventByIdMock } = setup();
    fixture.detectChanges();
    await component.loadCalendar();
    fixture.detectChanges();

    // Enrolled evt-2 was missing from getAllEvents and fetched automatically via getEventById.
    expect(getEventByIdMock.fetch).toHaveBeenCalledWith({
      variables: { id: 'evt-2' },
      fetchPolicy: 'cache-first',
    });

    // 1 shift + 2 enrolled events
    expect(component.allItems().length).toBe(3);

    // Calendar grid has cells for Dec 18, Dec 19, and Dec 22.
    const byDate = component.itemsByDate();
    expect(byDate.get('2026-12-18')?.some((i) => i.title === 'Winter Aid' && i.kind === 'enrolled')).toBe(true);
    expect(byDate.get('2026-12-19')?.some((i) => i.subtitle === 'Registration' && i.kind === 'shift')).toBe(true);
    expect(byDate.get('2026-12-22')?.some((i) => i.title === 'Park Cleanup' && i.kind === 'enrolled')).toBe(true);

    // No event ID input exists on the page.
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('input').length).toBe(0);
    expect(el.textContent).toContain('Winter Aid');
    expect(el.textContent).toContain('Park Cleanup');
    expect(el.textContent).toContain('Registration');

    // Filter to shifts only
    component.setFilter('shift');
    fixture.detectChanges();
    expect(component.filteredItems().length).toBe(1);
    expect(component.filteredItems()[0].subtitle).toBe('Registration');
  });
});
