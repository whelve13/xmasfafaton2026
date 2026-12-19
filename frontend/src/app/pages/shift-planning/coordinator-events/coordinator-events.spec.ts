import { describe, expect, it } from 'vitest';
import { scopeLabel } from './coordinator-events';

describe('scopeLabel', () => {
  it('describes full and partial access', () => {
    expect(scopeLabel({ eventId: 'e', title: null, allShifts: true, shiftIds: [] })).toBe('All shifts');
    expect(scopeLabel({ eventId: 'e', title: null, allShifts: false, shiftIds: ['a'] })).toBe('1 shift');
    expect(scopeLabel({ eventId: 'e', title: null, allShifts: false, shiftIds: ['a', 'b'] })).toBe('2 shifts');
  });
});
