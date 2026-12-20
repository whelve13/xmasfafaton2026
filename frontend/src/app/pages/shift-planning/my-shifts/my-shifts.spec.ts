import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { TranslationService } from '../../../service/translation.service';
import { MyShiftItem, MyShiftsComponent } from './my-shifts';
import { SwapItem } from './swaps.service';

const shift = { shiftId: 'S1', day: 'SAT', start: '09:00', end: '10:00', post: 'Registration', min: 1, max: 1 };
const swap = (over: Partial<SwapItem>): SwapItem => ({
  id: 'w1', status: 'OPEN', shift, offeredBy: 'Sam', claimedBy: null, takenBy: null,
  mine: false, canTake: true, createdAt: 0, ...over,
});

function component(): MyShiftsComponent {
  const c = Object.create(MyShiftsComponent.prototype) as MyShiftsComponent;
  return c;
}

describe('MyShiftsComponent swaps', () => {
  it('only offers seats that have not been worked yet', () => {
    const c = component();
    const item = (status: string): MyShiftItem => ({ shift, status, minutes: 0, checkInCode: null });
    expect(c.canOffer(item('PENDING'))).toBe(true);
    expect(c.canOffer(item('PRESENT'))).toBe(false);
    expect(c.canOffer(item('ABSENT'))).toBe(false);
  });

  it('lists only open swaps from other people that the volunteer may take', () => {
    const c = component();
    const swaps = { E1: [swap({}), swap({ id: 'w2', mine: true }), swap({ id: 'w3', canTake: false }),
      swap({ id: 'w4', status: 'CLAIMED' })] };
    (c as unknown as { swaps: () => unknown }).swaps = () => swaps;
    expect(c.takeable('E1').map((s) => s.id)).toEqual(['w1']);
    expect(c.myOffer('E1', 'S1')?.id).toBe('w2');
  });
});

describe('MyShiftsComponent roles', () => {
  function render() {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: TranslationService,
          useValue: { translate: (key: string) => key, currentLocale: signal('en-GB') },
        },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(MyShiftsComponent);
    fixture.detectChanges();
    return { http, fixture };
  }

  const settle = () => new Promise<void>((resolve) => setTimeout(resolve));

  it('adds a Coordinating tab next to the personal shifts, which stay as they are', async () => {
    const { http, fixture } = render();
    http.expectOne('/api/v1/shifts/mine').flush([
      { eventId: 'E1', title: 'Fair', totalMinutes: 0, total: '0 min',
        shifts: [{ shift, status: 'PENDING', minutes: 0, checkInCode: 'CODE-1' }] },
    ]);
    http.expectOne('/api/v1/shifts/coordinated').flush([
      { eventId: 'E2', title: 'Market', allShifts: true, shiftIds: [], planReady: false },
    ]);
    await settle();
    http.match((r) => r.url.includes('/swaps')).forEach((r) => r.flush({ swaps: [], requireApproval: false }));
    await settle();
    fixture.detectChanges();

    const tabs = fixture.nativeElement.querySelectorAll('[role="tab"]');
    expect(tabs).toHaveLength(2);
    expect(fixture.nativeElement.textContent).toContain('CODE-1');

    (tabs[1] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Market');
    expect(fixture.nativeElement.textContent).not.toContain('CODE-1');
    http.expectNone('/api/v1/shifts/coordinated');
    http.verify();
  });

  it('shows no tabs for a volunteer who coordinates nothing', async () => {
    const { http, fixture } = render();
    http.expectOne('/api/v1/shifts/mine').flush([]);
    http.expectOne('/api/v1/shifts/coordinated').flush([]);
    await settle();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('[role="tab"]')).toHaveLength(0);
    http.verify();
  });
});
