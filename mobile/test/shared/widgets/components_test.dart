import 'dart:io';
import 'dart:ui' show Tristate;

import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/hero_card.dart';
import 'package:budget_owl/shared/widgets/inbox.dart';
import 'package:budget_owl/shared/widgets/jar.dart';
import 'package:budget_owl/shared/widgets/mascot_note.dart';
import 'package:budget_owl/shared/widgets/month_picker.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/place_tabs.dart';
import 'package:budget_owl/shared/widgets/sheet.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import 'component_harness.dart';

/// The shared widgets each screen is built from (docs/plans/redesign-a.md, the twin-component
/// table): what each draws for its inputs, what a screen reader is told, and that motion stops
/// when the platform asks. The goldens (test/goldens/components_golden_test.dart) show the look.
void main() {
  const light = lightColors;

  Color? groundOf(WidgetTester tester, Finder within) {
    final box = tester.widget<DecoratedBox>(
      find.descendant(of: within, matching: find.byType(DecoratedBox)).first,
    );
    return (box.decoration as BoxDecoration).color;
  }

  group('BoIcon', () {
    testWidgets('draws the bundled design file, hidden from a screen reader', (tester) async {
      final handle = tester.ensureSemantics();
      await pumpComponent(tester, const BoIcon(BoIcons.cart, size: 24));
      final picture = tester.widget<SvgPicture>(find.byType(SvgPicture));

      expect((picture.bytesLoader as RoleSvgLoader).assetName, 'assets/icons/cart.svg');
      expect(tester.getSize(find.byType(SvgPicture)), const Size(24, 24));
      expect(find.bySemanticsLabel(RegExp('.')), findsNothing);
      handle.dispose();
    });

    testWidgets('keeps the wider mascot inside its square, as the web does', (tester) async {
      await pumpComponent(
        tester,
        const Row(
          mainAxisSize: MainAxisSize.min,
          children: [BoIcon(BoIcons.mascotCalm, size: SizeTokens.mascotSm)],
        ),
      );

      expect(
        tester.getSize(find.byType(BoIcon)),
        const Size(SizeTokens.mascotSm, SizeTokens.mascotSm),
      );
    });

    testWidgets('strokes in the colour given, else the ambient icon colour', (tester) async {
      await pumpComponent(
        tester,
        IconTheme(
          data: IconThemeData(color: light.brand),
          child: Column(
            children: [
              const BoIcon(BoIcons.cart),
              BoIcon(BoIcons.x, color: light.negative),
            ],
          ),
        ),
      );
      final loaders = tester
          .widgetList<SvgPicture>(find.byType(SvgPicture))
          .map((p) => p.bytesLoader as RoleSvgLoader);

      expect(loaders.map((l) => l.theme?.currentColor), [light.brand, light.negative]);
    });

    test("fills the mascot's four roles with the theme's colours before parsing", () {
      final roles = SvgRoles.of(darkColors);
      final svg = roles.fill(
        [
          '<path fill="var(--brand)"/>',
          '<path fill="var(--surface)" stroke="var(--accent)"/>',
          '<path fill="var(--ink)"/>',
        ].join(),
      );

      String hex(Color c) => '#${(c.toARGB32() & 0xFFFFFF).toRadixString(16).padLeft(6, '0')}';
      expect(
        svg,
        [
          '<path fill="${hex(darkColors.brand)}"/>',
          '<path fill="${hex(darkColors.surface)}" stroke="${hex(darkColors.accent)}"/>',
          '<path fill="${hex(darkColors.ink)}"/>',
        ].join(),
      );
      expect(svg, isNot(contains('var(')));
    });

    test('fills a role given with a fallback, and the roles the mascot adds', () {
      final roles = SvgRoles.of(darkColors);
      String hex(Color c) => '#${(c.toARGB32() & 0xFFFFFF).toRadixString(16).padLeft(6, '0')}';

      expect(
        roles.fill(
          [
            '<path fill="var(--brand,#56633f)" stroke="var(--on-brand, #fffcf7)"/>',
            '<path stroke="var(--line-strong,#8f8370)" fill="var(--ink-2,#5f5649)"/>',
          ].join(),
        ),
        [
          '<path fill="${hex(darkColors.brand)}" stroke="${hex(darkColors.onBrand)}"/>',
          '<path stroke="${hex(darkColors.lineStrong)}" fill="${hex(darkColors.ink2)}"/>',
        ].join(),
      );
      expect(
        roles.fill('<path fill="var(--nope,#123456)" stroke="var(--nope)"/>'),
        '<path fill="#123456" stroke="none"/>',
      );
    });

    test('every role a mascot file names is one the phone fills', () {
      final named = RegExp(r'var\(--([a-z0-9-]+)');
      final files = Directory('assets/mascot').listSync().whereType<File>().toList();

      expect(files, hasLength(4));
      for (final file in files) {
        for (final m in named.allMatches(file.readAsStringSync())) {
          expect(SvgRoles.names, contains(m[1]), reason: file.path);
        }
      }
    });

    test('keeps a light and a dark mascot apart in the picture cache', () {
      expect(SvgRoles.of(lightColors), SvgRoles.of(lightColors));
      expect(SvgRoles.of(lightColors), isNot(SvgRoles.of(darkColors)));
      expect(
        RoleSvgLoader('a', roles: SvgRoles.of(lightColors)),
        isNot(RoleSvgLoader('a', roles: SvgRoles.of(darkColors))),
      );
    });

    test('names a bundled file for every icon and mascot', () {
      expect(BoIcons.values, hasLength(76));
      expect(BoIcons.chevL.asset, 'assets/icons/chev-l.svg');
      expect(BoIcons.mascotCalm.asset, 'assets/mascot/mascot-calm.svg');
    });
  });

  group('PayeeAvatar', () {
    testWidgets("shows the name's initials on the name's pair", (tester) async {
      await pumpComponent(tester, const PayeeAvatar(name: 'Greenfield Market'));

      expect(find.text('GM'), findsOneWidget);
      expect(groundOf(tester, find.byType(PayeeAvatar)), light.mono6Bg);
      expect(tester.widget<Text>(find.text('GM')).style?.color, light.mono6Ink);
    });

    testWidgets("shows the category's icon on the category's pair", (tester) async {
      await pumpComponent(
        tester,
        const PayeeAvatar(name: 'Greenfield Market', category: 'Groceries'),
      );

      expect(find.text('GM'), findsNothing);
      expect(groundOf(tester, find.byType(PayeeAvatar)), light.mono1Bg);
      expect(tester.widget<BoIcon>(find.byType(BoIcon)).icon, BoIcons.cart);
    });

    testWidgets("falls back to the parent's icon, then to initials", (tester) async {
      await pumpComponent(
        tester,
        const Column(
          children: [
            PayeeAvatar(name: 'Lantern Cafe', category: 'Lunches', parentCategory: 'Eating Out'),
            PayeeAvatar(name: 'Lantern Cafe', category: 'Lunches', parentCategory: 'Adhoc'),
          ],
        ),
      );

      expect(tester.widget<BoIcon>(find.byType(BoIcon)).icon, BoIcons.fork);
      expect(find.text('LC'), findsOneWidget);
      expect(groundOf(tester, find.byType(PayeeAvatar).last), light.mono8Bg);
    });

    testWidgets('draws a fixed icon on the plain ground', (tester) async {
      await pumpComponent(
        tester,
        const PayeeAvatar(name: 'Moved', icon: BoIcons.repeat, category: 'Rent'),
      );

      expect(groundOf(tester, find.byType(PayeeAvatar)), light.surfaceSunk);
      expect(tester.widget<BoIcon>(find.byType(BoIcon)).icon, BoIcons.repeat);
    });

    testWidgets('badges a bank row with a link, a typed row with a pencil', (tester) async {
      await pumpComponent(
        tester,
        const Column(
          children: [
            PayeeAvatar(name: 'A'),
            PayeeAvatar(name: 'B', source: AvatarSource.bank),
            PayeeAvatar(name: 'C', source: AvatarSource.hand),
          ],
        ),
      );
      final icons = tester.widgetList<BoIcon>(find.byType(BoIcon)).map((i) => i.icon);

      expect(icons, [BoIcons.link, BoIcons.pencil]);
    });

    testWidgets('is hidden from a screen reader and grows with the text', (tester) async {
      final handle = tester.ensureSemantics();
      await pumpComponent(tester, const PayeeAvatar(name: 'Greenfield Market'), textScale: 2);

      expect(find.bySemanticsLabel('GM'), findsNothing);
      expect(tester.getSize(find.byType(PayeeAvatar)), const Size.square(SizeTokens.avatarMd * 2));
      handle.dispose();
    });

    test('maps each pair to its own ground and ink', () {
      final pairs = [for (var n = 1; n <= 8; n++) monogramColors(light, n)];
      expect(pairs.toSet(), hasLength(8));
      expect(pairs.first, (light.mono1Bg, light.mono1Ink));
      expect(pairs.last, (light.mono8Bg, light.mono8Ink));
    });
  });

  group('StatusChip', () {
    for (final (tone, icon, ground, ink) in [
      (ChipTone.positive, BoIcons.check, light.positiveSoft, light.positive),
      (ChipTone.negative, BoIcons.alert, light.negativeSoft, light.negative),
      (ChipTone.warning, BoIcons.clock, light.warningSoft, light.warning),
      (ChipTone.info, BoIcons.info, light.infoSoft, light.info),
      (ChipTone.bank, BoIcons.link, light.bankSoft, light.bank),
      (ChipTone.byHand, BoIcons.pencil, light.byHandSoft, light.byHand),
      (ChipTone.accent, BoIcons.sparkle, light.accentSoft, light.accentInk),
    ]) {
      testWidgets('a ${tone.name} chip says it in words, with ${icon.name}', (tester) async {
        await pumpComponent(tester, StatusChip(tone: tone, label: r'Over by $11.20'));
        final drawn = tester.widget<BoIcon>(find.byType(BoIcon));

        expect(find.text(r'Over by $11.20'), findsOneWidget);
        expect(drawn.icon, icon);
        expect(drawn.color, ink);
        expect(tester.widget<Text>(find.byType(Text)).style?.color, ink);
        final box = tester.widget<Container>(find.byType(Container)).decoration! as BoxDecoration;
        expect(box.color, ground);
      });
    }

    testWidgets('a brand chip has no icon; another icon replaces the tone’s', (tester) async {
      await pumpComponent(
        tester,
        const Column(
          children: [
            StatusChip(tone: ChipTone.brand, label: 'Groceries envelope'),
            StatusChip(tone: ChipTone.brand, label: 'Every month', icon: BoIcons.repeat),
          ],
        ),
      );

      expect(tester.widgetList<BoIcon>(find.byType(BoIcon)).map((i) => i.icon), [BoIcons.repeat]);
    });

    testWidgets('reads as its words', (tester) async {
      final handle = tester.ensureSemantics();
      await pumpComponent(tester, const StatusChip(tone: ChipTone.positive, label: 'Paid'));
      expect(find.bySemanticsLabel('Paid'), findsOneWidget);
      handle.dispose();
    });
  });

  group('jarLevel', () {
    for (final (remaining, amount, state, fill) in const [
      ('400.0000', '400.0000', JarState.full, 1.0),
      ('500.0000', '400.0000', JarState.full, 1.0),
      ('116.70', '400.00', JarState.part, 0.29175),
      ('80.00', '400.00', JarState.part, 0.2),
      ('79.99', '400.00', JarState.low, 0.199975),
      ('0.0000', '400.0000', JarState.empty, 0.0),
      ('-11.20', '30.00', JarState.over, 0.0),
      ('0.0000', '0.0000', JarState.unset, 0.0),
      ('12.00', '0', JarState.unset, 0.0),
    ]) {
      test('$remaining left of $amount is ${state.name} at $fill', () {
        expect(jarLevel(remaining, amount), (state: state, fill: fill));
      });
    }
  });

  group('Jar', () {
    // One theme for both builds: a new one would animate the change of theme.
    final theme = buildTheme(Brightness.light);
    Widget page(String remaining) => MaterialApp(
      theme: theme,
      home: Jar(remaining: remaining, amount: '400.00'),
    );

    testWidgets('rises once, over the slow duration, when first built', (tester) async {
      await tester.pumpWidget(page('200.00'));
      await tester.pump();
      await tester.pump(MotionTokens.slow ~/ 2);
      expect(tester.hasRunningAnimations, isTrue);
      await tester.pump(MotionTokens.slow);
      expect(tester.hasRunningAnimations, isFalse);

      await tester.pumpWidget(page('100.00'));
      expect(tester.hasRunningAnimations, isFalse, reason: 'a refresh never plays the rise again');
    });

    testWidgets('does not move at all when the platform asks for no animations', (tester) async {
      await tester.pumpWidget(
        MediaQuery(data: const MediaQueryData(disableAnimations: true), child: page('200.00')),
      );
      expect(tester.hasRunningAnimations, isFalse);
    });

    testWidgets('over the plan shows the alert icon; otherwise none', (tester) async {
      await pumpComponent(
        tester,
        const Column(
          children: [
            Jar(remaining: '-11.20', amount: '30.00'),
            Jar(remaining: '10.00', amount: '30.00', size: JarSize.sm),
          ],
        ),
      );

      expect(tester.widget<BoIcon>(find.byType(BoIcon)).icon, BoIcons.alert);
      expect(
        tester.getSize(find.byType(Jar).last),
        const Size(SizeTokens.jarSmW, SizeTokens.jarSmH),
      );
    });

    testWidgets('is hidden from a screen reader', (tester) async {
      final handle = tester.ensureSemantics();
      await pumpComponent(tester, const Jar(remaining: '-1', amount: '3'));
      expect(tester.getSemantics(find.byType(Jar)).label, isEmpty);
      handle.dispose();
    });
  });

  group('MascotNote', () {
    testWidgets('shows the mascot in its mood, the words and the buttons given', (tester) async {
      await pumpComponent(
        tester,
        MascotNote(
          title: r'Eating Out went $11.20 over.',
          text: 'Raising the plan moves no money.',
          mood: MascotMood.wink,
          tone: MascotNoteTone.brand,
          actions: [FilledButton(onPressed: () {}, child: const Text(r'Raise to $41.20'))],
        ),
      );

      expect(tester.widget<BoIcon>(find.byType(BoIcon)).icon, BoIcons.mascotWink);
      expect(find.text('Raising the plan moves no money.'), findsOneWidget);
      expect(find.widgetWithText(FilledButton, r'Raise to $41.20'), findsOneWidget);
      expect(groundOf(tester, find.byType(MascotNote)), light.brandSofter);
    });

    testWidgets('an accent note is on the accent ground, with no line or buttons', (tester) async {
      await pumpComponent(tester, const MascotNote(title: '3 transactions need a category'));

      expect(groundOf(tester, find.byType(MascotNote)), light.accentSoft);
      expect(find.byType(Wrap), findsNothing);
      expect(find.byType(Text), findsOneWidget);
    });
  });

  group('HeroCard', () {
    testWidgets('keeps the mascot for a tablet and wider; a phone has no room', (tester) async {
      const hero = HeroCard(child: Text("You're covered for August."));
      await pumpComponent(tester, hero);
      expect(find.byType(BoIcon), findsNothing);

      await pumpComponent(tester, hero, width: 900);
      expect(tester.widget<BoIcon>(find.byType(BoIcon)).icon, BoIcons.mascotCalm);
      expect(find.text("You're covered for August."), findsOneWidget);

      await pumpComponent(tester, const HeroCard(mascot: null, child: Text('x')), width: 900);
      expect(find.byType(BoIcon), findsNothing);
    });
  });

  group('showBoSheet', () {
    Future<void> open(WidgetTester tester, {bool disableAnimations = false}) async {
      await pumpComponent(
        tester,
        Builder(
          builder: (context) => TextButton(
            onPressed: () => showBoSheet<void>(
              context,
              label: 'Greenfield Market',
              builder: (context, controller) =>
                  ListView(controller: controller, children: const [Text('Where it came from')]),
            ),
            child: const Text('Open'),
          ),
        ),
        disableAnimations: disableAnimations,
      );
      await tester.tap(find.text('Open'));
    }

    testWidgets('rises as a named, draggable sheet up to 92 % of the height', (tester) async {
      final handle = tester.ensureSemantics();
      await open(tester);
      await tester.pumpAndSettle();

      expect(find.text('Where it came from'), findsOneWidget);
      final sheet = tester.widget<DraggableScrollableSheet>(find.byType(DraggableScrollableSheet));
      expect(sheet.maxChildSize, sheetMaxHeight);
      expect(find.bySemanticsLabel('Greenfield Market'), findsOneWidget);
      final route = tester.widget<BottomSheet>(find.byType(BottomSheet));
      expect(route.backgroundColor, light.surface);
      handle.dispose();
    });

    testWidgets('appears at once when the platform asks for no animations', (tester) async {
      await open(tester, disableAnimations: true);
      await tester.pump();
      final first = tester.getTopLeft(find.byType(BottomSheet));
      await tester.pumpAndSettle();

      expect(tester.getTopLeft(find.byType(BottomSheet)), first);
    });
  });

  group('MonthSwitcher', () {
    testWidgets('steps a month back and forward with named buttons', (tester) async {
      final asked = <YearMonth>[];
      await pumpComponent(tester, MonthSwitcher(month: YearMonth(2026, 12), onChanged: asked.add));

      expect(find.text('December 2026'), findsOneWidget);
      await tester.tap(find.byTooltip('Next month'));
      await tester.tap(find.byTooltip('Previous month'));
      expect(asked, [YearMonth(2027, 1), YearMonth(2026, 11)]);
    });

    testWidgets('names the month as a live region, the buttons by what they do', (tester) async {
      final handle = tester.ensureSemantics();
      await pumpComponent(tester, MonthSwitcher(month: YearMonth(2026, 8), onChanged: (_) {}));

      expect(tester.getSemantics(find.text('August 2026')).flagsCollection.isLiveRegion, isTrue);
      expect(tester.getSemantics(find.byTooltip('Previous month')).tooltip, 'Previous month');
      expect(tester.getSemantics(find.byTooltip('Next month')).tooltip, 'Next month');
      handle.dispose();
    });

    testWidgets('points its chevrons the way the month moves, in either direction', (tester) async {
      Future<List<BoIcons>> chevrons(TextDirection direction) async {
        await pumpComponent(
          tester,
          MonthSwitcher(month: YearMonth(2026, 8), onChanged: (_) {}),
          direction: direction,
        );
        final previous = find.byTooltip('Previous month');
        final next = find.byTooltip('Next month');
        BoIcons icon(Finder button) =>
            tester.widget<BoIcon>(find.descendant(of: button, matching: find.byType(BoIcon))).icon;
        final previousFirst = tester.getCenter(previous).dx < tester.getCenter(next).dx;
        return [icon(previous), if (previousFirst) BoIcons.chevL else BoIcons.chevR];
      }

      expect(await chevrons(TextDirection.ltr), [BoIcons.chevL, BoIcons.chevL]);
      expect(await chevrons(TextDirection.rtl), [BoIcons.chevR, BoIcons.chevR]);
    });
  });

  group('PlaceTabs', () {
    testWidgets('marks the current tab selected and asks for another', (tester) async {
      final handle = tester.ensureSemantics();
      final asked = <int>[];
      await pumpComponent(
        tester,
        PlaceTabs(
          labels: const ['This month', 'Bills & income', 'Insights'],
          selected: 1,
          onSelected: asked.add,
        ),
      );

      expect(
        tester.getSemantics(find.text('Bills & income')).flagsCollection.isSelected,
        Tristate.isTrue,
      );
      expect(
        tester.getSemantics(find.text('Insights')).flagsCollection.isSelected,
        Tristate.isFalse,
      );
      expect(tester.getSemantics(find.text('Insights')).flagsCollection.isButton, isTrue);
      await tester.tap(find.text('Insights'));
      await tester.tap(find.text('Bills & income'));
      expect(asked, [2]);
      expect(tester.getSize(find.byType(InkWell).first).height, greaterThanOrEqualTo(44));
      handle.dispose();
    });
  });

  group('InboxItem', () {
    InboxItem item({List<InboxAction>? actions, String? note = 'Marks Phone paid.'}) => InboxItem(
      title: 'Is this your Phone bill?',
      detail: r'$184.60 on Aug 19',
      amount: r'$184.60',
      leading: const PayeeAvatar(name: 'Northpeak Mobile', size: AvatarSize.sm),
      note: note,
      actions:
          actions ??
          [
            InboxAction('Yes, mark it paid', () {}, primary: true),
            InboxAction('Not this bill', () {}),
            InboxAction('A third', () {}),
          ],
    );

    testWidgets('shows the question, the amount, the lead and at most two answers', (tester) async {
      await pumpComponent(tester, item());

      expect(find.text('Is this your Phone bill?'), findsOneWidget);
      expect(find.text(r'$184.60'), findsOneWidget);
      expect(find.byType(PayeeAvatar), findsOneWidget);
      expect(find.widgetWithText(FilledButton, 'Yes, mark it paid'), findsOneWidget);
      expect(find.widgetWithText(OutlinedButton, 'Not this bill'), findsOneWidget);
      expect(find.text('A third'), findsNothing);
    });

    testWidgets('a screen reader hears the note as the primary answer’s hint', (tester) async {
      final handle = tester.ensureSemantics();
      await pumpComponent(tester, item());

      final primary = tester.getSemantics(find.text('Yes, mark it paid'));
      expect(primary.hint, 'Marks Phone paid.');
      expect(find.bySemanticsLabel('Marks Phone paid.'), findsNothing);
      expect(find.text('Marks Phone paid.'), findsOneWidget);
      final secondary = tester.getSemantics(find.text('Not this bill'));
      expect(secondary.hint, isEmpty);
      handle.dispose();
    });

    testWidgets('a reader who may not answer sees no buttons and no note', (tester) async {
      await pumpComponent(tester, item(actions: const []));

      expect(find.byType(FilledButton), findsNothing);
      expect(find.text('Marks Phone paid.'), findsNothing);
      expect(find.text('Is this your Phone bill?'), findsOneWidget);
    });

    testWidgets('sits on the sunk ground', (tester) async {
      await pumpComponent(tester, item(note: null));
      expect(groundOf(tester, find.byType(InboxItem)), light.surfaceSunk);
    });
  });
}
