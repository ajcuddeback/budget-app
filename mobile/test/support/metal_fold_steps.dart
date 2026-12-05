import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'harness.dart';

/// The disclosure row of [metal] (`GOLD`) on the Assets screen (#100).
Finder metalRow(String metal) => find.ancestor(
  of: find.byKey(ValueKey('swatch-$metal'), skipOffstage: false),
  matching: find.byType(InkWell, skipOffstage: false),
);

/// Opens or folds [metal]'s holdings, scrolling to its row first.
Future<void> toggleMetal(WidgetTester tester, String metal) =>
    tapVisible(tester, metalRow(metal).first);
