import { describe, expect, it } from 'vitest';
import { buildQrGrid } from './qr-code';

describe('buildQrGrid', () => {
  it('returns an empty grid for an empty value', () => {
    expect(buildQrGrid('')).toEqual({ size: 0, path: '' });
  });

  it('builds a square grid with a quiet zone and dark modules', () => {
    const grid = buildQrGrid('CHECKIN-1234');
    expect(grid.size).toBeGreaterThanOrEqual(25);
    expect(grid.path.startsWith('M')).toBe(true);
    expect((grid.path.match(/M/g) ?? []).length).toBeGreaterThan(50);
  });

  it('is deterministic', () => {
    expect(buildQrGrid('abc').path).toBe(buildQrGrid('abc').path);
    expect(buildQrGrid('abc').path).not.toBe(buildQrGrid('abd').path);
  });
});
