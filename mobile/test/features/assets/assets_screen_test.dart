import 'package:flutter_test/flutter_test.dart';

import '../../support/metal_fold_steps.dart';
import '../plans_harness.dart';

/// Assets through the widget tree, against `assets.generated.json`.
void main() {
  testWidgets("a metal holding sits under its metal, with that metal's total", (tester) async {
    await Plans.open(
      tester,
      file: 'assets',
      on: (p) async {
        await p.tap('More');
        await p.tap('Assets');
      },
    );

    // The household holds gold only: one row, the holding's value as its total, no others. The
    // row is folded, so the holding is not built until it is opened (#100).
    expect(metalRow('GOLD'), findsOneWidget);
    expect(
      find.descendant(of: metalRow('GOLD'), matching: find.text(r'$5,511.58', skipOffstage: false)),
      findsOneWidget,
    );
    expect(
      find.descendant(of: metalRow('GOLD'), matching: find.text('1 holding', skipOffstage: false)),
      findsOneWidget,
    );
    expect(find.text('Gold sovereigns', skipOffstage: false), findsNothing);
    for (final metal in ['Silver', 'Platinum', 'Palladium']) {
      expect(find.text(metal, skipOffstage: false), findsNothing, reason: metal);
    }
    await toggleMetal(tester, 'GOLD');
    expect(find.text('Gold sovereigns', skipOffstage: false), findsOneWidget);
    // Other kinds are not split.
    expect(find.text('Vehicles', skipOffstage: false), findsOneWidget);
  });
}
