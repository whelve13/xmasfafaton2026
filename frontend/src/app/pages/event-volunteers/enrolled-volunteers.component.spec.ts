import { TestBed } from '@angular/core/testing';
import { provideRouter, ActivatedRoute, convertToParamMap } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { EnrolledVolunteersComponent } from './enrolled-volunteers.component';
import { EnrolledVolunteersService } from './enrolled-volunteers.service';
import { AuthService } from '../../service/auth.service';
import { TranslationService } from '../../service/translation.service';
import { USER_ROLES } from '../../config/roles.config';

describe('EnrolledVolunteersComponent', () => {
  function setup(role: string, rows: Array<{
    enrollmentId: string;
    userId: string | null;
    fullName: string;
    source: 'PORTAL' | 'CSV' | 'BOTH';
    status: 'PENDING' | 'PRESENT' | 'LATE' | 'ABSENT';
    checkedInAt: string | null;
    email?: string;
  }>) {
    const apiMock = {
      getEnrolledVolunteers: vi.fn().mockReturnValue(of(rows)),
      importCsv: vi.fn(),
    };
    const authMock = {
      hasRole: vi.fn((r: string) => r === role),
    };

    TestBed.configureTestingModule({
      imports: [EnrolledVolunteersComponent],
      providers: [
        provideRouter([]),
        { provide: EnrolledVolunteersService, useValue: apiMock },
        { provide: AuthService, useValue: authMock },
        { provide: TranslationService, useValue: { translate: (key: string) => key } },
        { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ id: 'evt-1' })) } },
      ],
    });

    const fixture = TestBed.createComponent(EnrolledVolunteersComponent);
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance, apiMock };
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
    expect(fixture.nativeElement.textContent).not.toContain('Email');
  });
});
