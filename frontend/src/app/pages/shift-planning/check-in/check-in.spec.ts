import { describe, expect, it } from 'vitest';
import { formatDuration, suggestLateTime } from './check-in';

describe('CheckInComponent helpers', () => {
  it('formats worked minutes accurately for rehearsal scenarios', () => {
    expect(formatDuration(0)).toBe('0 min');
    expect(formatDuration(60)).toBe('1 h');
    expect(formatDuration(165)).toBe('2 h 45 min');
    expect(formatDuration(225)).toBe('3 h 45 min'); // 60 + 165 + 0
    expect(formatDuration(405)).toBe('6 h 45 min'); // after correcting Rae to present
  });

  it('clamps negative minutes to 0 min', () => {
    expect(formatDuration(-15)).toBe('0 min');
  });

  it('suggests default late arrival 15 minutes after shift start', () => {
    expect(suggestLateTime('09:00')).toBe('09:15');
    expect(suggestLateTime('13:50')).toBe('14:05');
    expect(suggestLateTime('invalid')).toBe('09:15');
  });
});
