import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/harness.dart';
import '../plans_harness.dart';

/// Assets through the widget tree, against `assets.generated.json`.
void main() {
  testWidgets('a metal holding sits under its metal, with that metal\'s total', (tester) async {
    await Plans.open(
      tester,
      file: 'assets',
      on: (p) async {
        await p.tap('More');
        await p.tap('Assets');
      },
    );

    // The household holds gold only: one heading, the holding's value as its total, no others.
    final heading = find.byWidgetPredicate(
      (w) => w is Semantics && w.properties.header == true && _hasText(w, 'Gold'),
    );
    expect(heading, findsOneWidget);
    expect(
      find.descendant(of: heading, matching: find.text('\$5,511.58', skipOffstage: false)),
      findsOneWidget,
    );
    for (final metal in ['Silver', 'Platinum', 'Palladium']) {
      expect(find.text(metal, skipOffstage: false), findsNothing, reason: metal);
    }
    // Other kinds are not split.
    expect(find.text('Vehicles', skipOffstage: false), findsOneWidget);
  });
}

bool _hasText(Semantics w, String text) => find
    .descendant(of: find.byWidget(w), matching: find.text(text, skipOffstage: false))
    .evaluate()
    .isNotEmpty;
