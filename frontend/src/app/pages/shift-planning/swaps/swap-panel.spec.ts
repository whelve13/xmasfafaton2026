import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';
import { swapErrorMessage, swapStatusLabel } from './swap-panel';
import { SwapView } from './swap.service';

const base: SwapView = {
  id: 's1',
  status: 'OPEN',
  shift: { shiftId: 'a', day: 'sambata', start: '09:00', end: '12:00', post: 'Info' },
  offeredBy: 'Ana',
  claimedBy: null,
  takenBy: null,
  mine: false,
  canTake: true,
  createdAt: 0,
};

describe('swap panel helpers', () => {
  it('labels each swap status', () => {
    expect(swapStatusLabel(base)).toBe('Open');
    expect(swapStatusLabel({ ...base, status: 'CLAIMED', claimedBy: 'Radu' })).toBe('Claimed by Radu');
    expect(swapStatusLabel({ ...base, status: 'DONE', takenBy: 'Radu' })).toBe('Taken by Radu');
    expect(swapStatusLabel({ ...base, status: 'CANCELLED' })).toBe('Cancelled');
  });

  it('prefers the server message and falls back otherwise', () => {
    const conflict = new HttpErrorResponse({ status: 409, error: { message: 'Seat taken.' } });
    expect(swapErrorMessage(conflict, 'fallback')).toBe('Seat taken.');
    expect(swapErrorMessage(new HttpErrorResponse({ status: 500 }), 'fallback')).toBe('fallback');
    expect(swapErrorMessage(new Error('x'), 'fallback')).toBe('fallback');
  });
});
