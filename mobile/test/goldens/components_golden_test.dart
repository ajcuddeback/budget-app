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
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';

import '../shared/widgets/component_harness.dart';

/// The shared widgets on their own, every state of each on one image (docs/plans/redesign-a.md,
/// the twin-component table). Light and dark, at normal and double text size. **Read them.**
void main() {
  const variants = [
    ('light', false, 1.0),
    ('dark', true, 1.0),
    ('text-2x', false, 2.0),
    ('text-2x-dark', true, 2.0),
  ];
  const frame = Key('component');

  for (final (name, width, content) in _sheets) {
    for (final (variant, dark, scale) in variants) {
      testWidgets('$name — $variant', (tester) async {
        await pumpComponent(
          tester,
          RepaintBoundary(
            key: frame,
            child: Builder(
              builder: (context) => ColoredBox(color: context.colors.bg, child: content),
            ),
          ),
          dark: dark,
          textScale: scale,
          width: width,
          height: 2400,
          disableAnimations: true,
        );
        await expectLater(
          find.byKey(frame),
          matchesGoldenFile('png/component-${name}__$variant.png'),
        );
      });
    }
  }

  for (final (variant, dark, scale) in variants) {
    testWidgets('sheet — $variant', (tester) async {
      await pumpComponent(
        tester,
        Builder(
          builder: (context) => TextButton(
            onPressed: () => showBoSheet<void>(
              context,
              label: 'Greenfield Market',
              builder: (context, controller) => ListView(
                controller: controller,
                padding: const EdgeInsetsDirectional.all(SpaceTokens.s5),
                children: [
                  const PayeeAvatar(name: 'Greenfield Market', size: AvatarSize.lg),
                  const SizedBox(height: SpaceTokens.s3),
                  Text('Greenfield Market', style: Theme.of(context).textTheme.titleLarge),
                  Text(r'−$92.15', style: Theme.of(context).textTheme.headlineMedium),
                  const SizedBox(height: SpaceTokens.s3),
                  const StatusChip(tone: ChipTone.bank, label: 'From your bank.'),
                ],
              ),
            ),
            child: const Text('Open'),
          ),
        ),
        dark: dark,
        textScale: scale,
        height: 844,
        disableAnimations: true,
      );
      await tester.tap(find.text('Open'));
      await settleSvgs(tester);
      await expectLater(
        find.byType(MaterialApp),
        matchesGoldenFile('png/component-sheet__$variant.png'),
      );
    });
  }
}

const double _phone = 390;

final List<(String, double, Widget)> _sheets = [
  (
    'icons',
    _phone,
    Wrap(
      spacing: SpaceTokens.s3,
      runSpacing: SpaceTokens.s3,
      children: [
        for (final icon in BoIcons.values)
          BoIcon(icon, size: icon.name.startsWith('mascot') ? SizeTokens.mascotSm : 24),
      ],
    ),
  ),
  (
    'avatar',
    _phone,
    const Wrap(
      spacing: SpaceTokens.s4,
      runSpacing: SpaceTokens.s4,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        PayeeAvatar(name: 'Greenfield Market', size: AvatarSize.sm),
        PayeeAvatar(name: 'Lantern Cafe'),
        PayeeAvatar(name: 'Northpeak Mobile', size: AvatarSize.lg),
        PayeeAvatar(name: 'Zoë’s Café', source: AvatarSource.hand),
        PayeeAvatar(name: 'Corner Bakery', category: 'Groceries', source: AvatarSource.bank),
        PayeeAvatar(name: 'Metro Power', category: 'Utilities'),
        PayeeAvatar(name: 'Fairview Lettings', category: 'Rent', size: AvatarSize.lg),
        PayeeAvatar(name: 'Moved', icon: BoIcons.repeat),
        PayeeAvatar(name: 'Everyday Checking', icon: BoIcons.bank, size: AvatarSize.sm),
        PayeeAvatar(name: ''),
      ],
    ),
  ),
  (
    'chip',
    _phone,
    const Wrap(
      spacing: SpaceTokens.s2,
      runSpacing: SpaceTokens.s2,
      children: [
        StatusChip(tone: ChipTone.positive, label: 'Paid'),
        StatusChip(tone: ChipTone.negative, label: r'Over by $11.20'),
        StatusChip(tone: ChipTone.warning, label: 'Pending'),
        StatusChip(tone: ChipTone.info, label: 'Estimate'),
        StatusChip(tone: ChipTone.bank, label: 'Bank · 6:00 AM'),
        StatusChip(tone: ChipTone.byHand, label: 'By hand'),
        StatusChip(tone: ChipTone.brand, label: 'Groceries envelope'),
        StatusChip(tone: ChipTone.accent, label: 'Is it the Phone bill?'),
        StatusChip(tone: ChipTone.brand, label: 'Every month', icon: BoIcons.repeat),
        StatusChip(tone: ChipTone.positive, label: 'Matches your bank: Everyday Checking •4417'),
      ],
    ),
  ),
  (
    'jar',
    _phone,
    const Wrap(
      spacing: SpaceTokens.s4,
      runSpacing: SpaceTokens.s4,
      crossAxisAlignment: WrapCrossAlignment.end,
      children: [
        Jar(remaining: '400.00', amount: '400.00'),
        Jar(remaining: '116.70', amount: '400.00'),
        Jar(remaining: '30.00', amount: '400.00'),
        Jar(remaining: '0.00', amount: '400.00'),
        Jar(remaining: '-11.20', amount: '30.00'),
        Jar(remaining: '0.00', amount: '0.00'),
        Jar(remaining: '300.00', amount: '400.00', size: JarSize.sm),
        Jar(remaining: '-5.00', amount: '40.00', size: JarSize.sm),
      ],
    ),
  ),
  (
    'mascot-note',
    _phone,
    Column(
      spacing: SpaceTokens.s4,
      children: [
        MascotNote(
          title: r'Eating Out went $11.20 over.',
          text: 'Raising the plan moves no money. Still free stays the same.',
          actions: [
            FilledButton(onPressed: () {}, child: const Text(r'Raise to $41.20')),
            OutlinedButton(onPressed: () {}, child: const Text('Leave it')),
          ],
        ),
        const MascotNote(
          title: '3 transactions need a category',
          text: 'Pick one. Budget Owl can remember the shop for next time.',
          tone: MascotNoteTone.brand,
          mood: MascotMood.wink,
        ),
      ],
    ),
  ),
  ('hero', _phone, const _Hero()),
  ('hero-tablet', 820, const _Hero()),
  (
    'inbox',
    _phone,
    Column(
      spacing: SpaceTokens.s3,
      children: [
        InboxItem(
          title: 'Is this your Phone bill?',
          detail: r'$184.60 on Aug 19 · usually $98–$142',
          amount: r'$184.60',
          leading: const PayeeAvatar(name: 'Northpeak Mobile', category: 'Phone'),
          note: 'Marks Phone paid with this charge. No new money is recorded.',
          actions: [
            InboxAction('Yes, mark it paid', () {}, primary: true),
            InboxAction('Not this bill', () {}),
          ],
        ),
        const InboxItem(
          title: r"Record this month's $118.00 payment?",
          detail: "Your bank can't see this loan. Due Aug 25.",
          amount: r'$118.00',
          leading: PayeeAvatar(name: 'Student loan', icon: BoIcons.pencil),
        ),
      ],
    ),
  ),
  (
    'month-switcher',
    _phone,
    Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: SpaceTokens.s4,
      children: [
        MonthSwitcher(month: YearMonth(2026, 8), onChanged: (_) {}),
        MonthSwitcher(month: YearMonth(2026, 9), onChanged: (_) {}),
      ],
    ),
  ),
  (
    'place-tabs',
    _phone,
    Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: SpaceTokens.s4,
      children: [
        PlaceTabs(
          labels: const ['This month', 'Bills & income', 'Insights'],
          selected: 0,
          onSelected: (_) {},
        ),
        PlaceTabs(
          labels: const ['Accounts', 'Net worth', 'Things you own', 'Banks'],
          selected: 2,
          onSelected: (_) {},
        ),
      ],
    ),
  ),
];

class _Hero extends StatelessWidget {
  const _Hero();

  @override
  Widget build(BuildContext context) {
    final styles = Theme.of(context).textTheme;
    return HeroCard(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: SpaceTokens.s2,
        children: [
          Text('Good morning, Alex · Thursday, August 20', style: styles.bodySmall),
          Text(r"You're covered for August, with $612.40 still free.", style: styles.displaySmall),
          Text('11 days to go.', style: styles.bodyLarge?.copyWith(color: context.colors.ink2)),
        ],
      ),
    );
  }
}
