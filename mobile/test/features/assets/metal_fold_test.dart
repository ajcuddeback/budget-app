import 'dart:io';
import 'dart:ui' show Tristate;

import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/features/assets/data/metal_fold.dart';
import 'package:budget_owl/features/assets/presentation/assets_screen.dart';
import 'package:budget_owl/features/assets/presentation/metal_history_card.dart';
import 'package:budget_owl/shared/widgets/months_line_chart.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../../support/fixture_server.dart';
import '../../support/harness.dart';
import '../../support/many_metals.dart';
import '../../support/metal_fold_steps.dart';
import '../../support/metal_history_shape.dart';

/// Precious metals on the Assets screen (#100): Metals over time first, one folded row per metal,
/// the open state kept on the phone, and a colour for each metal.
void main() {
  Future<TestPhone> open(
    WidgetTester tester, {
    Directory? support,
    String who = 'owner',
    String state = 'plans',
  }) async {
    final server = FixtureServer.load('assets', state: state)
      ..metalHistory = metalHistoryShape()
      ..transform = manyMetals();
    final phone = TestPhone(server: server, supportDirectory: support)..signedIn(who);
    await pumpApp(tester, phone);
    await tapVisible(tester, find.text('More'));
    await tapVisible(tester, find.text('Things you own').last);
    return phone;
  }

  Finder holding(String name) => find.text(name, skipOffstage: false);

  testWidgets('puts Metals over time before the holdings, and every metal folded', (tester) async {
    await open(tester);

    final chart = tester.getTopLeft(find.byType(MetalHistoryCard, skipOffstage: false)).dy;
    final preciousMetals = tester.getTopLeft(find.text('Precious metals', skipOffstage: false)).dy;
    expect(chart, lessThan(preciousMetals));
    // Folded: no holding is built, only the four rows.
    expect(holding('Gold bars'), findsNothing);
    expect(holding('Silver round 1'), findsNothing);
    for (final metal in ['GOLD', 'SILVER', 'PLATINUM', 'PALLADIUM']) {
      expect(metalRow(metal), findsOneWidget, reason: metal);
    }
    // Name, count and total on each row.
    expect(find.text('3 holdings', skipOffstage: false), findsOneWidget);
    expect(find.text('14 holdings', skipOffstage: false), findsOneWidget);
    expect(find.text('1 holding', skipOffstage: false), findsOneWidget);
    expect(find.text('2 holdings', skipOffstage: false), findsOneWidget);
    expect(find.text(r'$7,512.08', skipOffstage: false), findsOneWidget);
  });

  testWidgets('keeps no card for a household that holds no metal', (tester) async {
    await open(tester, state: 'empty');

    expect(find.byType(MetalHistoryCard, skipOffstage: false), findsNothing);
    expect(find.text('Precious metals', skipOffstage: false), findsNothing);
  });

  testWidgets('opens and folds a metal, and says which in its semantics', (tester) async {
    final handle = tester.ensureSemantics();
    await open(tester);

    var node = tester.getSemantics(metalRow('SILVER').first);
    expect(node.label, startsWith('Show Silver, 14 holdings, '));
    expect(node.getSemanticsData().flagsCollection.isButton, isTrue);
    expect(node.getSemanticsData().flagsCollection.isExpanded, Tristate.isFalse);

    await toggleMetal(tester, 'SILVER');

    expect(holding('Silver round 1'), findsOneWidget);
    expect(holding('Silver round 14'), findsOneWidget);
    // Only the opened metal opened.
    expect(holding('Gold bars'), findsNothing);
    node = tester.getSemantics(metalRow('SILVER').first);
    expect(node.label, startsWith('Hide Silver, 14 holdings, '));
    expect(node.getSemanticsData().flagsCollection.isButton, isTrue);
    expect(node.getSemanticsData().flagsCollection.isExpanded, Tristate.isTrue);

    await toggleMetal(tester, 'SILVER');
    expect(holding('Silver round 1'), findsNothing);
    handle.dispose();
  });

  testWidgets('gives every row a tap target of at least 48 dp, at any text size', (tester) async {
    await open(tester);

    for (final metal in ['GOLD', 'SILVER', 'PLATINUM', 'PALLADIUM']) {
      await revealIn(tester, metalRow(metal).first);
      final size = tester.getSize(metalRow(metal).first);
      expect(size.height, greaterThanOrEqualTo(48), reason: metal);
    }
  });

  testWidgets('remembers what was opened across a restart, on this phone only', (tester) async {
    final first = await open(tester);
    await toggleMetal(tester, 'GOLD');
    await toggleMetal(tester, 'PALLADIUM');

    final stored = File('${first.supportDirectory.path}/${MetalFoldNotifier.fileName}');
    expect(stored.readAsStringSync(), 'GOLD,PALLADIUM');

    // A new launch on the same phone: same support directory, a fresh app.
    await tester.pumpWidget(const SizedBox());
    await open(tester, support: first.supportDirectory);

    // The file is read after the screen is first drawn.
    await settleUntil(
      tester,
      () => holding('Gold bars').evaluate().isNotEmpty,
      what: 'the remembered metals open',
    );
    expect(holding('Gold bars'), findsOneWidget);
    expect(holding('Palladium bar'), findsOneWidget);
    expect(holding('Silver round 1'), findsNothing);
  });

  testWidgets('fails safe: an unreadable or unwritable store leaves every metal folded', (
    tester,
  ) async {
    // A directory where the file should be: reading it throws, and so does writing to it.
    final support = Directory.systemTemp.createTempSync('budget-owl-fold');
    Directory('${support.path}/${MetalFoldNotifier.fileName}').createSync();
    await open(tester, support: support);

    expect(holding('Gold bars'), findsNothing);
    expect(find.text('Try again', skipOffstage: false), findsNothing);
    await toggleMetal(tester, 'GOLD');
    // The choice holds for this run, though it could not be kept.
    expect(holding('Gold bars'), findsOneWidget);
  });

  test('reads a stored list leniently', () {
    expect(MetalFoldNotifier.parse('GOLD, SILVER,,x y,<b>'), {'GOLD', 'SILVER'});
    expect(MetalFoldNotifier.parse(null), isEmpty);
  });

  testWidgets('keeps the write controls from a viewer inside the rows', (tester) async {
    await open(tester, state: 'viewer', who: 'viewer');
    await toggleMetal(tester, 'GOLD');

    expect(holding('Gold bars'), findsOneWidget);
    expect(find.bySemanticsLabel('Edit Gold bars'), findsNothing);
    expect(find.text('Add an asset', skipOffstage: false), findsNothing);
  });

  testWidgets('draws each metal in its token colour, with the same swatch on its heading', (
    tester,
  ) async {
    await open(tester);
    await revealIn(tester, find.text('Metals over time'));

    final colors = tester.element(find.byType(MetalHistoryCard)).colors;
    final charts = tester.widgetList<MonthsLineChart>(
      find.byType(MonthsLineChart, skipOffstage: false),
    );
    expect(
      {for (final c in charts) c.series.single.id: c.series.single.color},
      {'GOLD': colors.metalGold, 'SILVER': colors.metalSilver},
    );
    // The metals' colours are four different ones.
    expect({
      colors.metalGold,
      colors.metalSilver,
      colors.metalPlatinum,
      colors.metalPalladium,
    }, hasLength(4));
    Color swatch(String metal, {required Finder within}) {
      final box = tester.widget<DecoratedBox>(
        find.descendant(
          of: within,
          matching: find.byKey(ValueKey('swatch-$metal'), skipOffstage: false),
        ),
      );
      return (box.decoration as BoxDecoration).color!;
    }

    final card = find.byType(MetalHistoryCard, skipOffstage: false);
    expect(swatch('GOLD', within: card), colors.metalGold);
    expect(swatch('SILVER', within: card), colors.metalSilver);
    // And the rows carry the same four.
    final screen = find.byType(AssetsScreen, skipOffstage: false);
    expect(swatch('PLATINUM', within: screen), colors.metalPlatinum);
    expect(swatch('PALLADIUM', within: screen), colors.metalPalladium);
  });

  testWidgets('leaves a chart with no colour as it was', (tester) async {
    const series = ChartSeries(id: 'a', name: 'A', said: 'A', points: [], compared: false);

    expect(series.color, isNull);
  });
}
