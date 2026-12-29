import 'package:budget_owl/features/assets/presentation/assets_screen.dart';
import 'package:budget_owl/features/assets/presentation/holding_route.dart';
import 'package:budget_owl/features/assets/presentation/metal_history_card.dart';
import 'package:budget_owl/shared/widgets/hero_card.dart';
import 'package:budget_owl/shared/widgets/mascot_note.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/asset_card_steps.dart';
import '../../support/asset_values_shape.dart';
import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/home_index_shape.dart';
import '../../support/vehicle_shape.dart';
import '../plans_harness.dart';

/// Things you own through the widget tree, against `assets.generated.json` (#180).
void main() {
  Future<Plans> open(
    WidgetTester tester, {
    String who = 'owner',
    String? state,
    void Function(FixtureServer server)? prepare,
  }) => Plans.open(
    tester,
    file: 'assets',
    who: who,
    state: state ?? (who == 'viewer' ? 'viewer' : 'plans'),
    prepare: prepare,
    on: (p) async {
      await p.tap('More');
      await p.tap('Things you own');
    },
  );

  final car = assetCard('ast-0001');
  final gold = assetCard('ast-0002');
  final guitar = assetCard('ast-0003');

  testWidgets('says what it is all worth, the server figure, and groups each thing in order', (
    tester,
  ) async {
    final p = await open(tester);

    expect(find.text(r'Worth $26,211.58 today. It counts toward your net worth.'), findsOneWidget);
    expect(find.widgetWithText(FilledButton, 'Add something'), findsOneWidget);
    // One group per kind (0.9.1), only the groups with something in.
    final titles = [
      for (final t in ['Homes', 'Vehicles', 'Precious metals', 'Investments', 'Everything else'])
        if (find.text(t, skipOffstage: false).evaluate().isNotEmpty) t,
    ];
    expect(titles, ['Vehicles', 'Precious metals', 'Everything else']);
    double top(Finder f) => tester.getTopLeft(f).dy;
    expect(top(car), lessThan(top(gold)));
    expect(top(gold), lessThan(top(guitar)));
    // No hero here: that is Net worth's.
    expect(find.byType(HeroCard), findsNothing);
    expect(p.server.misses, isEmpty);
  });

  testWidgets('puts Value over time, By type and the metals first, then the groups (0.9.1)', (
    tester,
  ) async {
    await open(tester);

    double top(Finder f) => tester.getTopLeft(f).dy;
    final overview = find.byKey(const ValueKey('assets-overview'), skipOffstage: false);
    final metals = find.byKey(const ValueKey('group-metals'), skipOffstage: false);
    expect(overview, findsOneWidget);
    expect(find.byKey(const ValueKey('assets-by-type'), skipOffstage: false), findsOneWidget);
    expect(top(overview), lessThan(top(find.byKey(const ValueKey('group-vehicles')))));
    expect(top(find.byType(MetalHistoryCard, skipOffstage: false)), lessThan(top(metals)));
    // A chip per group held, each a way straight to it.
    for (final id in ['vehicles', 'metals', 'other']) {
      expect(find.byKey(ValueKey('jump-$id'), skipOffstage: false), findsOneWidget);
    }
    // Each group's heading says how many and the server's subtotal.
    expect(
      find.descendant(of: metals, matching: find.text(r'$5,511.58'), skipOffstage: false),
      findsOneWidget,
    );
  });

  testWidgets('a group of more than four starts folded; its heading or chip unfolds it', (
    tester,
  ) async {
    await open(
      tester,
      prepare: (server) => server.transform = (path, body) {
        if (path != '/api/assets' || body is! Map<String, Object?>) return null;
        final content = body['content'];
        if (content is! List<Object?>) return null;
        final gold = content.whereType<Map<String, Object?>>().firstWhere(
          (a) => a['id'] == 'ast-0002',
        );
        return {
          ...body,
          'content': [
            ...content,
            for (var i = 0; i < 5; i++) {...gold, 'id': 'ast-x$i', 'name': 'Coin $i'},
          ],
        };
      },
    );

    expect(find.byKey(const ValueKey('asset-ast-x0'), skipOffstage: false), findsNothing);
    expect(find.byKey(const ValueKey('asset-ast-0001'), skipOffstage: false), findsOneWidget);
    await tapVisible(tester, find.byKey(const ValueKey('jump-metals')));
    expect(find.byKey(const ValueKey('asset-ast-x0'), skipOffstage: false), findsOneWidget);
    await tapVisible(tester, find.byKey(const ValueKey('group-metals')));
    expect(find.byKey(const ValueKey('asset-ast-x0'), skipOffstage: false), findsNothing);
  });

  testWidgets('each card says what it is, where its value came from in words, and its value', (
    tester,
  ) async {
    await open(tester);

    expect(inCard(car, 'Subaru Outback'), findsOneWidget);
    expect(inCard(car, 'Vehicle · tied to the Car loan'), findsOneWidget);
    expect(inCard(car, 'Your value · Aug 15'), findsOneWidget);
    expect(inCard(car, r'$16,500.00'), findsOneWidget);

    expect(inCard(gold, '79.88 g of gold'), findsOneWidget);
    // The time as the locale writes it (a narrow space before AM, in today's CLDR).
    expect(
      find.descendant(of: gold, matching: find.textContaining(RegExp(r'^Live price · 9:12\sAM$'))),
      findsOneWidget,
    );
    expect(inCard(gold, r'$5,511.58'), findsOneWidget);

    expect(inCard(guitar, 'Other'), findsOneWidget);
    expect(inCard(guitar, 'Your value · Jul 12'), findsOneWidget);
    // None of them is an estimate, so no chip says so. (Home, kept alive behind this tab, has
    // chips of its own.)
    expect(
      find.descendant(of: find.byType(AssetsScreen), matching: find.byType(StatusChip)),
      findsNothing,
    );
  });

  testWidgets('a card securing a debt says what is still owed and what is yours outright', (
    tester,
  ) async {
    await open(tester);

    expect(inCard(car, 'Car loan still owed'), findsOneWidget);
    expect(
      find.descendant(of: car, matching: find.textContaining(r'$10,650.00', skipOffstage: false)),
      findsOneWidget,
    );
    expect(inCard(car, 'Yours outright'), findsOneWidget);
    expect(inCard(car, r'$5,850.00'), findsOneWidget);
    expect(inCard(guitar, 'Yours outright'), findsNothing);
  });

  testWidgets('a writer has each card’s actions; a metal is sold from its own page', (
    tester,
  ) async {
    await open(tester);

    Finder action(Finder card, String label) =>
        find.descendant(of: card, matching: find.text(label, skipOffstage: false));
    for (final card in [car, gold, guitar]) {
      expect(action(card, 'Update the value'), findsOneWidget);
      expect(action(card, 'Delete'), findsOneWidget);
    }
    expect(action(car, 'Estimate the value'), findsOneWidget);
    expect(action(guitar, 'Estimate the value'), findsNothing);
    expect(action(gold, 'I sold it'), findsOneWidget);

    await tapVisible(tester, action(gold, 'I sold it'));
    expect(find.text('Gold sovereigns', skipOffstage: false), findsWidgets);
  });

  testWidgets('the name opens the thing’s own page', (tester) async {
    await open(tester);

    await openAsset(tester, 'Gold sovereigns');
    expect(find.byType(HoldingRoute), findsOneWidget);
  });

  testWidgets('a VIEWER reads every card and has no control', (tester) async {
    final p = await open(tester, who: 'viewer');

    expect(inCard(car, 'Your value · Aug 15'), findsOneWidget);
    expect(inCard(car, 'Yours outright'), findsOneWidget);
    for (final label in [
      'Add something',
      'Update the value',
      'Estimate the value',
      'Follow house prices',
      'I sold it',
      'Delete',
    ]) {
      expect(find.text(label, skipOffstage: false), findsNothing, reason: label);
    }
    expect(p.server.authorizations.last, 'Bearer fixture-token-viewer');
    expect(p.server.served.where((s) => !s.startsWith('GET ')), isEmpty);
  });

  testWidgets('a card in another currency says it is not added in', (tester) async {
    await open(tester, prepare: ValuesFake(euroVilla: true).installOn);

    final villa = assetCard('ast-0103');
    expect(inCard(villa, 'In EUR: shown here, not added to your net worth.'), findsOneWidget);
    expect(inCard(car, 'In EUR: shown here, not added to your net worth.'), findsNothing);
  });

  testWidgets('with nothing owned, the mascot says so once, with Add something', (tester) async {
    await open(tester, state: 'empty');

    expect(find.byType(MascotNote), findsOneWidget);
    expect(find.text('Nothing here yet'), findsOneWidget);
    expect(find.text("A home, a car, gold or anything you'd sell."), findsOneWidget);
    expect(
      find.descendant(of: find.byType(MascotNote), matching: find.text('Add something')),
      findsOneWidget,
    );
  });

  group('a way in to an estimate (#173)', () {
    Future<Plans> cars(WidgetTester tester, {String who = 'owner'}) {
      final fake = VehicleFake(values: ValuesFake(canWrite: who != 'viewer'));
      return open(tester, who: who, prepare: fake.installOn);
    }

    Future<Plans> homes(WidgetTester tester, {String who = 'owner', bool indexOn = true}) => open(
      tester,
      who: who,
      prepare: (server) => server
        ..transform = withHome(following: false)
        ..intercept = (method, uri, body) =>
            (indexOn ? houseIndex(method, uri, body) : null) ??
            ValuesFake(unsupported: true).answer(method, uri, body),
    );

    testWidgets('Estimate the value opens a car’s details with the box ticked', (tester) async {
      await cars(tester);

      await tapVisible(tester, find.bySemanticsLabel('Estimate the value, Subaru Outback'));

      final box = find.widgetWithText(CheckboxListTile, 'Estimate its value for me');
      await revealIn(tester, box);
      expect(tester.widget<CheckboxListTile>(box).value, isTrue);
    });

    testWidgets('Update the value on a car reaches its details', (tester) async {
      await cars(tester);

      await tapVisible(tester, find.bySemanticsLabel('Update the value, Subaru Outback'));
      final link = find.widgetWithText(TextButton, 'Edit car details: VIN, price paid, estimate');
      await revealIn(tester, link);
      await tapVisible(tester, link);

      expect(find.widgetWithText(TextFormField, 'VIN'), findsOneWidget);
    });

    testWidgets('Follow house prices opens a home’s form ticked, saying what it sends', (
      tester,
    ) async {
      await homes(tester);

      await tapVisible(tester, find.textContaining('Follow house prices').first);

      final box = find.widgetWithText(CheckboxListTile, 'Follow house prices in your area');
      await revealIn(tester, box);
      expect(tester.widget<CheckboxListTile>(box).value, isTrue);
      // Word for word, as on the web.
      await revealIn(
        tester,
        find.text('Downloads a public price index. Sends nothing about your home.'),
      );
    });

    testWidgets('a home is offered nothing while the index is off, or to a viewer', (tester) async {
      await homes(tester, indexOn: false);
      expect(find.text('Follow house prices', skipOffstage: false), findsNothing);

      await homes(tester, who: 'viewer');
      expect(find.text('Follow house prices', skipOffstage: false), findsNothing);
    });
  });
}
