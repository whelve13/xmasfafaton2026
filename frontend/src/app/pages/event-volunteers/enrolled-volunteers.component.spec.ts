import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, ActivatedRoute, convertToParamMap } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { EnrolledVolunteersComponent } from './enrolled-volunteers.component';
import { EnrolledVolunteersService } from './enrolled-volunteers.service';
import { AuthService } from '../../service/auth.service';
import { USER_ROLES } from '../../config/roles.config';
import { TranslationService } from '../../service/translation.service';
import {
  AccessView,
  OrganizerConsoleService,
} from '../shift-planning/organizer-console/organizer-console.service';

const settle = () => new Promise<void>((resolve) => setTimeout(resolve));
const shifts = [{ shiftId: 'S1', day: 'SAT', start: '08:00', end: '12:00', post: 'Registration' }];

describe('EnrolledVolunteersComponent', () => {
  function setup(role: string, rows: Array<{
    enrollmentId: string;
    userId: string | null;
    fullName: string;
    source: 'PORTAL' | 'CSV' | 'BOTH';
    status: 'PENDING' | 'PRESENT' | 'LATE' | 'ABSENT';
    checkedInAt: string | null;
    email?: string;
  }>, access: Observable<AccessView> = of({ coordinators: [], links: [] })) {
    const accessMock = {
      access: vi.fn().mockReturnValue(access),
      scopeShifts: vi.fn().mockReturnValue(of(shifts)),
    };
    const apiMock = {
      getEnrolledVolunteers: vi.fn().mockReturnValue(of(rows)),
      importCsv: vi.fn(),
    };
    const authMock = {
      hasRole: vi.fn((r: string) => r === role),
      getSubject: vi.fn(() => 'me'),
    };

    TestBed.configureTestingModule({
      imports: [EnrolledVolunteersComponent],
      providers: [
        provideRouter([]),
        { provide: EnrolledVolunteersService, useValue: apiMock },
        { provide: AuthService, useValue: authMock },
        { provide: OrganizerConsoleService, useValue: accessMock },
        { provide: TranslationService, useValue: { translate: (key: string) => key } },
        { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ id: 'evt-1' })) } },
      ],
    });

    const fixture = TestBed.createComponent(EnrolledVolunteersComponent);
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance, apiMock, accessMock };
  }

  it('loads enrolled volunteers and computes status counts', () => {
    const { component } = setup(USER_ROLES.NGO, [
      { enrollmentId: '1', userId: 'u1', fullName: 'Ana Rusu', source: 'PORTAL', status: 'PRESENT', checkedInAt: '2026-12-20T08:55:00Z', email: 'ana@example.test' },
      { enrollmentId: '2', userId: null, fullName: 'Ion Popa', source: 'CSV', status: 'PENDING', checkedInAt: null, email: 'ion@example.test' },
    ]);

    expect(component.counts().ALL).toBe(2);
    expect(component.counts().PRESENT).toBe(1);
    expect(component.counts().PENDING).toBe(1);
    expect(component.hasEmailColumn()).toBe(true);
  });

  it('hides email column when server omits email for moderators', () => {
    const { component, fixture } = setup(USER_ROLES.MODERATOR, [
      { enrollmentId: '1', userId: 'u1', fullName: 'Ana Rusu', source: 'PORTAL', status: 'LATE', checkedInAt: '2026-12-20T09:15:00Z' },
    ]);

    expect(component.hasEmailColumn()).toBe(false);
    expect(fixture.nativeElement.textContent).not.toContain('ENROLLED_VOLUNTEERS.TABLE.EMAIL');
  });

  it('never asks volunteers for coordinator access', () => {
    const { component, accessMock } = setup(USER_ROLES.VOLUNTEER, []);
    expect(accessMock.access).not.toHaveBeenCalled();
    expect(component.showRoles()).toBe(false);
  });

  it('asks moderator event owners for coordinator access (PR #35)', () => {
    const { accessMock } = setup(USER_ROLES.MODERATOR, []);
    expect(accessMock.access).toHaveBeenCalledWith('evt-1');
  });

  it('shows the event role and the right action for each row', async () => {
    const coordinators = [
      { userId: 'u-coord', name: 'Dan', allShifts: true, shiftIds: [], state: 'ACTIVE' as const, active: true },
      { userId: 'u-old', name: 'Old', allShifts: true, shiftIds: [], state: 'NOT_ENROLLED' as const, active: false },
    ];
    const { component, fixture } = setup(
      USER_ROLES.NGO,
      [
        { enrollmentId: '1', userId: 'u-coord', fullName: 'Dan Coord', source: 'PORTAL', status: 'PENDING', checkedInAt: null },
        { enrollmentId: '2', userId: 'u-vol', fullName: 'Vera Vol', source: 'PORTAL', status: 'PENDING', checkedInAt: null },
        { enrollmentId: '3', userId: null, fullName: 'Csv Only', source: 'CSV', status: 'PENDING', checkedInAt: null },
        { enrollmentId: '4', userId: 'me', fullName: 'Organizer Self', source: 'PORTAL', status: 'PENDING', checkedInAt: null },
      ],
      of({ coordinators, links: [] }),
    );
    await settle();
    fixture.detectChanges();

    expect(component.showRoles()).toBe(true);
    const rows: HTMLTableRowElement[] = Array.from(fixture.nativeElement.querySelectorAll('tbody tr'));
    const cell = (name: string) =>
      rows.find((r) => r.textContent?.includes(name))!.querySelector('.cell-role') as HTMLElement;

    expect(cell('Dan Coord').textContent).toContain('COORDINATOR.ROLE.COORDINATOR');
    expect(cell('Dan Coord').textContent).toContain('COORDINATOR.ACTION.MANAGE');
    expect(cell('Vera Vol').textContent).toContain('COORDINATOR.ACTION.MAKE');
    const csvButton = cell('Csv Only').querySelector('button') as HTMLButtonElement;
    expect(csvButton.disabled).toBe(true);
    expect(cell('Csv Only').textContent).toContain('COORDINATOR.PAGE.CSV_ONLY');
    expect(cell('Organizer Self').querySelector('button')).toBeNull();

    // A grant that no longer gives access is listed apart and never shown as a coordinator badge.
    expect(component.pausedGrants().map((g) => g.userId)).toEqual(['u-old']);
    expect(fixture.nativeElement.textContent).toContain('COORDINATOR.STATE.NOT_ENROLLED');
  });

  it('opens the grant dialog by account id and refuses rows without an account', async () => {
    const { component } = setup(USER_ROLES.NGO, [
      { enrollmentId: '2', userId: 'u-vol', fullName: 'Vera Vol', source: 'PORTAL', status: 'PENDING', checkedInAt: null },
      { enrollmentId: '3', userId: null, fullName: 'Csv Only', source: 'CSV', status: 'PENDING', checkedInAt: null },
    ]);
    await settle();
    component.openGrant(component.volunteers()[1]);
    expect(component.grantDialog()).toBeNull();
    component.openGrant(component.volunteers()[0]);
    expect(component.grantDialog()?.target).toEqual({ name: 'Vera Vol', userId: 'u-vol' });
  });

  it('explains that the shift plan is needed first', async () => {
    const noPlan = throwError(
      () => new HttpErrorResponse({ status: 404, error: { code: 'NO_PLAN', message: 'x' } }),
    );
    const { component, fixture } = setup(USER_ROLES.NGO, [], noPlan);
    await settle();
    fixture.detectChanges();
    expect(component.coordinatorState()).toBe('no-plan');
    expect(fixture.nativeElement.textContent).toContain('COORDINATOR.PAGE.NEEDS_PLAN');
  });
});
