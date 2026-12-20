import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, ParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TranslationService } from '../../../service/translation.service';
import { PersonRecord, PlanView } from './shift-plan.service';
import { ShiftsComponent } from './shifts';

describe('ShiftsComponent', () => {
  const eventId = 'evt-demo';
  const baseUrl = `/api/v1/events/${eventId}/shifts`;

  const emptyPublication = {
    published: false,
    active: false,
    publicId: null,
    path: null,
    version: 0,
    publishedAt: null,
    unpublishedChanges: false,
  };

  let http: HttpTestingController;
  let paramMap$: BehaviorSubject<ParamMap>;

  function makePlan(overrides: Partial<PlanView> = {}): PlanView {
    return {
      eventId,
      version: 3,
      revision: 2,
      saved: true,
      shifts: [
        {
          shift: {
            shiftId: 'S1',
            day: 'SAT',
            start: '09:00',
            end: '12:00',
            post: 'Registration',
            min: 2,
            max: 3,
          },
          assigned: 1,
          missing: 1,
          open: 2,
          covered: false,
          eligible: 2,
          note: 'Registration needs 1 more person: everyone who is available is needed in an overlapping shift.',
          volunteers: [
            { personId: 'p1', name: 'Alice', source: 'AUTO', attendanceRecorded: false },
          ],
          candidates: [{ personId: 'p2', name: 'Bob' }],
        },
        {
          shift: {
            shiftId: 'S2',
            day: 'SAT',
            start: '12:00',
            end: '15:00',
            post: 'Stage',
            min: 1,
            max: 2,
          },
          assigned: 1,
          missing: 0,
          open: 1,
          covered: true,
          eligible: 2,
          note: null,
          volunteers: [
            { personId: 'p3', name: 'Cara', source: 'MANUAL', attendanceRecorded: true },
          ],
          candidates: [{ personId: 'p2', name: 'Bob' }],
        },
      ],
      unassigned: [{ personId: 'p2', name: 'Bob' }],
      summary: {
        shifts: 2,
        requiredSeats: 3,
        assignedSeats: 2,
        missingSeats: 1,
        uncovered: ['S1'],
      },
      ...overrides,
    };
  }

  const samplePeople: PersonRecord[] = [
    {
      personId: 'p1',
      displayName: 'Alice',
      windows: [{ day: 'SAT', start: '09:00', end: '12:00' }],
    },
    {
      personId: 'p2',
      displayName: 'Bob',
      windows: [{ day: 'SAT', start: '09:00', end: '15:00' }],
    },
    {
      personId: 'p3',
      displayName: 'Cara',
      windows: [{ day: 'SAT', start: '12:00', end: '15:00' }],
    },
    {
      personId: 'p4',
      displayName: 'Dan',
      windows: [{ day: 'SUN', start: '10:00', end: '14:00' }],
    },
  ];

  beforeEach(() => {
    paramMap$ = new BehaviorSubject(convertToParamMap({ id: eventId }));

    TestBed.configureTestingModule({
      imports: [ShiftsComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        // The access panel's coordinator labels are translated; keys are enough here.
        { provide: TranslationService, useValue: { translate: (key: string) => key } },
        {
          provide: ActivatedRoute,
          useValue: {
            paramMap: paramMap$.asObservable(),
          },
        },
      ],
    });

    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // The publish panel reloads its status whenever the plan version changes.
    http.match(`${baseUrl}/publication`).forEach((req) => req.flush(emptyPublication));
    http.verify();
  });

  function createAndLoad(plan: PlanView = makePlan(), people: PersonRecord[] = samplePeople) {
    const fixture = TestBed.createComponent(ShiftsComponent);
    fixture.detectChanges();

    const planReq = http.expectOne(`${baseUrl}/plan`);
    expect(planReq.request.method).toBe('GET');
    planReq.flush(plan);

    const peopleReq = http.expectOne(`${baseUrl}/people`);
    expect(peopleReq.request.method).toBe('GET');
    peopleReq.flush(people);
    // The publish panel mounts once the plan is on screen and loads its own status.
    fixture.detectChanges();

    const pubReq = http.expectOne(`${baseUrl}/publication`);
    expect(pubReq.request.method).toBe('GET');
    pubReq.flush(emptyPublication);

    fixture.detectChanges();
    return fixture;
  }

  it('loads plan and people and renders summary badges and shortage warnings', () => {
    const fixture = createAndLoad();
    const el: HTMLElement = fixture.nativeElement;

    expect(fixture.componentInstance.totalShifts()).toBe(2);
    expect(fixture.componentInstance.coveredCount()).toBe(1);
    expect(fixture.componentInstance.understaffedCount()).toBe(1);
    expect(fixture.componentInstance.missingSeatsCount()).toBe(1);

    expect(el.textContent).toContain('Registration');
    expect(el.textContent).toContain('09:00–12:00');
    expect(el.textContent).toContain('1 / 2–3');
    expect(el.textContent).toContain('Shortage: 1 seat missing');
    expect(el.textContent).toContain('Checked in');
  });

  it('shows empty state when backend returns 404 NO_PLAN', () => {
    const fixture = TestBed.createComponent(ShiftsComponent);
    fixture.detectChanges();

    http.expectOne(`${baseUrl}/plan`).flush(
      { code: 'NO_PLAN', message: 'Import volunteers and shifts for this event first.' },
      { status: 404, statusText: 'Not Found' },
    );
    fixture.detectChanges();

    expect(fixture.componentInstance.noPlan()).toBe(true);
    expect(fixture.nativeElement.textContent).toContain('No shift plan available yet');
  });

  it('auto-generates shifts with expectedVersion and disables buttons while in flight', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    component.autoAssign();
    expect(component.isBusy()).toBe(true);
    expect(component.isGenerating()).toBe(true);

    // Second tap while in flight is ignored
    component.autoAssign();

    const genReq = http.expectOne(`${baseUrl}/plan/generate`);
    expect(genReq.request.method).toBe('POST');
    expect(genReq.request.body).toEqual({
      keepManual: true,
      fillOptional: true,
      expectedVersion: 3,
    });

    const updated = makePlan({
      version: 4,
      summary: { shifts: 2, requiredSeats: 3, assignedSeats: 3, missingSeats: 0, uncovered: [] },
    });
    genReq.flush(updated);
    fixture.detectChanges();

    expect(component.isBusy()).toBe(false);
    expect(component.plan()?.version).toBe(4);
    expect(component.statusMessage()).toContain('no shortages');
  });

  it('manually assigns an eligible candidate with 1 click and passes expectedVersion', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    component.assignVolunteer('S1', 'p2', 'Bob');
    const req = http.expectOne(`${baseUrl}/plan/assignments`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      shiftId: 'S1',
      personId: 'p2',
      expectedVersion: 3,
    });

    req.flush(
      makePlan({
        version: 4,
        summary: { shifts: 2, requiredSeats: 3, assignedSeats: 3, missingSeats: 0, uncovered: [] },
      }),
    );
    fixture.detectChanges();

    expect(component.plan()?.version).toBe(4);
    expect(component.statusMessage()).toContain('Assigned Bob');
  });

  it('assigns from dropdown and unassigns a volunteer passing expectedVersion query param', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    component.setSelectedPerson('S1', 'p4');
    component.assignSelected('S1');
    const assignReq = http.expectOne(`${baseUrl}/plan/assignments`);
    expect(assignReq.request.body).toEqual({
      shiftId: 'S1',
      personId: 'p4',
      expectedVersion: 3,
    });
    assignReq.flush(makePlan({ version: 4 }));

    const alice = component.plan()!.shifts[0].volunteers[0];
    component.unassignVolunteer('S1', alice);
    const delReq = http.expectOne(
      (r) =>
        r.method === 'DELETE' &&
        r.url === `${baseUrl}/plan/assignments/S1/p1` &&
        r.params.get('expectedVersion') === '4',
    );
    delReq.flush(makePlan({ version: 5 }));

    expect(component.plan()?.version).toBe(5);
    expect(component.statusMessage()).toContain('Removed Alice');
  });

  it('moves a volunteer atomically to another shift', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    const alice = component.plan()!.shifts[0].volunteers[0];
    component.startMove('S1', alice);
    component.updateMoveTarget('S2');
    component.confirmMove();

    const moveReq = http.expectOne(`${baseUrl}/plan/assignments/move`);
    expect(moveReq.request.method).toBe('POST');
    expect(moveReq.request.body).toEqual({
      personId: 'p1',
      fromShiftId: 'S1',
      toShiftId: 'S2',
      expectedVersion: 3,
    });
    moveReq.flush(makePlan({ version: 4 }));

    expect(component.moveDraft()).toBeNull();
    expect(component.plan()?.version).toBe(4);
    expect(component.statusMessage()).toContain('Moved Alice');
  });

  it('prevents unassigning or moving a volunteer with recorded attendance', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    const cara = component.plan()!.shifts[1].volunteers[0];
    expect(cara.attendanceRecorded).toBe(true);

    component.startMove('S2', cara);
    expect(component.moveDraft()).toBeNull();

    component.unassignVolunteer('S2', cara);
    http.expectNone(`${baseUrl}/plan/assignments/S2/p3`);
  });

  it('shows a conflict banner and auto-reloads GET /plan on 409 STALE_PLAN', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    component.assignVolunteer('S1', 'p2', 'Bob');
    http.expectOne(`${baseUrl}/plan/assignments`).flush(
      { code: 'STALE_PLAN', message: 'The plan changed since you loaded it. Reload and retry.' },
      { status: 409, statusText: 'Conflict' },
    );

    expect(component.conflictBanner()).toContain('The plan changed since you loaded it');

    const reloadReq = http.expectOne(`${baseUrl}/plan`);
    expect(reloadReq.request.method).toBe('GET');
    reloadReq.flush(makePlan({ version: 5 }));
    fixture.detectChanges();

    expect(component.plan()?.version).toBe(5);
    expect(component.conflictBanner()).toContain('Reloading the latest plan');
    expect(fixture.nativeElement.textContent).toContain('Plan conflict detected.');
  });

  it('shows inline shift error and auto-reloads on 409 FULL last-seat conflict', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    component.assignVolunteer('S1', 'p2', 'Bob');
    http.expectOne(`${baseUrl}/plan/assignments`).flush(
      { code: 'FULL', message: 'S1 already has its maximum of 3.' },
      { status: 409, statusText: 'Conflict' },
    );

    expect(component.shiftError('S1')).toBe('S1 already has its maximum of 3.');
    expect(component.conflictBanner()).toContain('S1 already has its maximum of 3.');

    http.expectOne(`${baseUrl}/plan`).flush(makePlan({ version: 6 }));
    fixture.detectChanges();
    expect(component.plan()?.version).toBe(6);
  });

  it('shows inline backend message on 400 and 422 errors without crashing or reloading', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    component.assignVolunteer('S1', 'p4', 'Dan');
    http.expectOne(`${baseUrl}/plan/assignments`).flush(
      { code: 'INVALID_INPUT', message: 'Invalid shift assignment request.' },
      { status: 400, statusText: 'Bad Request' },
    );
    expect(component.shiftError('S1')).toBe('Invalid shift assignment request.');

    component.assignVolunteer('S2', 'p4', 'Dan');
    http.expectOne(`${baseUrl}/plan/assignments`).flush(
      { code: 'OVERLAP', message: 'Dan is unavailable for S2.' },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    expect(component.shiftError('S2')).toBe('Dan is unavailable for S2.');
  });

  it('filters shifts by shortage/covered and search term', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    component.setFilter('shortage');
    expect(component.filteredShifts().map((s) => s.shift.shiftId)).toEqual(['S1']);

    component.setFilter('covered');
    expect(component.filteredShifts().map((s) => s.shift.shiftId)).toEqual(['S2']);

    component.setFilter('all');
    component.search.set('cara');
    expect(component.filteredShifts().map((s) => s.shift.shiftId)).toEqual(['S2']);
  });

  it('allows AI planner to create shifts and arrange people even from NO_PLAN state', () => {
    const fixture = TestBed.createComponent(ShiftsComponent);
    fixture.detectChanges();

    http.expectOne(`${baseUrl}/plan`).flush(
      { code: 'NO_PLAN', message: 'Import volunteers and shifts for this event first.' },
      { status: 404, statusText: 'Not Found' },
    );
    fixture.detectChanges();
    expect(fixture.componentInstance.noPlan()).toBe(true);

    fixture.componentInstance.useAiPreset('Create Saturday Registration and arrange everyone.');
    fixture.componentInstance.runAiPlanner();

    const aiReq = http.expectOne(`${baseUrl}/plan/ai-assist`);
    expect(aiReq.request.method).toBe('POST');
    expect(aiReq.request.body).toEqual({
      prompt: 'Create Saturday Registration and arrange everyone.',
      expectedVersion: undefined,
    });
    aiReq.flush({
      model: 'qwen/qwen3-1.7b',
      summary: 'Created 2 shifts and arranged 2 people.',
      actions: [
        { type: 'CREATE_SHIFT', detail: 'AI-SAT-REGISTRATION-1: SAT 09:00-12:00 Registration (2..3)' },
        { type: 'AUTO_ARRANGE', detail: 'Arranged 2 assignment(s) across 2 shift(s)' },
      ],
      warnings: [],
      plan: makePlan({ version: 1 }),
    });

    http.expectOne(`${baseUrl}/people`).flush(samplePeople);
    fixture.detectChanges();

    expect(fixture.componentInstance.noPlan()).toBe(false);
    expect(fixture.componentInstance.plan()?.version).toBe(1);
    expect(fixture.componentInstance.aiResult()?.actions.length).toBe(2);
    expect(fixture.nativeElement.textContent).toContain('Created 2 shifts and arranged 2 people.');
  });

  it('surfaces 503 AI_UNAVAILABLE error cleanly inside AI planner card', () => {
    const fixture = createAndLoad();
    const component = fixture.componentInstance;

    component.aiPrompt.set('Add a Medic shift');
    component.runAiPlanner();

    http.expectOne(`${baseUrl}/plan/ai-assist`).flush(
      { code: 'AI_UNAVAILABLE', message: 'Local AI assistant is not enabled on this environment.' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    fixture.detectChanges();

    expect(component.aiError()).toContain('Local AI assistant is not enabled');
  });
});
