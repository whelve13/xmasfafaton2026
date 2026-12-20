import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TranslationService } from '../../../service/translation.service';
import {
  CoordinatorGrantDialogComponent,
  grantErrorKey,
  groupShiftsByDay,
  scopeKey,
} from './coordinator-grant-dialog';
import { CoordinatorEntry, ScopeShift } from './organizer-console.service';

const eventId = 'evt-1';
const base = `/api/v1/events/${eventId}/shifts`;
const shifts: ScopeShift[] = [
  { shiftId: 'S3', day: 'SUN', start: '09:00', end: '12:00', post: 'Info desk' },
  { shiftId: 'S2', day: 'SAT', start: '12:00', end: '15:00', post: 'Registration' },
  { shiftId: 'S1', day: 'SAT', start: '08:00', end: '12:00', post: 'Registration' },
];

describe('grant dialog helpers', () => {
  it('groups shifts by day, Saturday first, sorted by start', () => {
    const groups = groupShiftsByDay(shifts);
    expect(groups.map((g) => g.day)).toEqual(['SAT', 'SUN']);
    expect(groups[0].shifts.map((s) => s.shiftId)).toEqual(['S1', 'S2']);
  });

  it('maps server codes to translated messages', () => {
    expect(grantErrorKey(409, 'NOT_ENROLLED')).toBe('COORDINATOR.ERROR.NOT_ENROLLED');
    expect(grantErrorKey(409, 'ACCOUNT_NOT_ACTIVE')).toBe('COORDINATOR.ERROR.ACCOUNT_NOT_ACTIVE');
    expect(grantErrorKey(400, 'SCOPE_REQUIRED')).toBe('COORDINATOR.ERROR.SCOPE_REQUIRED');
    expect(grantErrorKey(404, 'NOT_FOUND')).toBe('COORDINATOR.ERROR.INVALID_SCOPE');
    expect(grantErrorKey(403, 'FORBIDDEN')).toBe('COORDINATOR.ERROR.FORBIDDEN');
    expect(grantErrorKey(409, 'STALE_REVISION')).toBe('COORDINATOR.ERROR.CONFLICT');
    expect(grantErrorKey(500)).toBe('COORDINATOR.ERROR.GENERIC');
  });

  it('describes the scope without listing shift ids', () => {
    expect(scopeKey({ allShifts: true, shiftIds: [] }).key).toBe('COORDINATOR.SCOPE.ALL');
    expect(scopeKey({ allShifts: false, shiftIds: ['a'] }).key).toBe('COORDINATOR.SCOPE.ONE');
    expect(scopeKey({ allShifts: false, shiftIds: ['a', 'b'] })).toEqual({
      key: 'COORDINATOR.SCOPE.MANY',
      params: { count: 2 },
    });
  });
});

describe('coordinator grant dialog', () => {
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

  function open(existing: CoordinatorEntry | null = null, revoke = false) {
    const fixture = TestBed.createComponent(CoordinatorGrantDialogComponent);
    fixture.componentRef.setInput('eventId', eventId);
    fixture.componentRef.setInput('target', { name: 'Ana P.', userId: 'u-ana' });
    fixture.componentRef.setInput('shifts', shifts);
    fixture.componentRef.setInput('existing', existing);
    fixture.componentRef.setInput('startWithRevoke', revoke);
    fixture.detectChanges();
    return fixture;
  }

  it('grants all shifts by userId and ignores a second click while saving', async () => {
    const fixture = open();
    const cmp = fixture.componentInstance;
    const saved: CoordinatorEntry[] = [];
    cmp.saved.subscribe((e) => saved.push(e));

    const first = cmp.submit();
    const second = cmp.submit();
    const req = http.expectOne(`${base}/coordinators`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ userId: 'u-ana', allShifts: true });
    req.flush({ userId: 'u-ana', name: 'Ana', allShifts: true, shiftIds: [] });
    await Promise.all([first, second]);
    expect(saved).toHaveLength(1);
  });

  it('sends only the selected shifts and never an empty list', async () => {
    const fixture = open();
    const cmp = fixture.componentInstance;
    cmp.setAll(false);
    await cmp.submit();
    http.expectNone(`${base}/coordinators`);
    expect(cmp.errorKey()).toBe('COORDINATOR.ERROR.SCOPE_REQUIRED');
    expect(cmp.canSubmit()).toBe(false);

    cmp.toggle('S2', { target: { checked: true } } as unknown as Event);
    const saving = cmp.submit();
    const req = http.expectOne(`${base}/coordinators`);
    expect(req.request.body).toEqual({ userId: 'u-ana', shiftIds: ['S2'] });
    req.flush({ userId: 'u-ana', name: 'Ana', allShifts: false, shiftIds: ['S2'] });
    await saving;
  });

  it('starts from the current scope and drops shifts that no longer exist', () => {
    const fixture = open({ userId: 'u-ana', name: 'Ana', allShifts: false, shiftIds: ['S1', 'GONE'], active: true });
    const cmp = fixture.componentInstance;
    expect(cmp.managing()).toBe(true);
    expect(cmp.allShifts()).toBe(false);
    expect([...cmp.chosen()]).toEqual(['S1']);
  });

  it('shows the server reason when the person is not enrolled', async () => {
    const fixture = open();
    const cmp = fixture.componentInstance;
    const saving = cmp.submit();
    http.expectOne(`${base}/coordinators`).flush(
      { code: 'NOT_ENROLLED', message: 'x' },
      { status: 409, statusText: 'Conflict' },
    );
    await saving;
    expect(cmp.errorKey()).toBe('COORDINATOR.ERROR.NOT_ENROLLED');
    expect(cmp.busy()).toBe(false);
  });

  it('asks before revoking, then removes access', async () => {
    const grant = { userId: 'u-ana', name: 'Ana', allShifts: true, shiftIds: [], active: true };
    const fixture = open(grant, true);
    const cmp = fixture.componentInstance;
    expect(cmp.confirmingRevoke()).toBe(true);
    expect(fixture.nativeElement.textContent).toContain('COORDINATOR.DIALOG.REVOKE_BODY');
    const revoked: string[] = [];
    cmp.revoked.subscribe((id) => revoked.push(id));

    const pending = cmp.revoke();
    const req = http.expectOne(`${base}/coordinators/u-ana`);
    expect(req.request.method).toBe('DELETE');
    req.flush(null);
    await pending;
    expect(revoked).toEqual(['u-ana']);
  });

  it('shows permissions and the privacy note', () => {
    const text: string = open().nativeElement.textContent;
    expect(text).toContain('COORDINATOR.DIALOG.CAN_ATTENDANCE');
    expect(text).toContain('COORDINATOR.DIALOG.PRIVACY');
    expect(text).toContain('COORDINATOR.DIALOG.CANNOT');
  });
});
