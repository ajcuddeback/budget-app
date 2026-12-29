import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'harness.dart';

/// The card of asset [id] (`ast-0001`) on the Things you own screen (#180).
Finder assetCard(String id) => find.byKey(ValueKey('asset-$id'), skipOffstage: false);

/// What [card] says, [text] exactly, anywhere in it.
Finder inCard(Finder card, String text) =>
    find.descendant(of: card, matching: find.text(text, skipOffstage: false));

/// Opens an asset's own page from its card's name: a metal's Buy and sell, an investment's
/// Holdings, anything else's values.
Future<void> openAsset(WidgetTester tester, String name) => tapVisible(
  tester,
  find
      .descendant(
        of: find.byType(Card, skipOffstage: false),
        matching: find.text(name, skipOffstage: false),
      )
      .first,
);

/// The old tab labels, for the tests that opened a kind's tab first: the kind each named.
const Map<String, String> kindOfTab = {
  'Property': 'PROPERTY',
  'Vehicles': 'VEHICLE',
  'Metals': 'PRECIOUS_METAL',
  'Investments': 'INVESTMENT',
  'Other': 'OTHER',
};

/// Opens the first card of [kind] (`VEHICLE`, or an old tab label) by its name.
Future<void> openKind(WidgetTester tester, String kind) {
  final wire = kindOfTab[kind] ?? kind;
  return tapVisible(
    tester,
    find
        .byWidgetPredicate(
          (w) =>
              w.key is ValueKey<String> &&
              (w.key! as ValueKey<String>).value.startsWith('open-$wire-'),
          skipOffstage: false,
        )
        .first,
  );
}
