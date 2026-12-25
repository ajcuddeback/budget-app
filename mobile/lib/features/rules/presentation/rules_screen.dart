import 'dart:async';

import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/rules/data/rules.dart';
import 'package:budget_owl/features/rules/presentation/rule_sheet.dart';
import 'package:budget_owl/shared/widgets/grouped_row.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart' show Bidi;
import 'package:material_ui/material_ui.dart';

/// Opens the Rules screen from Categories. [draft] opens the add sheet on top, filled in, as
/// "Create a rule" on a transaction does.
Future<void> showRulesScreen(BuildContext context, {RuleDraft? draft}) =>
    Navigator.of(context).push<void>(MaterialPageRoute(builder: (_) => RulesScreen(draft: draft)));

/// The household's rules (transaction-rules.md, UI): in the order they are tried, each row's
/// actions behind a tap — Move up, Move down, Edit, Apply to past rows, Delete. A `VIEWER` sees the
/// list and no write control; the server refuses one regardless.
class RulesScreen extends ConsumerStatefulWidget {
  const RulesScreen({this.draft, super.key});

  final RuleDraft? draft;

  @override
  ConsumerState<RulesScreen> createState() => _RulesScreenState();
}

enum _Action { up, down, edit, apply, delete }

class _RulesScreenState extends ConsumerState<RulesScreen> {
  String? _notice;
  String? _undoRun;
  String? _error;
  bool _busy = false;
  bool _draftOpened = false;

  void _clear() {
    _notice = null;
    _undoRun = null;
    _error = null;
  }

  Future<void> _act(Future<void> Function() action) async {
    if (_busy) return;
    setState(() {
      _clear();
      _busy = true;
    });
    try {
      await action();
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _open({Rule? editing, RuleDraft? draft}) async {
    setState(_clear);
    final categories = ref.read(categoriesProvider).data ?? const <Category>[];
    final accounts = ref.read(accountsProvider).data?.toList() ?? const <Account>[];
    final notice = await showRuleSheet(
      context,
      categories: categories,
      accounts: accounts,
      editing: editing,
      draft: draft,
    );
    if (notice != null && mounted) setState(() => _notice = notice);
  }

  Future<void> _apply(Rule rule) async {
    final l = context.l10n;
    final writer = ref.read(rulesWriterProvider);
    await _act(() async {
      final preview = await writer.previewApply(rule);
      if (!mounted) return;
      if (preview.count == 0) {
        setState(() => _notice = l.rules_applyNone);
        return;
      }
      final confirmed = await confirmAction(
        context,
        heading: l.rules_applyHeading,
        message: [
          l.rules_applyMessage('${preview.count}'),
          if (preview.more) l.rules_applyMore('${preview.limit}'),
          l.rules_applyHint,
        ].join('\n\n'),
        action: l.rules_applyConfirm,
      );
      if (!confirmed) return;
      final run = await writer.apply(rule);
      if (mounted) {
        setState(() {
          _notice = l.rules_applied('${run.filed}');
          _undoRun = run.filed > 0 ? run.runId : null;
        });
      }
    });
  }

  Future<void> _undo(String runId) async {
    final l = context.l10n;
    await _act(() async {
      final result = await ref.read(rulesWriterProvider).undo(runId);
      if (mounted) {
        setState(
          () => _notice = result.leftAlone > 0
              ? l.rules_undoneSome('${result.restored}', '${result.leftAlone}')
              : l.rules_undone('${result.restored}'),
        );
      }
    });
  }

  Future<void> _rowActions(Rule rule, List<Rule> all, int index) async {
    final l = context.l10n;
    final choice = await showRowActions<_Action>(
      context,
      title: '${context.message(matchKindKey(rule.matchKind))} ${rule.matchText}',
      online: canWriteNow(ref),
      actions: [
        if (index > 0) RowAction(_Action.up, Icons.arrow_upward, l.rules_moveUp),
        if (index < all.length - 1) RowAction(_Action.down, Icons.arrow_downward, l.rules_moveDown),
        RowAction(_Action.edit, Icons.edit_outlined, l.rules_edit),
        RowAction(_Action.apply, Icons.playlist_add_check, l.rules_apply),
        RowAction(_Action.delete, Icons.delete_outline, l.rules_remove, danger: true),
      ],
    );
    if (choice == null || !mounted) return;
    final writer = ref.read(rulesWriterProvider);
    switch (choice) {
      case _Action.up:
        await _act(() => writer.reorder(movedIds(all, index, -1)));
      case _Action.down:
        await _act(() => writer.reorder(movedIds(all, index, 1)));
      case _Action.edit:
        await _open(editing: rule);
      case _Action.apply:
        await _apply(rule);
      case _Action.delete:
        final confirmed = await confirmAction(
          context,
          heading: l.rules_removeHeading,
          message: l.rules_removeMessage,
          action: l.rules_remove,
          destructive: true,
        );
        if (confirmed) {
          await _act(() async {
            await writer.remove(rule);
            if (mounted) setState(() => _notice = l.rules_removed);
          });
        }
    }
  }

  List<RowLine> _lines(BuildContext context, Rule rule, String currency) {
    final l = context.l10n;
    String money(String amount) => context.money(Money.fromWire(amount, currency));
    final min = rule.amountMin;
    final max = rule.amountMax;
    final run = rule.lastRun;
    return [
      if (rule.categoryName case final category?) RowLine(l.rules_filesUnder(category)),
      if (rule.categoryArchived) RowLine(l.rules_categoryArchived, emphasis: true),
      if (rule.renameTo case final name?) RowLine('${l.rules_renamesTo} $name'),
      if (rule.investmentName case final name?) RowLine(l.rules_movesTo(name)),
      if (rule.accountId != null) RowLine(l.rules_onlyInAccount(rule.accountName ?? '')),
      if (min != null && max != null)
        RowLine(l.rules_between(money(min), money(max)))
      else if (min != null)
        RowLine(l.rules_atLeast(money(min)))
      else if (max != null)
        RowLine(l.rules_atMost(money(max))),
      if (run != null)
        RowLine(
          l.rules_lastRun(
            '${run.filed}',
            context.date(CalendarDate.parse(run.createdAt.substring(0, 10))),
          ),
        ),
    ];
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final membership = ref.watch(signedInProvider)?.membership;
    final canWrite = membership?.role.canWrite ?? false;
    final currency = membership?.baseCurrency ?? 'USD';
    final online = canWriteNow(ref);
    final snapshot = ref.watch(rulesProvider);
    // Read here so the sheet has them at once; their own screens keep them fresh.
    ref
      ..watch(categoriesProvider)
      ..watch(accountsProvider);
    final draft = widget.draft;
    if (draft != null && !_draftOpened && canWrite && snapshot.data != null) {
      _draftOpened = true;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) unawaited(_open(draft: draft));
      });
    }
    final notice = _notice;
    final error = _error;
    final undo = _undoRun;

    return Screen(
      title: l.rules_title,
      leading: IconButton(
        tooltip: l.rules_back,
        icon: const Icon(Icons.arrow_back),
        onPressed: () => Navigator.of(context).maybePop(),
      ),
      onRefresh: () => ref.read(rulesProvider.notifier).refresh(),
      actions: [
        if (canWrite)
          TextButton.icon(
            onPressed: online
                ? _open
                : () => setState(() {
                    _clear();
                    _error = writesOffNow(context, ref);
                  }),
            style: online ? null : TextButton.styleFrom(foregroundColor: c.muted),
            icon: const Icon(Icons.add),
            label: Text(l.rules_add),
          ),
      ],
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.rules_lede),
          if (notice != null) Gutter(child: NoticeBanner(text: notice, success: true)),
          if (undo != null)
            Gutter(
              child: Align(
                alignment: AlignmentDirectional.centerStart,
                child: OutlinedButton(
                  onPressed: _busy ? null : () => _undo(undo),
                  child: Text(l.rules_undo),
                ),
              ),
            ),
          if (error != null) Gutter(child: NoticeBanner(text: error)),
          SnapshotView<List<Rule>>(
            snapshot: snapshot,
            onRetry: () => ref.read(rulesProvider.notifier).refresh(),
            builder: (context, rules, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                Overline(l.rules_heading),
                if (rules.isEmpty) ...[
                  Lede(l.rules_empty),
                  if (!canWrite) Lede(l.rules_emptyReadOnly),
                ] else ...[
                  Lede(l.rules_orderNote),
                  for (var i = 0; i < rules.length; i++)
                    GroupedRow(
                      title:
                          '${context.message(matchKindKey(rules[i].matchKind))} '
                          '${rules[i].matchText}',
                      titleDirection: Bidi.detectRtlDirectionality(rules[i].matchText)
                          ? TextDirection.rtl
                          : null,
                      semanticLabel: [
                        '${context.message(matchKindKey(rules[i].matchKind))} ${rules[i].matchText}',
                        for (final line in _lines(context, rules[i], currency)) line.text,
                      ].join(', '),
                      lines: _lines(context, rules[i], currency),
                      first: i == 0,
                      last: i == rules.length - 1,
                      onTap: canWrite ? () => _rowActions(rules[i], rules, i) : null,
                    ),
                ],
                const SizedBox(height: SpaceTokens.s4),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
