import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ConfirmRegistrationOtpGQL, ResendRegistrationOtpGQL } from '../../core/graphql/services.public';
import { AuthService } from '../../service/auth.service';
import { OtpConfirmationComponent } from './otp-confirmation';

describe('Registration recovery', () => {
  const resend = vi.fn();
  const confirm = vi.fn();

  beforeEach(() => {
    vi.resetAllMocks();
    TestBed.configureTestingModule({
      imports: [OtpConfirmationComponent],
      providers: [
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({}) } } },
        { provide: ConfirmRegistrationOtpGQL, useValue: { mutate: confirm } },
        { provide: ResendRegistrationOtpGQL, useValue: { mutate: resend } },
        { provide: AuthService, useValue: {} },
      ],
    });
  });

  it('only shows the code input after signup and uses the submitted email', async () => {
    const previous = history.state;
    try {
      history.replaceState({ registrationEmail: 'ana@example.test' }, '');
      const fixture = TestBed.createComponent(OtpConfirmationComponent);
      fixture.detectChanges();
      await fixture.whenStable();
      const root: HTMLElement = fixture.nativeElement;
      expect(root.querySelector('#registrationEmail')?.parentElement?.style.display).toBe('none');
      expect(root.querySelector('#otpInput')).not.toBeNull();
      expect(fixture.componentInstance.email()).toBe('ana@example.test');
    } finally {
      history.replaceState(previous, '');
    }
  });

  it('accepts an existing code without a signup response or another email', () => {
    const page = TestBed.createComponent(OtpConfirmationComponent).componentInstance;
    page.ngOnInit();
    page.changeEmail('ana@example.test');
    page.otpCode.set('123456');
    confirm.mockReturnValue(of({ error: new Error('offline') }));
    page.onVerify();
    expect(confirm).toHaveBeenCalledWith({ variables: { email: 'ana@example.test', otp: '123456' } });
    expect(resend).not.toHaveBeenCalled();
    expect(page.isLoading()).toBe(false);
    page.changeEmail('bob@example.test');
    expect(page.otpCode()).toBe('');
  });

  it('allows a retry after transport and GraphQL failures and throttles only on success', () => {
    const page = TestBed.createComponent(OtpConfirmationComponent).componentInstance;
    page.changeEmail('ana@example.test');
    resend.mockReturnValueOnce(throwError(() => new Error('offline')))
      .mockReturnValueOnce(of({ data: { resendRegistrationOtp: false } }))
      .mockReturnValueOnce(of({ data: { resendRegistrationOtp: true } }));
    page.onResend();
    expect(page.isResending()).toBe(false);
    page.onResend();
    expect(page.successMessage()).toBeNull();
    page.onResend();
    page.onResend();
    expect(resend).toHaveBeenCalledTimes(3);
    expect(page.resendCooldown()).toBe(60);
  });
});
