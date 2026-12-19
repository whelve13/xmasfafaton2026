import { describe, expect, it } from 'vitest';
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
