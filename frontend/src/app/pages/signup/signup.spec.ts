import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { CombinedGraphQLErrors } from '@apollo/client/errors';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { CreateUserGQL } from '../../core/graphql/services.public';
import { TranslationService } from '../../service/translation.service';
import { SignupComponent } from './signup';

describe('Create account', () => {
  const navigate = vi.fn();
  const mutate = vi.fn();
  const email = 'ana@example.test';
  const conflict = (code: string) => new CombinedGraphQLErrors({
    errors: [{ message: 'Conflict', extensions: { code } }],
  });
  let page: SignupComponent;

  beforeEach(() => {
    vi.resetAllMocks();
    TestBed.configureTestingModule({
      providers: [
        { provide: Router, useValue: { navigate } },
        { provide: CreateUserGQL, useValue: { mutate } },
        { provide: TranslationService, useValue: { translate: (key: string) => key } },
      ],
    });
    page = TestBed.runInInjectionContext(() => new SignupComponent());
    page.signupForm.patchValue({
      firstName: 'Ana', lastName: 'Test', email, phoneNumber: '+37360000000',
      password: 'Secret123!', confirmPassword: 'Secret123!', acceptTerms: true,
    });
  });

  it.each([
    ['new account', of({ data: { createUser: { id: '1' } } }), false],
    ['pending account', throwError(() => conflict('409-005')), false],
    ['pending result', of({ error: conflict('409-005') }), false],
    ['lost response', throwError(() => new HttpErrorResponse({ status: 0 })), true],
  ] as const)('opens the code screen for %s', (_, response, uncertain) => {
    mutate.mockReturnValue(response);
    page.onSubmit();
    expect(navigate).toHaveBeenCalledWith(['/confirmare-otp'], {
      state: { registrationEmail: email, uncertain },
    });
    expect(page.errorMessage()).toBeNull();
  });

  it('does not redirect active accounts', () => {
    mutate.mockReturnValue(throwError(() => conflict('409-001')));
    page.onSubmit();
    expect(navigate).not.toHaveBeenCalled();
    expect(page.errorMessage()).toBe('SIGNUP.ERRORS.EMAIL_EXISTS');
  });
});
