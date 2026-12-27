import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/asset_values_shape.dart';
import '../../support/harness.dart';
import '../../support/home_index_shape.dart';
import '../../support/metal_fold_steps.dart';
import '../../support/vehicle_shape.dart';
import '../plans_harness.dart';

/// Assets through the widget tree, against `assets.generated.json`.
void main() {
  testWidgets("a metal holding sits under its metal, with that metal's total", (tester) async {
    await Plans.open(
      tester,
      file: 'assets',
      on: (p) async {
        await p.tap('More');
        await p.tap('Things you own');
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

  group('a way in to an estimate (#173)', () {
    const carPrompt = 'Estimate its value from what you paid';
    const homePrompt = 'Follow house prices in your area';

    Future<Plans> cars(WidgetTester tester, {String who = 'owner', bool estimated = false}) {
      final fake = VehicleFake(
        estimated: estimated,
        values: ValuesFake(canWrite: who != 'viewer'),
      );
      return Plans.open(
        tester,
        file: 'assets',
        who: who,
        state: who == 'viewer' ? 'viewer' : 'plans',
        prepare: fake.installOn,
        on: (p) async {
          await p.tap('More');
          await p.tap('Things you own');
          await tapVisible(tester, find.widgetWithText(Tab, 'Vehicles'));
        },
      );
    }

    Future<Plans> homes(WidgetTester tester, {String who = 'owner', bool indexOn = true}) =>
        Plans.open(
          tester,
          file: 'assets',
          who: who,
          state: who == 'viewer' ? 'viewer' : 'plans',
          prepare: (server) => server
            ..transform = withHome(following: false)
            ..intercept = (method, uri, body) =>
                (indexOn ? houseIndex(method, uri, body) : null) ??
                ValuesFake(unsupported: true).answer(method, uri, body),
          on: (p) async {
            await p.tap('More');
            await p.tap('Things you own');
            await tapVisible(tester, find.widgetWithText(Tab, 'Property'));
          },
        );

    testWidgets('a car with no estimate offers one, opening its details with the box ticked', (
      tester,
    ) async {
      await cars(tester);

      await tapVisible(tester, find.widgetWithText(TextButton, carPrompt));

      final box = find.widgetWithText(CheckboxListTile, 'Estimate its value for me');
      await revealIn(tester, box);
      expect(tester.widget<CheckboxListTile>(box).value, isTrue);
    });

    testWidgets('a car already estimated, or a viewer, is offered nothing', (tester) async {
      await cars(tester, estimated: true);
      expect(find.text(carPrompt, skipOffstage: false), findsNothing);

      await cars(tester, who: 'viewer');
      expect(find.text(carPrompt, skipOffstage: false), findsNothing);
    });

    testWidgets('Edit on a car reaches its details', (tester) async {
      await cars(tester);

      await tapVisible(tester, find.bySemanticsLabel(RegExp('^Edit ')).first);
      final link = find.widgetWithText(TextButton, 'Edit car details: VIN, price paid, estimate');
      await revealIn(tester, link);
      await tapVisible(tester, link);

      expect(find.widgetWithText(TextFormField, 'VIN'), findsOneWidget);
    });

    testWidgets(
      'a home offers house prices, opening its form ticked and saying no address is sent',
      (tester) async {
        await homes(tester);

        await tapVisible(tester, find.widgetWithText(TextButton, homePrompt));

        final box = find.widgetWithText(CheckboxListTile, homePrompt);
        await revealIn(tester, box);
        expect(tester.widget<CheckboxListTile>(box).value, isTrue);
        await revealIn(
          tester,
          find.text('Uses your state or city’s prices. Your address isn’t needed or sent.'),
        );
      },
    );

    testWidgets('a home is offered nothing while the index is off, or to a viewer', (tester) async {
      await homes(tester, indexOn: false);
      expect(find.text(homePrompt, skipOffstage: false), findsNothing);

      await homes(tester, who: 'viewer');
      expect(find.text(homePrompt, skipOffstage: false), findsNothing);
    });
  });
}
