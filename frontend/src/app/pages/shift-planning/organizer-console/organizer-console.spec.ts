import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TranslationService } from '../../../service/translation.service';
import { PlanView, Shift } from '../shifts/shift-plan.service';
import { AccessPanelComponent } from './access-panel';
import { ShiftEditorComponent } from './shift-editor';

const eventId = 'evt-1';
const base = `/api/v1/events/${eventId}/shifts`;
const shift: Shift = { shiftId: 'S1', day: 'SAT', start: '09:00', end: '12:00', post: 'Registration', min: 2, max: 3 };
const plan = { eventId, version: 4, shifts: [] } as unknown as PlanView;

/** Lets the component's chained promises settle so its next request is sent. */
const settle = () => new Promise<void>((resolve) => setTimeout(resolve));

describe('organizer console', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: TranslationService, useValue: { translate: (key: string) => key } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function editor() {
    const fixture = TestBed.createComponent(ShiftEditorComponent);
    fixture.componentRef.setInput('eventId', eventId);
    fixture.componentRef.setInput('shifts', [shift]);
    fixture.detectChanges();
    return fixture;
  }

  it('creates a shift with a fresh id and emits the new plan', async () => {
    const fixture = editor();
    const emitted: PlanView[] = [];
    fixture.componentInstance.planChanged.subscribe((p) => emitted.push(p));
    fixture.componentInstance.startCreate();
    fixture.componentInstance.draft.update((d) => ({ ...d, post: 'Info desk', min: 1, max: 2 }));

    const done = fixture.componentInstance.submit();
    const req = http.expectOne(`${base}/shift/X-2`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toMatchObject({ post: 'Info desk', day: 'SAT', min: 1, max: 2, confirm: false });
    req.flush({ shift: null, removedSeats: [], plan });
    await done;

    expect(emitted[0].version).toBe(4);
    expect(fixture.componentInstance.showForm()).toBe(false);
  });

  it('asks before dropping seats and retries with confirm=true', async () => {
    const fixture = editor();
    const cmp = fixture.componentInstance;
    const first = cmp.confirmDelete('S1');
    const req = http.expectOne((r) => r.url === `${base}/shift/S1` && r.params.get('confirm') === 'false');
    req.flush({ code: 'WOULD_UNASSIGN', message: 'This would remove 1 assignment(s): Alice.' }, { status: 409, statusText: 'Conflict' });
    await first;
    expect(cmp.confirmation()?.message).toContain('Alice');

    const second = cmp.confirmDrop();
    const retry = http.expectOne((r) => r.url === `${base}/shift/S1` && r.params.get('confirm') === 'true');
    retry.flush({ shift: null, removedSeats: ['Alice'], plan });
    await second;
    expect(cmp.confirmation()).toBeNull();
  });

  it('explains when attendance blocks the change', async () => {
    const fixture = editor();
    const cmp = fixture.componentInstance;
    const pending = cmp.confirmDelete('S1');
    http.expectOne((r) => r.url === `${base}/shift/S1`).flush(
      { code: 'ATTENDANCE_RECORDED', message: 'x' },
      { status: 409, statusText: 'Conflict' },
    );
    await pending;
    expect(cmp.error()).toContain('Attendance is already recorded');
    expect(cmp.confirmation()).toBeNull();
  });

  it('grants a coordinator for all shifts and links a volunteer account', async () => {
    const fixture = TestBed.createComponent(AccessPanelComponent);
    fixture.componentRef.setInput('eventId', eventId);
    fixture.componentRef.setInput('shifts', [shift]);
    fixture.componentRef.setInput('people', [{ personId: 'p1', displayName: 'Alice', windows: [] }]);
    fixture.detectChanges();
    const cmp = fixture.componentInstance;

    const opening = cmp.toggle();
    http.expectOne(`${base}/access`).flush({ coordinators: [], links: [] });
    await opening;

    cmp.coordinatorEmail.set('coord@example.com');
    cmp.grant();
    // Scope is chosen in the shared grant dialog; the panel only names who it is for.
    expect(cmp.dialog()?.target).toEqual({ name: 'coord@example.com', email: 'coord@example.com' });
    http.expectNone(`${base}/coordinators`);
    const saving = cmp.onSaved({ userId: 'u1', name: 'Coord', allShifts: true, shiftIds: [] });
    http.expectOne(`${base}/access`).flush({
      coordinators: [{ userId: 'u1', name: 'Coord', allShifts: true, shiftIds: [], active: true }],
      links: [],
    });
    await saving;
    expect(cmp.dialog()).toBeNull();
    expect(cmp.coordinatorEmail()).toBe('');
    expect(cmp.access().coordinators).toHaveLength(1);

    cmp.linkPersonId.set('p1');
    cmp.linkEmail.set('alice@example.com');
    const linking = cmp.link();
    const link = http.expectOne(`${base}/people/p1/account`);
    expect(link.request.body).toEqual({ email: 'alice@example.com' });
    link.flush({ personId: 'p1', name: 'Alice', userId: 'u2', account: 'Alice A' });
    await settle();
    http.expectOne(`${base}/access`).flush({
      coordinators: [],
      links: [{ personId: 'p1', name: 'Alice', userId: 'u2', account: 'Alice A' }],
    });
    await linking;
    expect(cmp.unlinkedPeople()).toHaveLength(0);
  });

  it('asks for an email before opening the grant dialog', () => {
    const fixture = TestBed.createComponent(AccessPanelComponent);
    fixture.componentRef.setInput('eventId', eventId);
    fixture.componentRef.setInput('shifts', [shift]);
    const cmp = fixture.componentInstance;
    cmp.grant();
    expect(cmp.error()).toContain('COORDINATOR.ACCESS.ERR_EMAIL');
    expect(cmp.dialog()).toBeNull();
  });

  it('lists paused grants after active ones and opens revoke confirmation', () => {
    const fixture = TestBed.createComponent(AccessPanelComponent);
    fixture.componentRef.setInput('eventId', eventId);
    fixture.componentRef.setInput('shifts', [shift]);
    const cmp = fixture.componentInstance;
    const paused = { userId: 'u2', name: 'Old', allShifts: true, shiftIds: [], state: 'NOT_ENROLLED' as const, active: false };
    const active = { userId: 'u1', name: 'Coord', allShifts: false, shiftIds: ['S1'], state: 'ACTIVE' as const, active: true };
    cmp.access.set({ coordinators: [paused, active], links: [] });
    expect(cmp.coordinators().map((c) => c.userId)).toEqual(['u1', 'u2']);
    cmp.manage(paused, true);
    expect(cmp.dialog()).toEqual({ target: { name: 'Old', userId: 'u2' }, existing: paused, revoke: true });
  });
});
