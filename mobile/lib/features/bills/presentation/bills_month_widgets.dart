import 'dart:math' as math;

import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/domain/bills_month.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/grouped_row.dart' show WordsBesideFigure;
import 'package:budget_owl/shared/widgets/parts_bar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show DateFormat, NumberFormat;
import 'package:material_ui/material_ui.dart';

/// The pieces the redesigned Bills & income tab is laid out from (bills-and-income.md,
/// *Redesign (A)*): the figure tiles, a month row with its date block and its one action, a
/// section's loading shape and its failure, and the per-row *More* sheet's parts. Presentational:
/// the screen passes words and figures already translated and formatted, and owns every request.

/// Past this text scale the tiles stack one a line and a row's figure moves under its words.
bool largeText(BuildContext context) => MediaQuery.textScalerOf(context).scale(10) > 15;

/// One figure tile: its label, the server's figure, and the line under it.
class FigureTile extends StatelessWidget {
  const FigureTile({required this.label, required this.figure, this.note, this.alert, super.key});

  final String label;

  /// Already formatted, in the language's direction.
  final String figure;
  final String? note;

  /// *"$132.00 overdue"*: words, the alert icon and the negative colour together.
  final String? alert;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Card(
      margin: EdgeInsetsDirectional.zero,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: SpaceTokens.s1,
          children: [
            Text(
              label,
              style: typeface(
                size: TypeScaleTokens.small,
                weight: WeightTokens.medium,
                color: c.ink2,
              ),
            ),
            // A lone figure, so the display face (design/README.md, Type).
            Text(
              figure,
              textDirection: context.amountDirection,
              style: text.headlineMedium?.copyWith(
                fontFeatures: const [FontFeature.tabularFigures()],
              ),
            ),
            if (note case final line?) Text(line, style: text.bodySmall?.copyWith(color: c.ink3)),
            if (alert case final line?)
              Row(
                spacing: SpaceTokens.s1,
                children: [
                  BoIcon(
                    BoIcons.alert,
                    size: MediaQuery.textScalerOf(context).scale(SizeTokens.chipIcon),
                    color: c.negative,
                  ),
                  Flexible(
                    child: Text(
                      line,
                      style: text.bodySmall?.copyWith(
                        color: c.negative,
                        fontWeight: const FontWeight(WeightTokens.bold),
                      ),
                    ),
                  ),
                ],
              ),
          ],
        ),
      ),
    );
  }
}

/// The tiles in pairs, the wide one across the next line; one a line at large text.
class TilePairs extends StatelessWidget {
  const TilePairs({required this.pair, this.wide, super.key});

  final List<Widget> pair;
  final Widget? wide;

  @override
  Widget build(BuildContext context) {
    final stacked = largeText(context);
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: SpaceTokens.s3,
        children: [
          if (stacked || pair.length < 2)
            ...pair
          else
            IntrinsicHeight(
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                spacing: SpaceTokens.s3,
                children: [for (final tile in pair) Expanded(child: tile)],
              ),
            ),
          ?wide,
        ],
      ),
    );
  }
}

/// *"10 / AUG"*: the day over the month, on the sunk ground. The date is said to a screen reader
/// in full, once.
class DateBlock extends StatelessWidget {
  const DateBlock(this.date, {super.key});

  final CalendarDate date;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final locale = context.localeName;
    final utc = DateTime.utc(date.year, date.month, date.day);
    final side = MediaQuery.textScalerOf(context).scale(SizeTokens.avatarMd);
    return Semantics(
      label: context.date(date),
      excludeSemantics: true,
      child: Container(
        constraints: BoxConstraints(minWidth: side, minHeight: side),
        padding: const EdgeInsetsDirectional.symmetric(
          horizontal: SpaceTokens.s1,
          vertical: SpaceTokens.s1,
        ),
        decoration: BoxDecoration(
          color: c.surfaceSunk,
          borderRadius: BorderRadius.circular(RadiusTokens.md),
        ),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Text(
              DateFormat.d(locale).format(utc),
              style: text.bodyLarge?.copyWith(
                fontWeight: const FontWeight(WeightTokens.bold),
                height: LeadingTokens.tight,
                fontFeatures: const [FontFeature.tabularFigures()],
              ),
            ),
            Text(
              DateFormat.MMM(locale).format(utc).toUpperCase(),
              style: text.labelSmall?.copyWith(color: c.ink2, height: LeadingTokens.tight),
            ),
          ],
        ),
      ),
    );
  }
}

/// One row of a section: an optional date block, the name and its one meta fact, the chips and
/// the figure at the end, then the row's one action and *More*. Past large text the end moves
/// under the words, and nothing clips.
class MonthRow extends StatelessWidget {
  const MonthRow({
    required this.title,
    required this.meta,
    required this.figure,
    this.date,
    this.chips = const [],
    this.figureNote,
    this.below = const [],
    this.action,
    this.onMore,
    this.moreLabel,
    this.busy = false,
    this.muted = false,
    super.key,
  });

  final String title;
  final String? meta;
  final Widget figure;
  final CalendarDate? date;
  final List<Widget> chips;

  /// *"Budgeted $45.00"* under a paid figure that differs, *"not counted this month"* under a
  /// skipped one.
  final String? figureNote;

  /// Anything under the meta line: the bill's Pay link.
  final List<Widget> below;

  /// The row's one control in the open: Mark paid, Received, Record a payment.
  final Widget? action;
  final VoidCallback? onMore;

  /// *"More for Gym"*: what a screen reader hears for *More*.
  final String? moreLabel;
  final bool busy;
  final bool muted;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final stacked = largeText(context);
    final words = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(title, style: text.titleSmall?.copyWith(color: muted ? c.ink2 : null)),
        if (meta case final line?) Text(line, style: text.bodySmall?.copyWith(color: c.ink2)),
        // Under the words, so a row with two chips keeps its name and figure on one line.
        if (chips.isNotEmpty)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s1),
            child: Wrap(spacing: SpaceTokens.s1, runSpacing: SpaceTokens.s1, children: chips),
          ),
        ...below,
      ],
    );
    final end = Column(
      crossAxisAlignment: stacked ? CrossAxisAlignment.start : CrossAxisAlignment.end,
      mainAxisSize: MainAxisSize.min,
      children: [
        figure,
        if (figureNote case final line?)
          Text(
            line,
            textAlign: stacked ? TextAlign.start : TextAlign.end,
            style: text.labelSmall?.copyWith(color: c.ink2),
          ),
      ],
    );
    final body = stacked
        ? Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: SpaceTokens.s1,
            children: [words, end],
          )
        : WordsBesideFigure(
            words: words,
            figure: end,
            crossAxisAlignment: CrossAxisAlignment.start,
          );
    final more = onMore;
    final control = action;
    return Opacity(
      opacity: busy ? 0.6 : 1,
      child: Padding(
        padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                if (date case final day? when !stacked) ...[
                  DateBlock(day),
                  const SizedBox(width: SpaceTokens.s3),
                ],
                Expanded(child: body),
              ],
            ),
            if (control != null || more != null)
              Padding(
                padding: EdgeInsetsDirectional.only(
                  top: SpaceTokens.s1,
                  start: date == null || stacked
                      ? 0
                      : MediaQuery.textScalerOf(context).scale(SizeTokens.avatarMd) +
                            SpaceTokens.s3,
                ),
                child: Wrap(
                  alignment: WrapAlignment.spaceBetween,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s1,
                  children: [
                    if (more != null)
                      MoreButton(onPressed: busy ? null : more, label: moreLabel)
                    else
                      const SizedBox.shrink(),
                    ?control,
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// *More*: the row's corrections and facts, one tap away. Says *"More for Gym"* to a screen reader.
class MoreButton extends StatelessWidget {
  const MoreButton({required this.onPressed, this.label, super.key});

  final VoidCallback? onPressed;
  final String? label;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return TextButton.icon(
      onPressed: onPressed,
      style: TextButton.styleFrom(
        foregroundColor: c.ink2,
        minimumSize: const Size(SizeTokens.touchLg, SizeTokens.touchLg),
        padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s2),
      ),
      icon: BoIcon(
        BoIcons.more,
        size: MediaQuery.textScalerOf(context).scale(SizeTokens.chipIcon + SpaceTokens.s1),
      ),
      label: Text(context.l10n.bills_tab_more, semanticsLabel: label),
    );
  }
}

/// A row's one action with the name said after it: *"Mark paid Electricity"* to a screen reader.
class RowAction extends StatelessWidget {
  const RowAction({required this.label, required this.name, required this.onPressed, super.key});

  final String label;
  final String name;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) => FilledButton(
    onPressed: onPressed,
    child: Text(label, semanticsLabel: '$label $name'),
  );
}

/// A section's heading inside its card: the words, and a quiet count or a control beside them.
class SectionHead extends StatelessWidget {
  const SectionHead({required this.title, this.count, this.action, this.level = 2, super.key});

  final String title;
  final String? count;
  final Widget? action;

  /// 2 for a card's own heading; 3 for one inside it (*Paid*).
  final int level;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final c = context.colors;
    return Padding(
      padding: EdgeInsetsDirectional.only(top: level == 2 ? 0 : SpaceTokens.s4),
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: SpaceTokens.s2,
        runSpacing: SpaceTokens.s1,
        children: [
          Wrap(
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: SpaceTokens.s2,
            children: [
              Semantics(
                header: true,
                child: Text(title, style: level == 2 ? text.titleLarge : text.titleSmall),
              ),
              if (count case final said?)
                Text(said, style: text.bodySmall?.copyWith(color: c.ink2)),
            ],
          ),
          ?action,
        ],
      ),
    );
  }
}

/// A card on the screen's gutters holding one section's rows.
class SectionCard extends StatelessWidget {
  const SectionCard({required this.children, super.key});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.fromSTEB(
      SpaceTokens.s4,
      SpaceTokens.s2,
      SpaceTokens.s4,
      SpaceTokens.s2,
    ),
    child: Card(
      margin: EdgeInsetsDirectional.zero,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: children),
      ),
    ),
  );
}

/// Rows divided by hairlines.
List<Widget> dividedRows(BuildContext context, List<Widget> rows) => [
  for (var i = 0; i < rows.length; i++) ...[
    if (i > 0) Divider(height: 1, color: context.colors.line),
    rows[i],
  ],
];

/// A section that could not be read: the true message and its own *Try again*. The rest of the
/// page stays.
class SectionFailed extends StatelessWidget {
  const SectionFailed({
    required this.title,
    required this.message,
    required this.onRetry,
    super.key,
  });

  final String title;
  final String message;
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) => SectionCard(
    children: [
      SectionHead(title: title),
      const SizedBox(height: SpaceTokens.s2),
      NoticeBanner(text: message, icon: Icons.error_outline),
      const SizedBox(height: SpaceTokens.s2),
      Align(
        alignment: AlignmentDirectional.centerStart,
        child: OutlinedButton(onPressed: onRetry, child: Text(context.l10n.common_retry)),
      ),
    ],
  );
}

/// A section's shape while it loads: a heading bar and [rows] row shapes, so the page does not
/// jump when the rows arrive.
class SectionShape extends StatelessWidget {
  const SectionShape({this.rows = 3, this.tiles = false, super.key});

  final int rows;

  /// The tiles' shapes instead of a card's.
  final bool tiles;

  @override
  Widget build(BuildContext context) {
    final ground = context.colors.surfaceSunk;
    Widget bar(double widthFactor, double height) => FractionallySizedBox(
      alignment: AlignmentDirectional.centerStart,
      widthFactor: widthFactor,
      child: Container(
        height: height,
        decoration: BoxDecoration(
          color: ground,
          borderRadius: BorderRadius.circular(RadiusTokens.sm),
        ),
      ),
    );
    final shape = tiles
        ? TilePairs(
            pair: [
              bar(1, SpaceTokens.s14 + SpaceTokens.s8),
              bar(1, SpaceTokens.s14 + SpaceTokens.s8),
            ],
            wide: bar(1, SpaceTokens.s14 + SpaceTokens.s8),
          )
        : SectionCard(
            children: [
              bar(0.4, SpaceTokens.s5),
              for (var i = 0; i < rows; i++) ...[
                const SizedBox(height: SpaceTokens.s3),
                bar(1, SpaceTokens.s10),
              ],
            ],
          );
    return Semantics(
      label: context.l10n.common_loading,
      container: true,
      child: ExcludeSemantics(child: shape),
    );
  }
}

/// A fold: a line that opens and closes what is under it (*Retired income sources*).
class FoldLine extends StatefulWidget {
  const FoldLine({required this.title, required this.children, super.key});

  final String title;
  final List<Widget> children;

  @override
  State<FoldLine> createState() => _FoldLineState();
}

class _FoldLineState extends State<FoldLine> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Padding(
          padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
          child: Semantics(
            container: true,
            button: true,
            expanded: _open,
            child: InkWell(
              onTap: () => setState(() => _open = !_open),
              borderRadius: BorderRadius.circular(RadiusTokens.sm),
              child: ConstrainedBox(
                constraints: const BoxConstraints(minHeight: SizeTokens.touchLg),
                child: Row(
                  spacing: SpaceTokens.s2,
                  children: [
                    Transform.rotate(
                      angle: _open ? math.pi : 0,
                      child: BoIcon(BoIcons.chevD, size: SpaceTokens.s5, color: c.ink2),
                    ),
                    Expanded(
                      child: Text(widget.title, style: Theme.of(context).textTheme.titleSmall),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
        if (_open) ...widget.children,
      ],
    );
  }
}

/// One choice in a *More* sheet.
final class MoreChoice<T> {
  const MoreChoice(this.value, this.icon, this.label, {this.danger = false, this.writes = true});

  final T value;
  final BoIcons icon;
  final String label;
  final bool danger;

  /// False for a choice that sends nothing (Amount history): offered offline too.
  final bool writes;
}

/// A row's *More*: its heading, the facts, one line each, then its choices. Offline every choice
/// that writes is shown disabled with the note, so nothing is sent.
class MoreSheetBody<T> extends ConsumerWidget {
  const MoreSheetBody({
    required this.controller,
    required this.heading,
    required this.facts,
    required this.choices,
    this.extra = const [],
    super.key,
  });

  final ScrollController controller;
  final String heading;
  final List<String> facts;

  /// Anything between the facts and the choices: a mapping line with its Unmap.
  final List<Widget> extra;
  final List<MoreChoice<T>> choices;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final online = canWriteNow(ref);
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final writes = choices.any((choice) => choice.writes);
    return ListView(
      controller: controller,
      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s6),
      children: [
        // The drag handle's room.
        const SizedBox(height: SpaceTokens.s5),
        Gutter(
          child: Semantics(header: true, child: Text(heading, style: text.titleLarge)),
        ),
        for (final fact in facts)
          Padding(
            padding: const EdgeInsetsDirectional.symmetric(
              horizontal: SpaceTokens.s4,
              vertical: SpaceTokens.s1 / 2,
            ),
            child: Sentence(fact, style: text.bodyMedium?.copyWith(color: c.ink2)),
          ),
        ...extra,
        if (choices.isNotEmpty) ...[
          const SizedBox(height: SpaceTokens.s2),
          Divider(height: 1, color: c.line),
        ],
        for (final choice in choices)
          ListTile(
            enabled: online || !choice.writes,
            leading: BoIcon(
              choice.icon,
              size: SpaceTokens.s5,
              color: choice.danger ? c.negative : c.ink2,
            ),
            title: Text(choice.label, style: choice.danger ? TextStyle(color: c.negative) : null),
            onTap: () => Navigator.of(context).pop(choice.value),
          ),
        if (!online && writes) const Gutter(child: OfflineNote()),
      ],
    );
  }
}

/// *Paid so far* (0.9.1, the web's card at the top of the right column): one bar in three parts,
/// paid (`--chart-1`), overdue (`--negative`) and the rest still to pay (`--chart-3`), each a share
/// of the server's bill `total` ([paidShares]). Its key is written out — *"Paid: 4 of 8"*,
/// *"Overdue: $186.00"* (left out at zero, with the alert icon), *"Still to pay: $608.00"* — and the
/// bar is one image named in a sentence. Nothing is drawn for a month with no bills.
class PaidSoFarCard extends StatelessWidget {
  const PaidSoFarCard({required this.page, required this.month, super.key});

  final BillsPage page;

  /// The month's long name, *"August 2026"*.
  final String month;

  @override
  Widget build(BuildContext context) {
    final shares = paidShares(page);
    if (shares == null) return const SizedBox.shrink();
    final l = context.l10n;
    final c = context.colors;
    final numbers = NumberFormat.decimalPattern(context.localeName);
    final counted = billCounts(page.content);
    final paid = numbers.format(counted.paid);
    final count = numbers.format(counted.count);
    String money(String wire) => context.money(Money.fromWire(wire, page.currency));
    final outstanding = money(page.outstanding);
    final style = Theme.of(context).textTheme.bodySmall
        ?.copyWith(color: c.ink2, fontFeatures: const [FontFeature.tabularFigures()]);
    Widget keyed(Color color, String words, {bool alert = false}) => Row(
      mainAxisSize: MainAxisSize.min,
      spacing: SpaceTokens.s2,
      children: [
        BarKey(color),
        if (alert)
          BoIcon(
            BoIcons.alert,
            size: MediaQuery.textScalerOf(context).scale(SizeTokens.chipIcon),
            color: c.negative,
          ),
        Flexible(child: Text(words, style: style)),
      ],
    );
    return SectionCard(
      key: const Key('bills-paid-chart'),
      children: [
        SectionHead(title: l.bills_chart_heading),
        const SizedBox(height: SpaceTokens.s4),
        Semantics(
          container: true,
          image: true,
          label: l.bills_chart_label(paid, count, month, outstanding),
          child: PartsBar(
            pill: true,
            height: SpaceTokens.s4,
            parts: [
              (share: shares.paid, color: c.chart1, key: const Key('paid-part-paid')),
              (share: shares.overdue, color: c.negative, key: const Key('paid-part-overdue')),
              (share: shares.due, color: c.chart3, key: const Key('paid-part-due')),
            ],
          ),
        ),
        const SizedBox(height: SpaceTokens.s3),
        // The key repeats the label's words, so it is read once, through the bar's label.
        ExcludeSemantics(
          child: Wrap(
            spacing: SpaceTokens.s4,
            runSpacing: SpaceTokens.s2,
            children: [
              keyed(c.chart1, l.bills_chart_paid(paid, count)),
              if (!isZeroAmount(page.overdue))
                keyed(c.negative, l.bills_chart_overdue(money(page.overdue)), alert: true),
              keyed(c.chart3, l.bills_chart_due(outstanding)),
            ],
          ),
        ),
      ],
    );
  }
}
