import { changes, signed } from './metal-history.models';

describe('metal history figures', () => {
  const gold = {
    metal: 'GOLD' as const,
    points: [
      { at: '2026-11-03T20:00:00Z', value: '5400.10' },
      { at: '2026-12-03T20:00:00Z', value: '5511.58' },
    ],
  };
  const silver = {
    metal: 'SILVER' as const,
    points: [
      { at: '2026-11-03T20:00:00Z', value: '580.00' },
      { at: '2026-12-03T20:00:00Z', value: '571.83' },
    ],
  };

  it('states each metal’s move exactly, and the total as the sum of the moves', () => {
    const result = changes([gold, silver]);

    expect(result.rows).toEqual([
      { metal: 'GOLD', now: '5511.58', change: '111.4800' },
      { metal: 'SILVER', now: '571.83', change: '-8.1700' },
    ]);
    expect(result.total).toEqual({ now: '6083.4100', change: '103.3100' });
  });

  it('has no change for a metal with no price or one point, and keeps it out of the total', () => {
    const result = changes([
      gold,
      { metal: 'PLATINUM', points: [] },
      { metal: 'PALLADIUM', points: [{ at: '2026-12-03T20:00:00Z', value: '100.00' }] },
    ]);

    expect(result.rows[1]).toEqual({ metal: 'PLATINUM', now: null, change: null });
    expect(result.rows[2]).toEqual({ metal: 'PALLADIUM', now: '100.00', change: null });
    expect(result.total.change).toBe('111.4800');
    expect(result.total.now).toBe('5611.5800');
  });

  it('has nothing to total when nothing is priced', () => {
    expect(changes([{ metal: 'GOLD', points: [] }]).total).toEqual({ now: null, change: null });
    expect(changes([]).total).toEqual({ now: null, change: null });
  });

  it('writes a plus on a rise and leaves a fall or a flat figure alone', () => {
    expect(signed('111.4800', '$111.48')).toBe('+$111.48');
    expect(signed('-8.1700', '-$8.17')).toBe('-$8.17');
    expect(signed('0.0000', '$0.00')).toBe('$0.00');
  });
});
