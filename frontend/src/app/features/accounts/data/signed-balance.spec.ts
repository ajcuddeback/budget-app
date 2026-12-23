import {
  cardCorrection,
  cardFigure,
  fromLedger,
  readTypedSign,
  startingNegative,
  toLedger,
} from './signed-balance';

describe('signed balance (#147)', () => {
  describe('toLedger', () => {
    it('stores a card owing 523.10 as the ledger’s negative', () => {
      // "Owed" is the ledger's negative side on a card.
      expect(toLedger('523.10', true)).toBe('-523.10');
    });

    it('stores a card in credit as positive', () => {
      expect(toLedger('12.50', false)).toBe('12.50');
    });

    it('stores an overdrawn current account as negative', () => {
      expect(toLedger('80', true)).toBe('-80');
    });

    it('leaves the figure exactly as typed, only the sign changes', () => {
      expect(toLedger(' 12345678901234.5678 ', true)).toBe('-12345678901234.5678');
    });

    it('never puts a minus on zero or on nothing', () => {
      expect(toLedger('0', true)).toBe('0');
      expect(toLedger('0.00', true)).toBe('0.00');
      expect(toLedger('', true)).toBe('');
    });

    it('passes a figure that is not one on, for the validator to refuse', () => {
      expect(toLedger('1,00', true)).toBe('-1,00');
    });
  });

  describe('fromLedger', () => {
    it('reads a card’s negative balance as owed', () => {
      expect(fromLedger('-215.24', true)).toEqual({ figure: '215.24', negative: true });
    });

    it('reads a positive balance as in credit on a card, in the black elsewhere', () => {
      expect(fromLedger('40.00', true)).toEqual({ figure: '40.00', negative: false });
      expect(fromLedger('40.00', false)).toEqual({ figure: '40.00', negative: false });
    });

    it('gives zero the side the type starts on', () => {
      expect(fromLedger('0.0000', true)).toEqual({ figure: '0.0000', negative: true });
      expect(fromLedger('', false)).toEqual({ figure: '', negative: false });
      expect(fromLedger('-0', false)).toEqual({ figure: '0', negative: false });
    });

    it('round-trips with toLedger', () => {
      for (const ledger of ['-523.10', '523.10', '0', '-0.5000']) {
        const split = fromLedger(ledger, true);
        expect(toLedger(split.figure, split.negative)).toBe(ledger);
      }
    });
  });

  it('starts a card on owed and anything else in the black', () => {
    expect(startingNegative(true)).toBe(true);
    expect(startingNegative(false)).toBe(false);
  });

  describe('readTypedSign', () => {
    it('reads a minus on a balance as overdrawn, and takes it off the figure', () => {
      expect(readTypedSign('-50', false)).toEqual({ figure: '50', negative: true });
    });

    it('reads a minus on what is owed as in credit', () => {
      expect(readTypedSign('-12.50', true)).toEqual({ figure: '12.50', negative: false });
    });

    it('reads a plus as the label’s own side', () => {
      expect(readTypedSign('+12', true)).toEqual({ figure: '12', negative: true });
      expect(readTypedSign('+12', false)).toEqual({ figure: '12', negative: false });
    });

    it('leaves a figure with no sign alone', () => {
      expect(readTypedSign('523.10', true)).toEqual({ figure: '523.10', negative: null });
      expect(readTypedSign('5-2', false)).toEqual({ figure: '5-2', negative: null });
    });
  });

  describe('card figures from the server', () => {
    it('reads a negative card balance as owed and zero as nothing owed', () => {
      expect(cardFigure('-500.0000')).toEqual({ owed: true, figure: '500.0000' });
      expect(cardFigure('0.0000')).toEqual({ owed: true, figure: '0.0000' });
      expect(cardFigure('20.0000')).toEqual({ owed: false, figure: '20.0000' });
    });

    it('reads a negative correction as more owed', () => {
      expect(cardCorrection('-23.1000')).toEqual({ moreOwed: true, figure: '23.1000' });
      expect(cardCorrection('5.0000')).toEqual({ moreOwed: false, figure: '5.0000' });
    });
  });
});
