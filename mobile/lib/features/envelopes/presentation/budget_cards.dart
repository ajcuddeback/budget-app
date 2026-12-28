import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/committed_parts.dart';
import 'package:budget_owl/features/envelopes/domain/budget.dart';
import 'package:budget_owl/features/envelopes/domain/envelope.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/jar.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';

/// The pieces of Budget's *This month* (envelopes.md, *Redesign (A)*), each the web's component of
/// the same name. Every figure is the server's; the only arithmetic is the dimensionless share that
/// sets a bar's length, and every bar is left out of semantics because the words beside it say it.

/// A wire amount for an amount the client already holds: what the jar and a PATCH take.
String wireOf(Money money) => money.amount.toString();

/// A card on the screen's gutters, with an optional heading and a link at its end.
class BudgetCard extends StatelessWidget {
  const BudgetCard({required this.child, this.title, this.trailing, this.label, super.key});

  final Widget child;
  final String? title;
  final Widget? trailing;

  /// Names the card for a screen reader when it has no visible [title].
  final String? label;

  @override
  Widget build(BuildContext context) {
    final heading = title;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: Semantics(
        container: true,
        label: label,
        child: Card(
          margin: EdgeInsetsDirectional.zero,
          shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(RadiusTokens.lg)),
          child: Padding(
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s5),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: SpaceTokens.s3,
              children: [
                if (heading != null)
                  Wrap(
                    alignment: WrapAlignment.spaceBetween,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: SpaceTokens.s2,
                    children: [
                      Semantics(
                        header: true,
                        child: Text(heading, style: Theme.of(context).textTheme.titleLarge),
                      ),
                      ?trailing,
                    ],
                  ),
                child,
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// A shape in the sunk surface where a card's content will be: nothing to read, so a screen reader
/// hears *Loading* instead.
class LoadingShape extends StatelessWidget {
  const LoadingShape({this.height = SpaceTokens.s14 * 2, super.key});

  final double height;

  @override
  Widget build(BuildContext context) => Semantics(
    label: context.l10n.common_loading,
    child: Container(
      height: height,
      decoration: BoxDecoration(
        color: context.colors.surfaceSunk,
        borderRadius: BorderRadius.circular(RadiusTokens.md),
      ),
    ),
  );
}

/// *Couldn't load this* and Try again: a card's own failure, which stays in that card.
class CardFailed extends StatelessWidget {
  const CardFailed({required this.onRetry, super.key});

  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    return Wrap(
      crossAxisAlignment: WrapCrossAlignment.center,
      spacing: SpaceTokens.s3,
      runSpacing: SpaceTokens.s2,
      children: [
        Text(l.budget_cardError, style: Theme.of(context).textTheme.bodyMedium),
        OutlinedButton(onPressed: onRetry, child: Text(l.common_retry)),
      ],
    );
  }
}

/// One card's read: a shape while there is nothing yet, [CardFailed] when the read failed with no
/// copy to show, else what [builder] makes of the data (a stale copy included: the screen labels it).
class CardRead<T> extends StatelessWidget {
  const CardRead({
    required this.snapshot,
    required this.onRetry,
    required this.builder,
    this.shapeHeight = SpaceTokens.s14 * 2,
    super.key,
  });

  final Snapshot<T> snapshot;
  final VoidCallback onRetry;
  final Widget Function(BuildContext context, T data) builder;
  final double shapeHeight;

  @override
  Widget build(BuildContext context) {
    final data = snapshot.data;
    if (data != null) return builder(context, data);
    if (snapshot.error != null && !snapshot.loading) return CardFailed(onRetry: onRetry);
    return LoadingShape(height: shapeHeight);
  }
}

// ------------------------------------------------------------------------------------ Still free

String segmentLabel(AppLocalizations l, SegmentTerm term) => switch (term) {
  SegmentTerm.bills => l.bills_committed_bills,
  SegmentTerm.envelopes => l.bills_committed_envelopes,
  SegmentTerm.debtPayments => l.bills_committed_debtPayments,
  SegmentTerm.goals => l.bills_committed_goals,
  SegmentTerm.overPlan => l.bills_committed_overPlan,
  SegmentTerm.notInPlan => l.bills_committed_notInPlan,
  SegmentTerm.investments => l.bills_summary_movedToInvestments,
  SegmentTerm.free => l.budget_free_segment,
};

/// A segment's fill, the web's `tone-*`; null for what is still free, drawn as an outline.
Color? segmentColor(ColorTokens c, SegmentTerm term) => switch (term) {
  SegmentTerm.bills => c.chart1,
  SegmentTerm.envelopes => c.jarFillTop,
  SegmentTerm.debtPayments => c.chart3,
  SegmentTerm.goals => c.chart2,
  SegmentTerm.overPlan || SegmentTerm.notInPlan || SegmentTerm.investments => c.negative,
  SegmentTerm.free => null,
};

/// **Still free this month**: the summary's `left`, never re-derived, in the display face; over
/// plan it says so in words, with the alert icon, and shows the magnitude. Then what is planned of
/// what comes in, the days to go, the bar and its legend, and *How is this worked out?*, which opens
/// Bills & income's committed breakdown in place.
class StillFreeCard extends StatefulWidget {
  const StillFreeCard({required this.summary, required this.today, super.key});

  final PeriodSummary summary;
  final CalendarDate today;

  @override
  State<StillFreeCard> createState() => _StillFreeCardState();
}

class _StillFreeCardState extends State<StillFreeCard> {
  bool _explained = false;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final s = widget.summary;
    final over = isNegativeWire(s.left);
    String money(String wire) => context.money(s.money(wire));
    final label = over ? l.budget_free_overLabel : l.budget_free_label;
    final figure = money(over ? magnitudeOf(s.left) : s.left);
    final days = daysToGo(s.period, widget.today);
    final segments = stillFreeSegments(s);
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    final committed = s.committed;
    final breakdown = s.breakdown;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        // One heading, read as "Over plan this month: $1,161.20".
        Semantics(
          header: true,
          label: '$label: $figure',
          excludeSemantics: true,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(label, style: text.labelLarge?.copyWith(color: over ? c.negative : c.ink2)),
              Row(
                spacing: SpaceTokens.s2,
                children: [
                  if (over) BoIcon(BoIcons.alert, size: TypeScaleTokens.title, color: c.negative),
                  Flexible(
                    // A figure never breaks across lines: at large text it shrinks to fit.
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      alignment: AlignmentDirectional.centerStart,
                      child: Text(
                        figure,
                        textDirection: context.amountDirection,
                        style: text.displayLarge?.copyWith(
                          color: over ? c.negative : null,
                          fontFeatures: const [FontFeature.tabularFigures()],
                        ),
                      ),
                    ),
                  ),
                ],
              ),
            ],
          ),
        ),
        if (committed != null)
          Sentence(
            l.budget_free_ofIncome(money(s.income), money(committed)),
            style: text.bodyMedium?.copyWith(color: c.ink2),
          ),
        if (days != null)
          Sentence(
            days == 1 ? l.budget_free_lastDay : l.budget_free_daysToGo(numbers.format(days)),
            style: text.bodyMedium?.copyWith(color: c.ink2),
          ),
        if (segments.isNotEmpty) ...[
          const SizedBox(height: SpaceTokens.s1),
          ExcludeSemantics(child: _FreeBar(segments: segments)),
          Semantics(
            container: true,
            label: l.budget_free_legend,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: SpaceTokens.s1,
              children: [
                for (final segment in segments)
                  _LegendRow(
                    color: segmentColor(c, segment.term),
                    label: segmentLabel(l, segment.term),
                    amount: money(segment.amount),
                  ),
              ],
            ),
          ),
        ],
        if (breakdown != null) ...[
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: Semantics(
              expanded: _explained,
              child: TextButton(
                onPressed: () => setState(() => _explained = !_explained),
                child: Text(l.budget_free_how),
              ),
            ),
          ),
          if (_explained) CommittedParts(summary: s),
        ],
      ],
    );
  }
}

class _FreeBar extends StatelessWidget {
  const _FreeBar({required this.segments});

  final List<StillFreeSegment> segments;

  /// Flex is an integer: a share to a thousandth, and never nothing for a segment that is there.
  static int _flex(double share) {
    final flex = (share * 1000).round();
    return flex < 1 ? 1 : flex;
  }

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return SizedBox(
      height: SizeTokens.barH,
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s1,
        children: [
          for (final segment in segments)
            Expanded(
              flex: _flex(segment.share),
              child: _Swatch(color: segmentColor(c, segment.term)),
            ),
        ],
      ),
    );
  }
}

/// A filled pill, or an outlined one for what is still free.
class _Swatch extends StatelessWidget {
  const _Swatch({required this.color});

  final Color? color;

  @override
  Widget build(BuildContext context) => DecoratedBox(
    decoration: BoxDecoration(
      color: color,
      borderRadius: BorderRadius.circular(RadiusTokens.pill),
      border: color == null
          ? Border.all(color: context.colors.lineStrong, width: SizeTokens.jarEdge)
          : null,
    ),
  );
}

class _LegendRow extends StatelessWidget {
  const _LegendRow({required this.color, required this.label, required this.amount});

  final Color? color;
  final String label;
  final String amount;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return MergeSemantics(
      child: Row(
        spacing: SpaceTokens.s2,
        children: [
          ExcludeSemantics(
            child: SizedBox.square(
              dimension: SpaceTokens.s3,
              child: _Swatch(color: color),
            ),
          ),
          Expanded(child: Text(label, style: text.bodySmall)),
          Text(
            amount,
            textDirection: context.amountDirection,
            style: text.bodySmall?.copyWith(fontFeatures: const [FontFeature.tabularFigures()]),
          ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------------------------ envelopes

/// An envelope as a card (the web's `app-envelope-card`): the jar, the name with its mark, what is
/// left — or *Over by*, in the negative colour with the alert icon — the spent line, and its
/// chips. The whole card is one button that opens the log; a screen reader hears one sentence.
class EnvelopeCard extends StatelessWidget {
  const EnvelopeCard({required this.envelope, required this.onTap, super.key});

  final Envelope envelope;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final e = envelope;
    final over = e.overspent;
    final magnitude = context.money(Money(e.remaining.amount.abs(), e.currency));
    final spent = context.money(e.spent);
    final amount = context.money(e.amount);
    final left = context.money(e.remaining);
    final described = over
        ? l.budget_card_nameOver(e.name, magnitude, spent, amount)
        : l.budget_card_name(e.name, left, spent, amount);
    final meta = sameAmount(e.amountWire, '0')
        ? l.budget_card_noAmount
        : e.spent.amount.sign == 0
        ? l.budget_card_nothingSpent
        : l.budget_card_spentOf(spent, amount);
    final figureStyle = text.headlineMedium?.copyWith(
      fontFeatures: const [FontFeature.tabularFigures()],
    );
    final stacked = MediaQuery.textScalerOf(context).scale(1) > 1.5;
    final jar = Jar(remaining: wireOf(e.remaining), amount: e.amountWire);

    final body = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: SpaceTokens.s1,
      children: [
        Row(
          spacing: SpaceTokens.s2,
          children: [
            PayeeAvatar(
              name: e.name,
              category: e.categoryName ?? e.name,
              parentCategory: e.categoryParentName,
              size: AvatarSize.sm,
            ),
            Flexible(child: Text(e.name, style: text.titleLarge)),
          ],
        ),
        if (over)
          Row(
            spacing: SpaceTokens.s1,
            children: [
              BoIcon(BoIcons.alert, size: TypeScaleTokens.heading, color: c.negative),
              Flexible(
                child: Text(
                  l.budget_card_overBy(magnitude),
                  style: figureStyle?.copyWith(color: c.negative),
                ),
              ),
            ],
          )
        else
          Wrap(
            spacing: SpaceTokens.s1,
            crossAxisAlignment: WrapCrossAlignment.end,
            children: [
              Text(left, textDirection: context.amountDirection, style: figureStyle),
              Padding(
                padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s1),
                child: Text(l.envelopes_left, style: text.bodySmall?.copyWith(color: c.ink2)),
              ),
            ],
          ),
        Text(meta, style: text.bodySmall?.copyWith(color: c.ink2)),
        if (e.repeats || e.entryCount > 0)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
            child: Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s1,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                if (e.repeats)
                  StatusChip(
                    tone: ChipTone.brand,
                    icon: BoIcons.repeat,
                    label: l.budget_card_everyMonth,
                  ),
                if (e.entryCount > 0)
                  Text(
                    e.entryCount == 1
                        ? l.budget_card_entryOne
                        : l.budget_card_entries('${e.entryCount}'),
                    style: text.bodySmall?.copyWith(color: c.ink2),
                  ),
              ],
            ),
          ),
      ],
    );

    return Semantics(
      button: true,
      label: described,
      excludeSemantics: true,
      child: Card(
        margin: EdgeInsetsDirectional.zero,
        clipBehavior: Clip.antiAlias,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(RadiusTokens.lg),
          side: over
              ? BorderSide(color: c.negativeSoft, width: SizeTokens.jarEdge)
              : BorderSide(color: c.line),
        ),
        child: InkWell(
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s5),
            child: stacked
                ? Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    spacing: SpaceTokens.s3,
                    children: [jar, body],
                  )
                : Row(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    spacing: SpaceTokens.s4,
                    children: [
                      jar,
                      Expanded(child: body),
                    ],
                  ),
          ),
        ),
      ),
    );
  }
}

/// The last card in the grid, for a member: *Add an envelope*, with a hint of what one is for.
class AddEnvelopeCard extends StatelessWidget {
  const AddEnvelopeCard({required this.onTap, super.key});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Semantics(
      button: true,
      label: l.envelopes_add,
      excludeSemantics: true,
      child: Card(
        margin: EdgeInsetsDirectional.zero,
        clipBehavior: Clip.antiAlias,
        color: c.surfaceSunk,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(RadiusTokens.lg),
          side: BorderSide(color: c.lineStrong),
        ),
        child: InkWell(
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s5),
            child: Row(
              spacing: SpaceTokens.s4,
              children: [
                Container(
                  width: SizeTokens.avatarMd,
                  height: SizeTokens.avatarMd,
                  decoration: BoxDecoration(color: c.brandSoft, shape: BoxShape.circle),
                  alignment: Alignment.center,
                  child: BoIcon(BoIcons.plus, size: TypeScaleTokens.heading, color: c.brand),
                ),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(l.envelopes_add, style: text.titleMedium),
                      Text(l.budget_card_addHint, style: text.bodySmall?.copyWith(color: c.ink2)),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// The cards in one column on a phone, two side by side from tablet width.
class CardGrid extends StatelessWidget {
  const CardGrid({required this.children, super.key});

  final List<Widget> children;

  /// From here two columns fit: a tablet held upright.
  static const double twoColumns = 600;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.symmetric(
      horizontal: SpaceTokens.s4,
      vertical: SpaceTokens.s2,
    ),
    child: LayoutBuilder(
      builder: (context, box) {
        final columns = box.maxWidth >= twoColumns ? 2 : 1;
        final width = (box.maxWidth - SpaceTokens.s3 * (columns - 1)) / columns;
        return Wrap(
          spacing: SpaceTokens.s3,
          runSpacing: SpaceTokens.s3,
          children: [for (final child in children) SizedBox(width: width, child: child)],
        );
      },
    ),
  );
}

// ------------------------------------------------------------------------------------ fresh month

/// A month with no envelopes yet: what envelopes are for and, for a member, last month's to repeat
/// in one go or a clean start. A `VIEWER` reads the sentence only.
class FreshMonthCard extends StatelessWidget {
  const FreshMonthCard({
    required this.period,
    required this.offered,
    required this.canWrite,
    required this.busy,
    required this.onRepeatAll,
    required this.onAdd,
    super.key,
  });

  /// The month on screen, `YYYY-MM`.
  final String period;
  final List<Envelope> offered;
  final bool canWrite;
  final bool busy;
  final VoidCallback onRepeatAll;
  final VoidCallback onAdd;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final locale = context.localeName;
    // Months named alone: "September is a fresh page", "August had 4."
    String monthOf(String wire) {
      final month = YearMonth.parse(wire);
      return intl.DateFormat.MMMM(locale).format(DateTime.utc(month.year, month.month));
    }

    final month = monthOf(period);
    final last = offered.isEmpty ? month : monthOf(offered.first.period);
    final count = intl.NumberFormat.decimalPattern(locale).format(offered.length);
    return BudgetCard(
      title: l.budget_fresh_heading(month),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s3,
        children: [
          Sentence(l.budget_fresh_body, style: text.bodyMedium?.copyWith(color: c.ink2)),
          if (canWrite && offered.isNotEmpty) ...[
            Sentence(l.budget_fresh_had(last, count), style: text.titleMedium),
            Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                for (final envelope in offered)
                  StatusChip(
                    tone: ChipTone.brand,
                    label: '${envelope.name} · ${context.money(envelope.amount)}',
                  ),
              ],
            ),
            Wrap(
              spacing: SpaceTokens.s2,
              runSpacing: SpaceTokens.s2,
              children: [
                FilledButton(
                  onPressed: busy ? null : onRepeatAll,
                  child: Text(
                    offered.length == 1
                        ? l.budget_fresh_repeatOne(last)
                        : l.budget_fresh_repeatAll(last, count),
                  ),
                ),
                OutlinedButton(onPressed: busy ? null : onAdd, child: Text(l.budget_fresh_scratch)),
              ],
            ),
          ] else if (canWrite)
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: FilledButton(onPressed: onAdd, child: Text(l.envelopes_add)),
            ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------------------------ bills

/// **Bills this month**: what is still to pay of the month's bills, a bar of the share paid, and
/// the next three unpaid, overdue first. *All bills* opens Bills & income.
class BillsMonthCard extends StatelessWidget {
  const BillsMonthCard({required this.page, required this.onAll, super.key});

  final BillsPage page;
  final VoidCallback onAll;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    String money(String wire) => context.money(Money.fromWire(wire, page.currency));
    final none = page.content.isEmpty || sameAmount(page.total, '0');
    final rows = unpaidBills(page.content);
    final unpaid = amountFraction(page.outstanding, page.total) ?? 0;
    final paid = (1 - unpaid).clamp(0.0, 1.0);
    final dayFormat = intl.DateFormat.MMMMd(context.localeName);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s3,
      children: [
        if (none)
          Sentence(l.budget_bills_none, style: text.bodyMedium?.copyWith(color: c.ink2))
        else ...[
          Sentence(
            l.budget_bills_stillToPay(money(page.outstanding), money(page.total)),
            style: text.titleMedium,
          ),
          ExcludeSemantics(
            child: ClipRRect(
              borderRadius: BorderRadius.circular(RadiusTokens.pill),
              child: LinearProgressIndicator(
                value: paid,
                minHeight: SizeTokens.barH,
                color: c.positive,
                backgroundColor: c.barTrack,
              ),
            ),
          ),
          if (rows.isEmpty)
            Sentence(l.budget_bills_allPaid, style: text.bodyMedium?.copyWith(color: c.ink2))
          else
            for (final row in rows)
              MergeSemantics(
                child: Row(
                  spacing: SpaceTokens.s3,
                  children: [
                    PayeeAvatar(
                      name: row.bill.name,
                      category: row.bill.categoryName,
                      parentCategory: row.bill.categoryParentName,
                      size: AvatarSize.sm,
                    ),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        spacing: SpaceTokens.s1,
                        children: [
                          Text(row.bill.name, style: text.titleSmall),
                          Wrap(
                            spacing: SpaceTokens.s2,
                            runSpacing: SpaceTokens.s1,
                            crossAxisAlignment: WrapCrossAlignment.center,
                            children: [
                              if (row.occurrence.overdue)
                                StatusChip(tone: ChipTone.negative, label: l.bills_overdue),
                              Text(
                                l.budget_bills_due(
                                  dayFormat.format(
                                    DateTime.utc(
                                      row.occurrence.dueDate.year,
                                      row.occurrence.dueDate.month,
                                      row.occurrence.dueDate.day,
                                    ),
                                  ),
                                ),
                                style: text.bodySmall?.copyWith(color: c.ink2),
                              ),
                            ],
                          ),
                        ],
                      ),
                    ),
                    Text(
                      money(row.occurrence.expectedAmount),
                      textDirection: context.amountDirection,
                      style: text.titleSmall?.copyWith(
                        fontFeatures: const [FontFeature.tabularFigures()],
                      ),
                    ),
                  ],
                ),
              ),
        ],
        Align(
          alignment: AlignmentDirectional.centerStart,
          child: TextButton(onPressed: onAll, child: Text(l.budget_bills_all)),
        ),
      ],
    );
  }
}
