import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '../../../service/auth.service';
import { SupportedLanguage, TranslationService } from '../../../service/translation.service';
import { NavbarComponent } from './navbar';

describe('NavbarComponent', () => {
  function setup(initialLang: SupportedLanguage = 'en', authenticated = false, isManager = false) {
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
      canManageEvents: () => isManager,
      hasRole: () => isManager,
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

  it('keeps mobile nav menu and profile menu free of duplicate items when authenticated', () => {
    const readMenuLabels = (triggerSelector: string): string[] => {
      TestBed.resetTestingModule();
      document.querySelectorAll('.cdk-overlay-container .cdk-overlay-pane').forEach((el) => el.remove());
      const { fixture } = setup('en', true, true);
      const root: HTMLElement = fixture.nativeElement;
      const trigger = root.querySelector(triggerSelector) as HTMLButtonElement;
      trigger.click();
      fixture.detectChanges();
      const panes = Array.from(document.querySelectorAll('.cdk-overlay-pane'));
      const latestPane = panes[panes.length - 1];
      return Array.from(latestPane?.querySelectorAll('[mat-menu-item]') ?? []).map((el) =>
        (el.textContent ?? '').trim(),
      );
    };

    const mobileItems = readMenuLabels('.mobile-menu-btn');
    const profileItems = readMenuLabels('.profile-pill-btn');

    expect(mobileItems).toEqual([
      'exploreNAV.PROJECTS',
      'calendar_monthNAV.CALENDAR',
      'scheduleNAV.SHIFTS',
      'add_circleNAV.ADD_EVENT',
    ]);
    expect(profileItems).toEqual([
      'personNAV.MY_PROFILE',
      'shieldNAV.MODERATOR_DASHBOARD',
      'dashboard_customizeNAV.MANAGE_PROJECTS_NGO',
      'qr_code_scannerNAV.SCAN_PRESENCE',
      'add_to_home_screenNAV.INSTALL_APP',
      'logoutNAV.LOGOUT',
    ]);

    const overlap = mobileItems.filter((item) => profileItems.includes(item));
    expect(overlap).toEqual([]);
  });

  it('strips leading plus sign from the mobile Add Event menu label', () => {
    TestBed.resetTestingModule();
    const { fixture, translationMock } = setup('ro', true, true);
    translationMock.translate.mockImplementation((key: string) =>
      key === 'NAV.ADD_EVENT' ? '+ Adaugă eveniment' : key,
    );

    const component = fixture.componentInstance;
    expect(component.addEventMenuLabel()).toBe('Adaugă eveniment');
  });
});
