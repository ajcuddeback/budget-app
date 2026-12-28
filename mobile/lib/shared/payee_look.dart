import 'package:budget_owl/shared/widgets/bo_icons.g.dart';

/// How a payee or category looks in a list: its monogram pair, its initials and its category icon
/// (design/README.md, "Monograms" and "Category icons"). The web carries the same rules in
/// `frontend/src/app/shared/payee-look.ts`, and both test the same vectors, so a payee looks the
/// same on both.
///
/// The one difference: Dart has no Unicode normalisation, so the key is not put through NFC here.
/// Bank sync and import store names in NFC already, and keyboards type composed letters, so the
/// two agree for every name either produces.

/// One of the eight monogram pairs, 1 to 8: `(h mod 8) + 1`, where `h` hashes the trimmed,
/// lower-cased name by code point.
int monogramPair(String name) {
  var h = 0;
  for (final c in name.trim().toLowerCase().runes) {
    h = (h * 31 + c) & 0xFFFFFFFF;
  }
  return h % 8 + 1;
}

final RegExp _separators = RegExp(r'[^\p{L}\p{N}]+', unicode: true);

/// The first code point of the first two words, or the first two of one word; `?` when empty.
String initials(String name) {
  final words = name.split(_separators).where((w) => w.isNotEmpty).toList();
  if (words.isEmpty) return '?';
  final picked = words.length == 1
      ? words.first.runes.take(2)
      : words.take(2).map((w) => w.runes.first);
  return String.fromCharCodes(picked).toUpperCase();
}

/// A category's icon and the monogram pair it sits on.
typedef CategoryLook = ({BoIcons icon, int pair});

const List<(List<String>, BoIcons, int)> _table = [
  (['grocer', 'grocery', 'groceries', 'food shop', 'supermarket'], BoIcons.cart, 1),
  (['eating out', 'restaurant', 'takeaway', 'dining', 'coffee', 'cafe'], BoIcons.fork, 2),
  (['transport', 'transit', 'bus', 'train', 'parking'], BoIcons.bus, 3),
  (['fuel', 'gas', 'petrol', 'charging'], BoIcons.fuel, 7),
  (['car', 'vehicle', 'auto'], BoIcons.car, 3),
  (['utilities', 'electric', 'power', 'water', 'energy'], BoIcons.bolt, 5),
  (['rent', 'mortgage', 'housing', 'home'], BoIcons.house, 4),
  (['phone', 'mobile', 'internet', 'broadband'], BoIcons.phone, 8),
  (['insurance'], BoIcons.shield, 3),
  (['streaming', 'subscriptions', 'entertainment'], BoIcons.play, 8),
  (['pets', 'vet'], BoIcons.paw, 7),
  (['gifts', 'gift'], BoIcons.gift, 7),
  (['travel', 'holiday', 'vacation'], BoIcons.globe, 3),
  (['savings', 'saving'], BoIcons.piggy, 6),
  (['salary', 'wages', 'pay', 'income'], BoIcons.briefcase, 6),
  (['tax', 'taxes', 'bills'], BoIcons.receipt, 4),
  (['health', 'medical', 'pharmacy'], BoIcons.heart, 7),
  (['cleaning', 'cleaner', 'household'], BoIcons.sparkle, 6),
];

/// The icon for a category, by whole-word keyword on its name and then its parent's; null for none.
CategoryLook? categoryLook(String? name, [String? parentName]) {
  for (final candidate in [name, parentName]) {
    if (candidate == null || candidate.isEmpty) continue;
    final spaced = ' ${candidate.toLowerCase().split(_separators).join(' ')} ';
    for (final (keywords, icon, pair) in _table) {
      if (keywords.any((k) => spaced.contains(' $k '))) return (icon: icon, pair: pair);
    }
  }
  return null;
}
