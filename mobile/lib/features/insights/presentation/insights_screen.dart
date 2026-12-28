import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/storage/temp_files.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/cash_back.dart';
import 'package:budget_owl/features/insights/data/csv_export.dart';
import 'package:budget_owl/features/insights/data/reports_repository.dart';
import 'package:budget_owl/features/insights/domain/reports.dart';
import 'package:budget_owl/features/insights/presentation/cash_back_insight.dart';
import 'package:budget_owl/features/insights/presentation/income_chart.dart';
import 'package:budget_owl/features/tags/data/tags.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/bo_icons.g.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:decimal/decimal.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';

/// Insights: how the household's money moved over time (reporting.md).
///
/// Three reads of the two reports: the range by month, this month by category, and the last
/// complete month by category for the comparison. **Every figure is the server's**; the one thing
/// the screen works out is a category's difference from the month before, exactly, from two server
/// figures. Each currency stands alone: nothing is converted or combined.
///
/// A `VIEWER` sees exactly what an `OWNER` sees: there is no write control here to hide. The CSV
/// export is a read, offered to everyone, through the share sheet (mobile-app.md, Screens).
class InsightsScreen extends ConsumerStatefulWidget {
  const InsightsScreen({super.key});

  @override
  ConsumerState<InsightsScreen> createState() => _InsightsScreenState();
}

class _InsightsScreenState extends ConsumerState<InsightsScreen> {
  RangeMonths _range = RangeMonths.twelve;
  String? _currency;

  /// The one tag the reports count, or null for every transaction (#96).
  String? _tagId;
  bool _showAll = false;
  final Set<String> _expanded = {};
  ReportName? _exporting;
  Object? _exportError;

  @override
  void initState() {
    super.initState();
    // A shared export's platform copy is left for the app that received it; by the time the
    // person is back here it has had its chance to read it (csv_export.dart).
    unawaited(_sweep());
  }

  Future<void> _sweep() async {
    try {
      final temporary = await ref.read(temporaryDirectoryProvider.future);
      await ref.read(fileSharerProvider).sweep(temporary);
    } on Object {
      // Nowhere to sweep: the next export sweeps again.
    }
  }

  DateTime get _today => ref.read(clockProvider)();

  ReportRange get _rangeQuery {
    final months = lastMonths(_range, _today);
    return (from: months.from, to: months.to, tagId: _tagId);
  }

  String get _thisMonth => periodOf(_today);

  ReportMonth get _monthQuery => (month: _thisMonth, tagId: _tagId);

  ReportMonth get _comparedQuery => (month: lastCompleteMonth(_today), tagId: _tagId);

  Future<void> _export(BuildContext anchor, ReportName report, String from, String to) async {
    if (_exporting != null) return;
    final box = anchor.findRenderObject();
    final origin = box is RenderBox && box.hasSize
        ? box.localToGlobal(Offset.zero) & box.size
        : null;
    setState(() {
      _exporting = report;
      _exportError = null;
    });
    try {
      await ref
          .read(csvExporterProvider)
          .export(report, from: from, to: to, tagId: _tagId, origin: origin);
    } on Object catch (error) {
      if (mounted) setState(() => _exportError = error);
    } finally {
      if (mounted) setState(() => _exporting = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final income = ref.watch(incomeAndSpendingProvider(_rangeQuery));
    final spending = ref.watch(spendingByCategoryProvider(_monthQuery));
    final compared = ref.watch(spendingByCategoryProvider(_comparedQuery));
    return Screen(
      title: l.insights_title,
      onRefresh: () => Future.wait([
        ref.read(incomeAndSpendingProvider(_rangeQuery).notifier).refresh(),
        ref.read(spendingByCategoryProvider(_monthQuery).notifier).refresh(),
        ref.read(spendingByCategoryProvider(_comparedQuery).notifier).refresh(),
        ref.read(cashBackReportProvider.notifier).refresh(),
      ]),
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.insights_lede),
          _rangeChoice(context),
          if (_exportError != null)
            Gutter(
              child: NoticeBanner(
                icon: Icons.error_outline,
                text: switch (_exportError) {
                  final AppError error => context.errorMessage(error),
                  _ => l.insights_shareFailed,
                },
              ),
            ),
          _tagChoice(context),
          SnapshotView<IncomeAndSpending>(
            snapshot: income,
            onRetry: () => ref.read(incomeAndSpendingProvider(_rangeQuery).notifier).refresh(),
            builder: (context, report, stale) {
              final currency = report.of(_currency ?? '') == null
                  ? report.baseCurrency
                  : _currency!;
              final figures = report.of(currency);
              final empty = figures == null || figures.transactionCount == 0;
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  ?(stale == null ? null : Gutter(child: stale)),
                  if (report.currencies.length > 1) _currencySwitch(context, report, currency),
                  if (empty)
                    _Card(children: [_Note(l.insights_empty)])
                  else ...[
                    _TileGrid(
                      tiles: _tiles(context, figures, spending.data?.of(currency), spending.data),
                    ),
                    _chartCard(context, report, figures),
                    _whereCard(context, spending, currency),
                    ?_comparedCard(context, compared.data, currency),
                  ],
                  const CashBackInsight(),
                ],
              );
            },
          ),
        ],
      ),
    );
  }

  /// **6 months** / **12 months**: a range asks report 1 again and saves nothing.
  Widget _rangeChoice(BuildContext context) {
    final l = context.l10n;
    return Gutter(
      child: Semantics(
        label: l.insights_range_label,
        container: true,
        child: SegmentedButton<RangeMonths>(
          showSelectedIcon: false,
          segments: [
            for (final option in RangeMonths.values)
              ButtonSegment(
                value: option,
                label: Text(switch (option) {
                  RangeMonths.six => l.insights_range_6,
                  RangeMonths.twelve => l.insights_range_12,
                }),
              ),
          ],
          selected: {_range},
          onSelectionChanged: (chosen) => setState(() => _range = chosen.single),
        ),
      ),
    );
  }

  /// **Tag**: every report then counts only that tag's rows. Offered once the server has listed
  /// some; an older one has none.
  Widget _tagChoice(BuildContext context) {
    final l = context.l10n;
    final tags = ref.watch(tagsProvider).data?.tags ?? const <HouseholdTag>[];
    final chosen = tags.any((tag) => tag.id == _tagId) ? _tagId : null;
    if (tags.isEmpty) return const SizedBox.shrink();
    return Gutter(
      child: DropdownButtonFormField<String?>(
        key: ValueKey('insights-tag-$chosen'),
        initialValue: chosen,
        isExpanded: true,
        decoration: InputDecoration(
          labelText: l.insights_tag_label,
          helperText: chosen == null
              ? null
              : l.insights_tag_note(tags.firstWhere((tag) => tag.id == chosen).name),
        ),
        items: [
          DropdownMenuItem<String?>(child: Text(l.insights_tag_all)),
          for (final tag in tags) DropdownMenuItem<String?>(value: tag.id, child: Text(tag.name)),
        ],
        onChanged: (id) => setState(() {
          _tagId = id;
          _showAll = false;
          _expanded.clear();
        }),
      ),
    );
  }

  Widget _currencySwitch(BuildContext context, IncomeAndSpending report, String currency) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    return Gutter(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(l.insights_currency_label, style: text.titleSmall),
          Wrap(
            spacing: SpaceTokens.s2,
            children: [
              for (final c in report.currencies)
                ChoiceChip(
                  label: Text(c.currency),
                  selected: c.currency == currency,
                  showCheckmark: false,
                  onSelected: (_) => setState(() => _currency = c.currency),
                ),
            ],
          ),
          Text(
            l.insights_currency_note,
            style: text.bodySmall?.copyWith(color: context.colors.muted),
          ),
        ],
      ),
    );
  }

  // ------------------------------------------------------------------------------------ tiles

  /// One figure each, all the server's. The two averages appear only once the server sends them
  /// (API gap 9): the screen never averages a figure itself.
  List<_Tile> _tiles(
    BuildContext context,
    CurrencyIncome figures,
    CurrencySpending? month,
    SpendingByCategory? report,
  ) {
    final l = context.l10n;
    final words = InsightWords(context);
    final over = words.overMonths(figures.completeMonths);
    return [
      if (figures.averageSpending case final spent?)
        _Tile(label: l.insights_tile_spent, figure: words.money(spent), note: over),
      if (figures.averageIncome case final income?)
        _Tile(label: l.insights_tile_income, figure: words.money(income), note: over),
      if (figures.averageKept case final kept?)
        _Tile(label: l.insights_tile_kept, figure: words.money(kept), note: over),
      if (month != null && report != null)
        _Tile(
          label: l.insights_tile_soFar(words.monthName(report.from)),
          figure: words.money(month.spending),
          note: l.insights_tile_soFarBefore(
            words.monthName(report.comparedFrom),
            words.money(month.comparedSpending),
          ),
        ),
    ];
  }

  // ------------------------------------------------------------------- coming in, going out

  Widget _chartCard(BuildContext context, IncomeAndSpending report, CurrencyIncome figures) {
    final l = context.l10n;
    final words = InsightWords(context);
    final months = figures.months;
    final unfinished = unfinishedMonth(months);
    return PlanCard(
      title: l.insights_chart_heading,
      children: [
        IncomeChart(months: months, labelOf: words.monthLetter),
        const SizedBox(height: SpaceTokens.s3),
        _Legend(unfinished: unfinished == null ? null : words.monthName(unfinished)),
        if (months.any((m) => m.spending.isNegative)) _Note(l.insights_chart_negative),
        _FiguresTable(
          months: months,
          words: words,
          caption: l.insights_figures_caption(
            words.range(report.from, report.to),
            figures.currency,
          ),
          export: _exportButton(
            l.insights_downloadIncome,
            ReportName.incomeAndSpending,
            report.from,
            report.to,
          ),
        ),
      ],
    );
  }

  // ------------------------------------------------------------------------ where it went

  Widget _whereCard(BuildContext context, Snapshot<SpendingByCategory> snapshot, String currency) {
    final l = context.l10n;
    final words = InsightWords(context);
    final month = words.monthName(_thisMonth);
    return PlanCard(
      title: l.insights_where_heading(month),
      children: [
        SnapshotView<SpendingByCategory>(
          snapshot: snapshot,
          onRetry: () => ref.read(spendingByCategoryProvider(_monthQuery).notifier).refresh(),
          builder: (context, report, stale) {
            final figures = report.of(currency);
            final rows = figures?.categories ?? const <CategorySpending>[];
            if (figures == null || (rows.isEmpty && figures.uncategorisedCount == 0)) {
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [?stale, _Note(l.insights_where_nothing(month))],
              );
            }
            final visible = _showAll ? rows : rows.take(visibleCategories).toList();
            final hidden = rows.length - visibleCategories;
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ?stale,
                for (final row in visible)
                  _CategoryRow(
                    row: row,
                    words: words,
                    expanded: _expanded.contains(row.categoryId),
                    onToggle: () => setState(() {
                      if (!_expanded.remove(row.categoryId)) _expanded.add(row.categoryId);
                    }),
                  ),
                if (hidden > 0)
                  _Link(
                    _showAll
                        ? l.insights_where_showFewer
                        : l.insights_where_showAll(words.count(rows.length)),
                    () => setState(() => _showAll = !_showAll),
                  ),
                if (figures.uncategorisedCount > 0)
                  _Link(
                    l.insights_where_uncategorised(words.money(figures.uncategorisedSpending)),
                    () => context.go('/transactions'),
                  ),
                _exportButton(
                  l.insights_downloadWhere(month),
                  ReportName.spendingByCategory,
                  _thisMonth,
                  _thisMonth,
                ),
              ],
            );
          },
        ),
      ],
    );
  }

  // ---------------------------------------------------------- compared with the month before

  /// The last complete month against the one before; never the month in progress.
  Widget? _comparedCard(BuildContext context, SpendingByCategory? report, String currency) {
    final rows = comparedRows(report, currency, _today);
    if (rows == null) return null;
    final l = context.l10n;
    final words = InsightWords(context);
    final before = words.monthName(shiftPeriod(lastCompleteMonth(_today), -1));
    return PlanCard(
      title: l.insights_compared_heading(before),
      children: [
        for (final row in rows)
          _ComparedLine(
            name: row.name,
            icon: switch (row.movement) {
              Movement.less => BoIcons.downLeft,
              Movement.more => BoIcons.upRight,
              Movement.same => BoIcons.check,
            },
            said: switch (row.movement) {
              Movement.same => l.insights_compared_same(before),
              Movement.less => l.insights_compared_less(words.money(row.difference), before),
              Movement.more => l.insights_compared_more(words.money(row.difference), before),
            },
            figure: words.money(row.spending),
          ),
      ],
    );
  }

  Widget _exportButton(String what, ReportName report, String from, String to) => Builder(
    builder: (anchor) {
      final l = anchor.l10n;
      final busy = _exporting == report;
      return Padding(
        padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
        child: Align(
          alignment: AlignmentDirectional.centerStart,
          child: Semantics(
            label: '${busy ? l.insights_downloading : l.insights_download} $what',
            button: true,
            excludeSemantics: true,
            child: OutlinedButton.icon(
              onPressed: _exporting == null ? () => _export(anchor, report, from, to) : null,
              icon: const Icon(Icons.ios_share),
              label: Text(busy ? l.insights_downloading : l.insights_download),
            ),
          ),
        ),
      );
    },
  );
}

/// Every sentence Insights shows, from the web's keys, with the server's figures.
final class InsightWords {
  InsightWords(BuildContext context) : l = context.l10n, locale = context.localeName;

  InsightWords.of(this.l, this.locale);

  final AppLocalizations l;
  final String locale;

  DateTime _at(String period) =>
      DateTime.utc(int.parse(period.substring(0, 4)), int.parse(period.substring(5, 7)));

  /// "August 2026".
  String month(String period) => DateFormat.yMMMM(locale).format(_at(period));

  /// "August": a month of this year or last, named as the screen reads.
  String monthName(String period) => DateFormat.MMMM(locale).format(_at(period));

  /// "Aug": under a bar pair.
  String monthLetter(String period) => DateFormat.MMM(locale).format(_at(period));

  /// "Aug 2026".
  String monthShort(String period) => DateFormat.yMMM(locale).format(_at(period));

  /// "Sep 2025 – Aug 2026": month and year, never two days of the month.
  String range(String from, String to) => l.insights_monthRange(monthShort(from), monthShort(to));

  String money(Money value) => formatMoney(value, locale);

  String count(int value) => NumberFormat.decimalPattern(locale).format(value);

  /// "Over 11 full months".
  String overMonths(int months) =>
      months == 1 ? l.insights_tile_overOne : l.insights_tile_over(count(months));

  /// A server ratio as a whole percentage. The ratio is rounded in [Decimal]; only the whole
  /// percentage reaches the formatter.
  String percent(Decimal ratio) {
    final whole = (ratio.abs() * Decimal.fromInt(100)).round().toBigInt().toInt();
    return NumberFormat.percentPattern(locale).format(whole / 100);
  }
}

/// The share of a row as a whole number of ten-thousandths, for a flex factor: decided in
/// [Decimal] from the server's own ratio, never from amounts.
int shareFlex(Decimal share) {
  final whole = (share * Decimal.fromInt(10000)).round().toBigInt().toInt();
  return whole.clamp(0, 10000);
}

/// The tiles two to a row when two fit at this width and text size, one under another when they
/// do not (a narrow phone, or large text). The same rule as the web's `.tiles` grid: a tile needs
/// at least [minTileWidth] logical pixels, scaled with the text.
class _TileGrid extends StatelessWidget {
  const _TileGrid({required this.tiles});

  final List<_Tile> tiles;

  /// 10 rem, the web's `minmax(min(10rem, 100%), 1fr)`.
  static const double minTileWidth = 160;

  @override
  Widget build(BuildContext context) {
    if (tiles.isEmpty) return const SizedBox.shrink();
    final scale = MediaQuery.textScalerOf(context).scale(1);
    return Gutter(
      child: LayoutBuilder(
        builder: (context, constraints) {
          final each = (constraints.maxWidth - SpaceTokens.s4) / 2;
          final paired = each >= minTileWidth * scale;
          if (!paired) {
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              spacing: SpaceTokens.s4,
              children: tiles,
            );
          }
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: SpaceTokens.s4,
            children: [
              for (var i = 0; i < tiles.length; i += 2)
                IntrinsicHeight(
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    spacing: SpaceTokens.s4,
                    children: [
                      Expanded(child: tiles[i]),
                      if (i + 1 < tiles.length) Expanded(child: tiles[i + 1]),
                    ],
                  ),
                ),
            ],
          );
        },
      ),
    );
  }
}

class _Tile extends StatelessWidget {
  const _Tile({required this.label, required this.figure, required this.note});

  final String label;
  final String figure;
  final String note;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final muted = context.colors.ink2;
    return Card(
      margin: EdgeInsetsDirectional.zero,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: SpaceTokens.s1,
          children: [
            Text(label, style: text.labelLarge?.copyWith(color: muted)),
            // A figure is one word: shrink a very long one rather than cut it off.
            FittedBox(
              fit: BoxFit.scaleDown,
              alignment: AlignmentDirectional.centerStart,
              child: Text(
                figure,
                textDirection: context.amountDirection,
                style: text.headlineSmall,
              ),
            ),
            Text(note, style: text.bodySmall?.copyWith(color: muted)),
          ],
        ),
      ),
    );
  }
}

/// A category: where its icon goes, the name, the server's share, the figure, and a bar.
class _CategoryRow extends StatelessWidget {
  const _CategoryRow({
    required this.row,
    required this.words,
    required this.expanded,
    required this.onToggle,
  });

  final CategorySpending row;
  final InsightWords words;
  final bool expanded;
  final VoidCallback onToggle;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final share = row.share;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          _Line(
            row: row,
            words: words,
            share: share == null ? null : words.percent(share),
            marked: true,
          ),
          if (share != null && share.sign > 0)
            Padding(
              padding: EdgeInsetsDirectional.only(
                start: MediaQuery.textScalerOf(context).scale(SizeTokens.avatarSm) + SpaceTokens.s3,
                top: SpaceTokens.s1,
              ),
              child: ExcludeSemantics(child: _ShareBar(share: share)),
            ),
          if (row.children.isNotEmpty) ...[
            Align(
              alignment: AlignmentDirectional.centerStart,
              child: TextButton(
                onPressed: onToggle,
                child: Text(
                  expanded
                      ? l.insights_where_hideChildren(row.name)
                      : l.insights_where_showChildren(row.name),
                ),
              ),
            ),
            if (expanded)
              Padding(
                padding: EdgeInsetsDirectional.only(
                  start:
                      MediaQuery.textScalerOf(context).scale(SizeTokens.avatarSm) + SpaceTokens.s3,
                ),
                child: Column(
                  children: [for (final child in row.children) _Line(row: child, words: words)],
                ),
              ),
          ],
        ],
      ),
    );
  }
}

/// The row's share, as a filled track: a picture of the percentage beside it.
class _ShareBar extends StatelessWidget {
  const _ShareBar({required this.share});

  final Decimal share;

  @override
  Widget build(BuildContext context) {
    final filled = shareFlex(share);
    return ClipRRect(
      borderRadius: BorderRadius.circular(RadiusTokens.pill),
      child: SizedBox(
        height: SpaceTokens.s1,
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (filled > 0)
              Expanded(
                flex: filled,
                child: ColoredBox(color: context.colors.chart1),
              ),
            if (filled < 10000)
              Expanded(
                flex: 10000 - filled,
                child: ColoredBox(color: context.colors.barTrack),
              ),
          ],
        ),
      ),
    );
  }
}

/// The name, the share and the figure, wrapping at large text rather than squeezing.
class _Line extends StatelessWidget {
  const _Line({required this.row, required this.words, this.share, this.marked = false});

  final CategorySpending row;
  final InsightWords words;
  final String? share;

  /// A top-level row carries the category's mark; a child row sits indented under it.
  final bool marked;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    final muted = context.colors.ink2;
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1),
      child: Row(
        children: [
          if (marked) ...[
            PayeeAvatar(name: row.name, category: row.name, size: AvatarSize.sm),
            const SizedBox(width: SpaceTokens.s3),
          ],
          Expanded(
            child: Wrap(
              spacing: SpaceTokens.s2,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Text(row.name, style: text.bodyLarge?.copyWith(fontWeight: FontWeight.w700)),
                if (row.archived)
                  Text(
                    '(${context.l10n.insights_where_archived})',
                    style: text.bodySmall?.copyWith(color: muted),
                  ),
              ],
            ),
          ),
          if (share != null) ...[
            const SizedBox(width: SpaceTokens.s2),
            Text(share!, style: text.bodySmall?.copyWith(color: muted)),
          ],
          const SizedBox(width: SpaceTokens.s2),
          Text(
            words.money(row.spending),
            textDirection: context.amountDirection,
            style: text.bodyLarge?.copyWith(fontWeight: FontWeight.w700),
          ),
        ],
      ),
    );
  }
}

/// A category of the last complete month against the one before.
class _ComparedLine extends StatelessWidget {
  const _ComparedLine({
    required this.name,
    required this.icon,
    required this.said,
    required this.figure,
  });

  final String name;
  final BoIcons icon;
  final String said;
  final String figure;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Container(
      decoration: BoxDecoration(
        border: BorderDirectional(bottom: BorderSide(color: context.colors.divider)),
      ),
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s2),
      child: Row(
        children: [
          PayeeAvatar(name: name, icon: icon, size: AvatarSize.sm),
          const SizedBox(width: SpaceTokens.s3),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(name, style: text.bodyLarge?.copyWith(fontWeight: FontWeight.w700)),
                Text(said, style: text.bodySmall?.copyWith(color: context.colors.ink2)),
              ],
            ),
          ),
          const SizedBox(width: SpaceTokens.s2),
          Text(figure, textDirection: context.amountDirection, style: text.bodyLarge),
        ],
      ),
    );
  }
}

/// Coming in · Going out, and which month is not finished yet. Words as well as colour.
class _Legend extends StatelessWidget {
  const _Legend({required this.unfinished});

  final String? unfinished;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme.bodySmall;
    Widget key(String label, Color colour) => Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        ExcludeSemantics(
          child: Container(
            width: SpaceTokens.s3,
            height: SpaceTokens.s3,
            decoration: BoxDecoration(
              color: colour,
              borderRadius: BorderRadius.circular(RadiusTokens.xs),
            ),
          ),
        ),
        const SizedBox(width: SpaceTokens.s2),
        Text(label, style: text),
      ],
    );
    return Wrap(
      spacing: SpaceTokens.s4,
      runSpacing: SpaceTokens.s2,
      children: [
        key(l.insights_legend_income, context.colors.chart1),
        key(l.insights_legend_spending, context.colors.chart2),
        if (unfinished case final month?)
          Text(
            l.insights_chart_unfinished(month),
            style: text?.copyWith(color: context.colors.ink2),
          ),
      ],
    );
  }
}

/// "Show as a table": exactly the CSV's rows. On a phone each month is a block of labelled
/// figures rather than a table that scrolls sideways.
class _FiguresTable extends StatelessWidget {
  const _FiguresTable({
    required this.months,
    required this.words,
    required this.caption,
    required this.export,
  });

  final List<MonthFigures> months;
  final InsightWords words;
  final String caption;
  final Widget export;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    Widget figure(String label, Money value) => Padding(
      padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1 / 2),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            child: Text(label, style: text.bodySmall?.copyWith(color: context.colors.muted)),
          ),
          Text(words.money(value), textDirection: context.amountDirection, style: text.bodyMedium),
        ],
      ),
    );
    return Theme(
      data: Theme.of(context).copyWith(dividerColor: _noHairline(context)),
      child: ExpansionTile(
        tilePadding: EdgeInsetsDirectional.zero,
        childrenPadding: EdgeInsetsDirectional.zero,
        title: Text(l.insights_figures_show, style: text.titleSmall),
        children: [
          Text(caption, style: text.bodySmall?.copyWith(color: context.colors.muted)),
          for (final month in months)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
              child: Semantics(
                container: true,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Semantics(
                      header: true,
                      child: Text(
                        month.complete
                            ? words.month(month.period)
                            : l.insights_soFar(words.month(month.period)),
                        style: text.titleSmall,
                      ),
                    ),
                    figure(l.insights_figures_income, month.income),
                    figure(l.insights_figures_spending, month.spending),
                    figure(l.insights_figures_uncategorisedIn, month.uncategorisedIn),
                    figure(l.insights_figures_uncategorisedOut, month.uncategorisedOut),
                    figure(l.insights_figures_kept, month.kept),
                  ],
                ),
              ),
            ),
          export,
        ],
      ),
    );
  }
}

/// The divider an expansion tile draws, as the ground it sits on: no hairlines around the
/// disclosure, from the theme rather than a literal.
Color _noHairline(BuildContext context) => context.colors.card.withAlpha(0);

class _Card extends StatelessWidget {
  const _Card({required this.children});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) => Gutter(
    child: Card(
      margin: EdgeInsetsDirectional.zero,
      child: Padding(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: SpaceTokens.s1,
          children: children,
        ),
      ),
    ),
  );
}

class _Note extends StatelessWidget {
  const _Note(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s1),
    child: Text(text, style: Theme.of(context).textTheme.bodyMedium),
  );
}

class _Link extends StatelessWidget {
  const _Link(this.label, this.onPressed);

  final String label;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) => Align(
    alignment: AlignmentDirectional.centerStart,
    child: TextButton(onPressed: onPressed, child: Text(label)),
  );
}
