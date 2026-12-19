import { Component, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormBuilder,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { CommonModule } from '@angular/common';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { APP_ROUTES } from '../../config/routes.config';
import { TranslatePipe } from '../../common/pipes/translate-pipe';
import { TranslationService } from '../../service/translation.service';
import { CreateUserRole, EventCategory } from '../../core/graphql/types';
import { CreateUserGQL } from '../../core/graphql/services.public';

export type AccountRole = 'volunteer' | 'ngo';

/**
 * Cross-field validator to ensure password and confirmPassword match
 */
export const passwordMatchValidator: ValidatorFn = (
  control: AbstractControl
): ValidationErrors | null => {
  const password = control.get('password');
  const confirmPassword = control.get('confirmPassword');

  if (!password || !confirmPassword) {
    return null;
  }

  return password.value === confirmPassword.value
    ? null
    : { passwordMismatch: true };
};

@Component({
  selector: 'app-signup',
  imports: [
    CommonModule,
    ReactiveFormsModule,
    RouterLink,
    MatIconModule,
    MatButtonModule,
    TranslatePipe,
  ],
  templateUrl: './signup.html',
  styleUrl: './signup.scss',
})
export class SignupComponent {
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly createUserGQL = inject(CreateUserGQL);
  readonly translationService = inject(TranslationService);

  readonly routes = APP_ROUTES;
  readonly eventTypesList = Object.values(EventCategory);

  // UI state signals
  readonly role = signal<AccountRole>('volunteer');
  readonly showPassword = signal<boolean>(false);
  readonly selectedInterests = signal<EventCategory[]>([]);
  readonly categoryDropdownOpen = signal<boolean>(false);
  readonly isSubmitted = signal<boolean>(false);
  readonly isLoading = signal<boolean>(false);
  readonly errorMessage = signal<string | null>(null);

  // Reactive form group with validators
  readonly signupForm = this.fb.group(
    {
      firstName: ['', [Validators.required, Validators.maxLength(50)]],
      lastName: ['', [Validators.required, Validators.maxLength(50)]],
      orgName: ['', [Validators.maxLength(100)]],
      email: ['', [Validators.required, Validators.email, Validators.maxLength(255)]],
      phoneNumber: ['', [Validators.required, Validators.pattern(/^[+0-9\s-]{8,20}$/)]],
      password: ['', [Validators.required, Validators.minLength(8), Validators.maxLength(72)]],
      confirmPassword: ['', [Validators.required]],
      acceptTerms: [false, [Validators.requiredTrue]],
    },
    { validators: passwordMatchValidator }
  );

  // Convenient getter for template controls
  get f() {
    return this.signupForm.controls;
  }

  /**
   * Switch account role (volunteer vs organization) and update validation rules
   */
  setRole(selectedRole: AccountRole): void {
    this.role.set(selectedRole);

    const orgNameControl = this.signupForm.get('orgName');
    if (selectedRole === 'ngo') {
      orgNameControl?.setValidators([Validators.required, Validators.maxLength(100)]);
    } else {
      orgNameControl?.clearValidators();
      orgNameControl?.setValue('');
    }
    orgNameControl?.updateValueAndValidity();
  }

  /**
   * Toggle password text/obscured visibility
   */
  toggleShowPassword(): void {
    this.showPassword.update((visible) => !visible);
  }

  /**
   * Toggle dropdown open state for categories/interests
   */
  toggleCategoryDropdown(): void {
    this.categoryDropdownOpen.set(!this.categoryDropdownOpen());
  }

  /**
   * Toggle an interest/category selection
   */
  toggleInterest(category: EventCategory): void {
    const current = this.selectedInterests();
    if (current.includes(category)) {
      this.selectedInterests.set(current.filter((c) => c !== category));
    } else {
      this.selectedInterests.set([...current, category]);
    }
  }

  /**
   * Resolve translated label for category item
   */
  getCategoryLabel(type: EventCategory): string {
    const translated = this.translationService.translate(type);
    return translated && translated !== type ? translated : type;
  }

  /**
   * Dropdown trigger button label
   */
  get dropdownTriggerLabel(): string {
    const count = this.selectedInterests().length;
    if (count === 0) {
      const trans = this.translationService.translate('ADD_EVENT.CATEGORIES_DROPDOWN');
      return trans && trans !== 'ADD_EVENT.CATEGORIES_DROPDOWN' ? trans : 'Categorii';
    }
    const suffix = this.translationService.translate('ADD_EVENT.CATEGORIES_COUNT');
    const validSuffix = suffix && suffix !== 'ADD_EVENT.CATEGORIES_COUNT' ? suffix : 'categorii selectate';
    return `${count} ${validSuffix}`;
  }

  private showRecovery(): void {
    document.querySelector<HTMLElement>('.resume-otp')?.focus();
  }

  onSubmit(): void {
    if (this.isLoading()) return;
    if (this.signupForm.invalid) {
      this.signupForm.markAllAsTouched();
      return;
    }

    this.isLoading.set(true);
    this.errorMessage.set(null);

    const val = this.signupForm.getRawValue();
    const isNgo = this.role() === 'ngo';

    const input = {
      firstName: val.firstName?.trim() || '',
      lastName: val.lastName?.trim() || '',
      email: val.email?.trim() || '',
      phoneNumber: val.phoneNumber?.trim() || '',
      password: val.password || '',
      role: isNgo ? CreateUserRole.Ngo : CreateUserRole.Volunteer,
      companyName: isNgo ? val.orgName?.trim() || null : null,
      eventCategoryPreferences: !isNgo ? this.selectedInterests() : [],
    };

    this.createUserGQL.mutate({ variables: { input } }).subscribe({
      next: (result) => {
        this.isLoading.set(false);
        if (result.data?.createUser) {
          this.isSubmitted.set(true);
          this.router.navigate(['/' + this.routes.OTP], {
            state: { registrationEmail: input.email },
          });
        } else if (result.error) {
          this.errorMessage.set(result.error.message);
          this.showRecovery();
        }
      },
      error: (err) => {
        this.isLoading.set(false);
        this.showRecovery();
        const msg = err?.graphQLErrors?.[0]?.message || err?.message || '';
        if (msg.includes('already exists') || msg.includes('E409_001')) {
          this.errorMessage.set(
            this.translationService.translate('SIGNUP.ERRORS.EMAIL_EXISTS') ||
              'Un cont cu această adresă de email există deja.'
          );
        } else {
          this.errorMessage.set(
            msg || 'A apărut o eroare la înregistrare. Vă rugăm să încercați din nou.'
          );
        }
      },
    });
  }
}
