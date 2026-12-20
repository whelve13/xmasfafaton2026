import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../../service/auth.service';
import { SupportedLanguage, TranslationService } from '../../../service/translation.service';
import { NavbarComponent } from './navbar';

describe('NavbarComponent', () => {
  function setup(initialLang: SupportedLanguage = 'en', authenticated = false) {
    const currentLang = signal<SupportedLanguage>(initialLang);
    const translationMock = {
      currentLang,
      setLanguage: vi.fn((lang: SupportedLanguage) => {
        currentLang.set(lang);
      }),
      translate: vi.fn((key: string) => key),
    };

    const authMock = {
      isAuthenticated: signal(authenticated),
      canManageEvents: () => false,
      hasRole: () => false,
      getUserInitials: () => 'AB',
      getName: () => 'Alex',
      currentUser: signal(null),
      login: vi.fn(),
      logout: vi.fn(),
    };

    TestBed.configureTestingModule({
      imports: [NavbarComponent],
      providers: [
        provideRouter([]),
        { provide: TranslationService, useValue: translationMock },
        { provide: AuthService, useValue: authMock },
      ],
    });

    const fixture = TestBed.createComponent(NavbarComponent);
    fixture.detectChanges();
    return { fixture, translationMock };
  }

  it('renders the Stefanini-style language switcher at the right end of header actions without a globe icon', () => {
    const { fixture } = setup('en', false);
    const root: HTMLElement = fixture.nativeElement;

    const actions = root.querySelector('.header-actions');
    expect(actions?.lastElementChild?.classList.contains('lang')).toBe(true);

    const trigger = root.querySelector('.lang-trigger') as HTMLButtonElement;
    expect(trigger.textContent?.trim()).toBe('EN');
    expect(trigger.querySelector('.lang-arrow')).not.toBeNull();
    expect(root.querySelector('.lang-icon')).toBeNull();
  });

  it('toggles open state, switches language, and closes on selection, outside click, or Escape', () => {
    const { fixture, translationMock } = setup('en', false);
    const root: HTMLElement = fixture.nativeElement;
    const langEl = root.querySelector('.lang') as HTMLElement;
    const trigger = root.querySelector('.lang-trigger') as HTMLButtonElement;

    expect(langEl.classList.contains('active')).toBe(false);
    expect(trigger.getAttribute('aria-expanded')).toBe('false');

    trigger.click();
    fixture.detectChanges();

    expect(langEl.classList.contains('active')).toBe(true);
    expect(trigger.getAttribute('aria-expanded')).toBe('true');

    const options = Array.from(root.querySelectorAll('.lang-option')) as HTMLButtonElement[];
    expect(options.map((el) => el.textContent?.trim())).toEqual(['RO', 'RU']);

    options[0].click();
    fixture.detectChanges();

    expect(translationMock.setLanguage).toHaveBeenCalledWith('ro');
    expect(langEl.classList.contains('active')).toBe(false);
    expect(trigger.textContent?.trim()).toBe('RO');

    trigger.click();
    fixture.detectChanges();
    expect(langEl.classList.contains('active')).toBe(true);

    document.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    fixture.detectChanges();
    expect(langEl.classList.contains('active')).toBe(false);

    trigger.click();
    fixture.detectChanges();
    expect(langEl.classList.contains('active')).toBe(true);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(langEl.classList.contains('active')).toBe(false);
  });

  it('shows all nav links when signed out and opens sign-in notice for Calendar and Shifts', () => {
    const { fixture } = setup('en', false);
    const root: HTMLElement = fixture.nativeElement;

    const links = Array.from(root.querySelectorAll('.nav-links .nav-link')) as HTMLAnchorElement[];
    expect(links.map((el) => el.textContent?.trim())).toEqual([
      'NAV.PROJECTS',
      'NAV.CALENDAR',
      'NAV.SHIFTS',
    ]);

    expect(root.querySelector('.auth-notice-toast')).toBeNull();

    links[2].click();
    fixture.detectChanges();
    expect(root.querySelector('.auth-notice-toast')).not.toBeNull();

    const closeBtn = root.querySelector('.auth-notice-close') as HTMLButtonElement;
    closeBtn.click();
    fixture.detectChanges();
    expect(root.querySelector('.auth-notice-toast')).toBeNull();
  });
});
