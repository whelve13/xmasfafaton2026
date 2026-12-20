import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import {
  GetAllEventsGQL,
  GetEventByIdGQL,
  GetEventsCreatedByCurrentUserGQL,
} from '../../core/graphql/services.private';
import { EnrollmentStatus, EventCategory, EventDressCode, EventStatus } from '../../core/graphql/types';
import { AuthService } from '../../service/auth.service';
import { EnrollmentService } from '../../service/enrollment.service';
import { CoordinatedEvent, MyEventShifts, MyShiftsService } from '../../service/my-shifts.service';
import { LANGUAGE_LOCALES, SupportedLanguage, TranslationService } from '../../service/translation.service';
import {
  buildMonthDates,
  CalendarComponent,
  resolveClientShiftDate,
} from './calendar';
import roDict from '../../../../public/i18n/ro.json';
import enDict from '../../../../public/i18n/en.json';
import ruDict from '../../../../public/i18n/ru.json';

const DICTS: Record<SupportedLanguage, Record<string, unknown>> = {
  ro: roDict as Record<string, unknown>,
  en: enDict as Record<string, unknown>,
  ru: ruDict as Record<string, unknown>,
};

function createRealTranslationMock(initial: SupportedLanguage = 'ro') {
  const currentLang = signal<SupportedLanguage>(initial);
  const currentLocale = signal(LANGUAGE_LOCALES[initial]);
  const translate = (key: string, params?: Record<string, string | number>): string => {
    const dict = DICTS[currentLang()];
    const result = key.split('.').reduce<unknown>((obj, k) => {
      if (obj && typeof obj === 'object') return (obj as Record<string, unknown>)[k];
      return undefined;
    }, dict);
    let str = typeof result === 'string' ? result : key;
    if (params) {
      for (const [pKey, pVal] of Object.entries(params)) {
        str = str.replace(new RegExp(`\\{${pKey}\\}`, 'g'), String(pVal));
      }
    }
    return str;
  };
  return {
    currentLang,
    currentLocale,
    translate,
    setLanguage: (lang: SupportedLanguage) => {
      currentLang.set(lang);
      currentLocale.set(LANGUAGE_LOCALES[lang]);
    },
  };
}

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
    lang?: SupportedLanguage;
    enrollments?: { id: string; eventId: string; userId: string; status: EnrollmentStatus }[];
    coordinated?: CoordinatedEvent[];
    myShifts?: MyEventShifts[];
    events?: unknown[];
    eventById?: Record<string, unknown>;
    allEventsError?: boolean;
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
      fetchCurrentUserEnrollments: vi.fn().mockResolvedValue(
        options.enrollments ?? [
          { id: 'enr-1', eventId: 'evt-1', userId: 'u1', status: EnrollmentStatus.Confirmed },
          { id: 'enr-2', eventId: 'evt-2', userId: 'u1', status: EnrollmentStatus.Enrolled },
        ],
      ),
    };

    const myShiftsMock = {
      getMine: vi.fn().mockReturnValue(
        of(
          options.myShifts ?? [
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
          ],
        ),
      ),
      getCoordinated: vi.fn().mockReturnValue(of(options.coordinated ?? [])),
      downloadIcs: vi.fn(),
    };

    const defaultEvents = [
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
    ];

    const getAllEventsMock = {
      fetch: vi.fn().mockReturnValue(
        options.allEventsError
          ? throwError(() => new Error('network error'))
          : of({
              data: {
                getAllEvents: options.events ?? defaultEvents,
              },
            }),
      ),
    };

    const byIdMap = options.eventById ?? {
      'evt-2': {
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
    };

    const getEventByIdMock = {
      fetch: vi.fn().mockImplementation(({ variables }: { variables: { id: string } }) =>
        of({ data: { getEventById: byIdMap[variables.id] ?? null } }),
      ),
    };

    const getCreatedEventsMock = {
      fetch: vi.fn().mockReturnValue(of({ data: { getEventsCreatedByCurrentUser: [] } })),
    };

    const translationMock = createRealTranslationMock(options.lang ?? 'ro');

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
      translationMock,
    };
  }

  it('shows sign-in card without querying APIs when unauthenticated', () => {
    const { fixture, enrollmentMock, myShiftsMock } = setup({ authenticated: false, lang: 'en' });
    fixture.detectChanges();

    expect(enrollmentMock.fetchCurrentUserEnrollments).not.toHaveBeenCalled();
    expect(myShiftsMock.getMine).not.toHaveBeenCalled();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Sign in to view your calendar');
  });

  it('automatically loads all enrolled events and assigned shifts onto the calendar without an eventId input', async () => {
    const { fixture, component, getEventByIdMock } = setup();
    fixture.detectChanges();
    await component.loadCalendar();
    fixture.detectChanges();

    expect(getEventByIdMock.fetch).toHaveBeenCalledWith({
      variables: { id: 'evt-2' },
      fetchPolicy: 'network-only',
    });

    expect(component.allItems().length).toBe(3);
    const byDate = component.itemsByDate();
    expect(byDate.get('2026-12-18')?.some((i) => i.title === 'Winter Aid' && i.kind === 'enrolled')).toBe(true);
    expect(byDate.get('2026-12-19')?.some((i) => i.subtitle === 'Registration' && i.kind === 'shift')).toBe(true);
    expect(byDate.get('2026-12-22')?.some((i) => i.title === 'Park Cleanup' && i.kind === 'enrolled')).toBe(true);

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('input').length).toBe(0);

    component.setFilter('shift');
    fixture.detectChanges();
    expect(component.filteredItems().length).toBe(1);
    expect(component.filteredItems()[0].subtitle).toBe('Registration');
  });

  it('unifies enrolled + coordinated same event into Toate (1), shows both badges, works under both filters, and stays localized', async () => {
    const festivalEvent = {
      id: 'evt-fest',
      category: EventCategory.Social,
      status: EventStatus.Published,
      createdAt: '2026-12-01T10:00:00Z',
      createdBy: 'org-1',
      details: {
        title: 'Winter Charity Festival',
        description: 'Eveniment caritabil de iarnă.',
        startTime: '2026-12-31T21:51:00Z',
        endTime: '2027-01-01T13:52:00Z',
        location: 'Chișinău',
        nrVolunteers: 6,
        contactPhone: null,
        contactEmail: null,
        dressCode: EventDressCode.Casual,
      },
      files: [],
    };

    const { fixture, component, translationMock } = setup({
      lang: 'ro',
      enrollments: [{ id: 'e1', eventId: 'evt-fest', userId: 'u1', status: EnrollmentStatus.Enrolled }],
      coordinated: [
        {
          eventId: 'evt-fest',
          title: 'Winter Charity Festival',
          allShifts: true,
          shiftIds: [],
          startDate: '2026-12-31',
          location: 'Chișinău',
          planReady: true,
          shiftCount: 2,
          nextShift: {
            shift: { shiftId: 'S1', day: 'SAT', start: '09:00', end: '12:00', post: 'Înregistrare', min: 3, max: 3 },
            date: '2027-01-02',
            assigned: 2,
            missing: 1,
          },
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
        },
      ],
      myShifts: [],
      events: [festivalEvent],
      eventById: {},
    });

    fixture.detectChanges();
    await component.loadCalendar();
    fixture.detectChanges();

    // Filter counters: Toate (1), Înscrieri (1), Coordonare (1)
    expect(component.filterCounts().all).toBe(1);
    expect(component.filterCounts().enrolled).toBe(1);
    expect(component.filterCounts().coordinated).toBe(1);
    expect(component.upcomingItems().length).toBe(1);

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Toate (1)');
    expect(text).toContain('Voluntar înscris');
    expect(text).toContain('Coordonator');
    expect(text).toContain('Coordonezi toate turele.');
    expect(text).toContain('Deschide check-in');
    expect(text).toContain('Proiectele mele');
    expect(text).toContain('2026, 23:51');
    expect(text).toContain('2027, 15:52');
    expect(text).toContain('Mai este necesar un voluntar.');
    expect(text).toContain('3/4');
    expect(text).toContain('1/4');
    expect(text).not.toMatch(/\bENROLLED\b/);
    expect(text).not.toMatch(/\bCOORDINATOR\b/);
    expect(text).not.toContain('All shifts');

    // Works under both filters
    component.setFilter('enrolled');
    fixture.detectChanges();
    expect(component.filteredItems().length).toBe(1);

    component.setFilter('coordinated');
    fixture.detectChanges();
    expect(component.filteredItems().length).toBe(1);

    // Language switch updates immediately (RO -> EN -> RU)
    translationMock.setLanguage('en');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Enrolled volunteer');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('You coordinate all shifts.');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Open check-in');

    translationMock.setLanguage('ru');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Записанный волонтёр');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Вы координируете все смены.');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Открыть check-in');
  });

  it('removes coordinator role and actions after revocation on refresh without duplicating cells', async () => {
    const festivalEvent = {
      id: 'evt-rev',
      category: EventCategory.Social,
      status: EventStatus.Published,
      createdAt: '2026-12-01T10:00:00Z',
      createdBy: 'org-1',
      details: {
        title: 'Revoke Test Event',
        description: 'Test',
        startTime: '2026-12-31T08:00:00Z',
        endTime: '2026-12-31T12:00:00Z',
        location: 'Chișinău',
        nrVolunteers: 4,
        contactPhone: null,
        contactEmail: null,
        dressCode: EventDressCode.Casual,
      },
      files: [],
    };

    const { fixture, component, myShiftsMock } = setup({
      enrollments: [{ id: 'e1', eventId: 'evt-rev', userId: 'u1', status: EnrollmentStatus.Enrolled }],
      coordinated: [{ eventId: 'evt-rev', title: 'Revoke Test Event', allShifts: false, shiftIds: ['S1'] }],
      myShifts: [],
      events: [festivalEvent],
      eventById: {},
    });

    fixture.detectChanges();
    await component.loadCalendar();
    fixture.detectChanges();
    expect(component.allItems()[0].roles).toEqual(['enrolled', 'coordinated']);
    expect(component.allItems()[0].checkInRouteLink).toBe('/events/evt-rev/check-in');

    // Refresh while still granted -> no duplicate cells
    await component.loadCalendar();
    fixture.detectChanges();
    expect(component.allItems().length).toBe(1);
    expect(component.itemsByDate().get('2026-12-31')?.length).toBe(1);

    // Revoke coordinator grant and refresh
    myShiftsMock.getCoordinated.mockReturnValue(of([]));
    await component.loadCalendar();
    fixture.detectChanges();

    expect(component.allItems().length).toBe(1);
    expect(component.allItems()[0].roles).toEqual(['enrolled']);
    expect(component.allItems()[0].checkInRouteLink).toBeUndefined();
    expect(component.activeFilter()).toBe('all');
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).not.toContain('Deschide check-in');
    expect(text).toContain('Voluntar înscris');
  });

  it('shows empty state when no events or shifts exist', async () => {
    const { fixture, component } = setup({
      enrollments: [],
      coordinated: [],
      myShifts: [],
      events: [],
      eventById: {},
    });

    fixture.detectChanges();
    await component.loadCalendar();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Nu ai încă evenimente în calendar');
  });

  it('shows localized fallback warning when event end time is earlier than start time', async () => {
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
    const badEvent = {
      id: 'evt-bad',
      category: EventCategory.Social,
      status: EventStatus.Published,
      createdAt: '2026-12-01T10:00:00Z',
      createdBy: 'org-1',
      details: {
        title: 'Bad End Event',
        description: 'Invalid end',
        startTime: '2026-12-31T14:00:00Z',
        endTime: '2026-12-31T10:00:00Z',
        location: 'Chișinău',
        nrVolunteers: 2,
        contactPhone: null,
        contactEmail: null,
        dressCode: EventDressCode.Casual,
      },
      files: [],
    };
    const { fixture, component } = setup({
      enrollments: [{ id: 'e1', eventId: 'evt-bad', userId: 'u1', status: EnrollmentStatus.Enrolled }],
      coordinated: [],
      myShifts: [],
      events: [badEvent],
      eventById: {},
    });

    fixture.detectChanges();
    await component.loadCalendar();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Ora de încheiere nu este validă',
    );
    warnSpy.mockRestore();
  });

  it('keeps the chosen day and reports partial failures without hiding personal shifts', async () => {
    const { component, myShiftsMock } = setup();
    await component.loadCalendar();
    component.jumpToDate('2026-12-19');
    myShiftsMock.getCoordinated.mockReturnValue(throwError(() => new Error('offline')));
    await component.loadCalendar();
    expect(component.selectedDateKey()).toBe('2026-12-19');
    expect(component.loadError()).toContain('O parte din calendar');
    expect(component.filteredItems().some(item => item.kind === 'shift')).toBe(true);
  });

  it('handles loading state and shows error alert when all core calendar APIs fail', async () => {
    const { fixture, component, myShiftsMock } = setup({
      enrollments: [],
      coordinated: [],
      myShifts: [],
      allEventsError: true,
      eventById: {},
    });
    myShiftsMock.getMine.mockReturnValue(throwError(() => new Error('mine failed')));
    myShiftsMock.getCoordinated.mockReturnValue(throwError(() => new Error('coord failed')));

    component.isLoading.set(true);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Se încarcă evenimentele');

    await component.loadCalendar();
    fixture.detectChanges();
    expect(component.isLoading()).toBe(false);
    expect(component.loadError()).toBe('Nu s-a putut încărca calendarul tău. Te rugăm să încerci din nou.');
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')?.textContent).toContain('Reîncearcă');
    expect(component.allItems().length).toBe(0);
  });
});
