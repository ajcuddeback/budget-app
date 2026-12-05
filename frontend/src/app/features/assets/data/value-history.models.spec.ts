import { describe, expect, it } from 'vitest';
import { lineChange, stepPoints } from './value-history.models';

describe('stepPoints', () => {
  it('holds a value until the day it changes: the step goes up on that day, not before', () => {
    expect(
      stepPoints([
        { day: '2026-01-01', value: '100.0000' },
        { day: '2026-03-01', value: '150.0000' },
        { day: '2026-06-01', value: '120.0000' },
      ]),
    ).toEqual([
      { day: '2026-01-01', value: '100.0000' },
      { day: '2026-03-01', value: '100.0000' },
      { day: '2026-03-01', value: '150.0000' },
      { day: '2026-06-01', value: '150.0000' },
      { day: '2026-06-01', value: '120.0000' },
    ]);
  });

  it('adds nothing for a point that repeats the value, such as today', () => {
    expect(
      stepPoints([
        { day: '2026-01-01', value: '100.0000' },
        { day: '2026-12-05', value: '100.0000' },
      ]),
    ).toEqual([
      { day: '2026-01-01', value: '100.0000' },
      { day: '2026-12-05', value: '100.0000' },
    ]);
  });

  it('keeps one point and none as they are', () => {
    expect(stepPoints([])).toEqual([]);
    expect(stepPoints([{ day: '2026-01-01', value: '1.0000' }])).toEqual([
      { day: '2026-01-01', value: '1.0000' },
    ]);
  });
});

describe('lineChange', () => {
  it('is the last value and last less first, exactly', () => {
    expect(
      lineChange([
        { day: '2026-01-01', value: '100.1000' },
        { day: '2026-06-01', value: '90.0500' },
      ]),
    ).toEqual({ now: '90.0500', change: '-10.0500' });
  });

  it('has no change for fewer than two points', () => {
    expect(lineChange([{ day: '2026-01-01', value: '1.0000' }])).toEqual({
      now: '1.0000',
      change: null,
    });
    expect(lineChange([])).toEqual({ now: null, change: null });
  });
});
