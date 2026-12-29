import 'package:budget_owl/shared/payee_look.dart';
import 'package:budget_owl/shared/widgets/bo_icons.g.dart';
import 'package:flutter_test/flutter_test.dart';

// The same vectors are asserted on the web (frontend/src/app/shared/payee-look.spec.ts), so a payee
// gets the same colour and icon on both. Change them together. The web's NFC case has no twin here:
// Dart cannot normalise (payee_look.dart says why that is safe).
void main() {
  group('monogramPair (design/README.md, Monograms)', () {
    for (final (name, pair) in const [
      ('Greenfield Market', 6),
      ('Lantern Cafe', 8),
      ('CORNER BAKERY 0441', 7),
      ('Corner Bakery', 4),
      ('Northpeak Mobile', 7),
      ('Zoë’s Café', 2),
      ('', 1),
    ]) {
      test('"$name" is pair $pair', () => expect(monogramPair(name), pair));
    }

    test('ignores case and the spaces around the name', () {
      expect(monogramPair('  greenfield MARKET '), monogramPair('Greenfield Market'));
    });

    test('hashes by code point, so a letter outside the BMP counts once', () {
      expect(monogramPair('𝒜'), 0x1d49c % 8 + 1);
    });
  });

  group('initials', () {
    for (final (name, letters) in const [
      ('Greenfield Market', 'GM'),
      ('CORNER BAKERY 0441', 'CB'),
      ('Metro Power', 'MP'),
      ('Zoë’s Café', 'ZS'),
      ('rent', 'RE'),
      ('O’Brien-Smith & Co', 'OB'),
      ('7-Eleven', '7E'),
      ('  ', '?'),
      ('', '?'),
      ('— · —', '?'),
    ]) {
      test('"$name" → "$letters"', () => expect(initials(name), letters));
    }
  });

  group('categoryLook', () {
    for (final (name, icon, pair) in const [
      ('Groceries', BoIcons.cart, 1),
      ('Eating Out', BoIcons.fork, 2),
      ('Transport', BoIcons.bus, 3),
      ('Fuel', BoIcons.fuel, 7),
      ('Car insurance', BoIcons.car, 3),
      ('Utilities', BoIcons.bolt, 5),
      ('Rent', BoIcons.house, 4),
      ('Phone', BoIcons.phone, 8),
      ('Home insurance', BoIcons.house, 4),
      ('Insurance', BoIcons.shield, 3),
      ('Streaming', BoIcons.play, 8),
      ('Vet', BoIcons.paw, 7),
      ('Gifts', BoIcons.gift, 7),
      ('Travel', BoIcons.globe, 3),
      ('Savings', BoIcons.piggy, 6),
      ('Salary', BoIcons.briefcase, 6),
      ('Council tax', BoIcons.receipt, 4),
      ('Pharmacy', BoIcons.heart, 7),
      ('Cleaner', BoIcons.sparkle, 6),
      ('COFFEE', BoIcons.fork, 2),
    ]) {
      test('"$name" → ${icon.name} on pair $pair', () {
        expect(categoryLook(name), (icon: icon, pair: pair));
      });
    }

    test('matches whole words only', () {
      expect(categoryLook('Cardiology'), isNull);
      expect(categoryLook('Taxi'), isNull);
      expect(categoryLook('Payments'), isNull);
    });

    test('matches a two-word keyword only as those two words', () {
      expect(categoryLook('Food shop'), (icon: BoIcons.cart, pair: 1));
      expect(categoryLook('Food'), isNull);
      expect(categoryLook('Out eating'), isNull);
    });

    test('falls back to the parent, and to nothing', () {
      expect(categoryLook('Lunches', 'Eating out'), (icon: BoIcons.fork, pair: 2));
      expect(categoryLook('Wedding', 'Adhoc'), isNull);
      expect(categoryLook(null), isNull);
    });

    test('prefers the category over its parent', () {
      expect(categoryLook('Fuel', 'Car'), (icon: BoIcons.fuel, pair: 7));
    });
  });
}
