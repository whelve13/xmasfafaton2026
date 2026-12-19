import { describe, expect, it } from 'vitest';
import { formatDayLabel, initialsOf, layoutDayShifts, parseTimeToMinutes } from './public-schedule';
import { PublicShift } from './public-schedule.service';

describe('PublicScheduleComponent helpers', () => {
  it('parses HH:mm strings into minutes', () => {
    expect(parseTimeToMinutes('09:00')).toBe(540);
    expect(parseTimeToMinutes('12:30')).toBe(750);
  });

  it('generates clean initials from safe display names', () => {
    expect(initialsOf('Alex K.')).toBe('AK');
    expect(initialsOf('Sam')).toBe('SA');
    expect(initialsOf('Volunteer')).toBe('VO');
  });

  it('formats day labels cleanly', () => {
    expect(formatDayLabel('SATURDAY')).toBe('Saturday');
  });

  it('places overlapping shifts in separate side-by-side lanes', () => {
    const shifts: PublicShift[] = [
      {
        shiftId: 'S1',
        day: 'SATURDAY',
        start: '09:00',
        end: '10:00',
        post: 'Registration',
        min: 1,
        max: 1,
        assigned: 1,
        missing: 0,
        covered: true,
        volunteers: ['Sam'],
      },
      {
        shiftId: 'S2',
        day: 'SATURDAY',
        start: '09:00',
        end: '12:00',
        post: 'Main Hall',
        min: 2,
        max: 2,
        assigned: 2,
        missing: 0,
        covered: true,
        volunteers: ['Alex', 'Rae'],
      },
    ];

    const positioned = layoutDayShifts(shifts, 8 * 60, 14 * 60);
    expect(positioned).toHaveLength(2);
    expect(positioned[0].totalLanes).toBe(2);
    expect(positioned[0].lane).not.toBe(positioned[1].lane);
  });
});
