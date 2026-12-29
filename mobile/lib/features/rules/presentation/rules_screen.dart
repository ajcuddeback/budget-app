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
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/rules/data/rules.dart';
import 'package:budget_owl/features/rules/presentation/rule_sheet.dart';
import 'package:budget_owl/features/rules/presentation/statement_name_sheet.dart';
import 'package:budget_owl/shared/widgets/grouped_row.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show Bidi;
import 'package:material_ui/material_ui.dart';

/// The Rules screen's place under More (#196): Categories' *Manage rules* and Household's *Rules*
/// open the same screen More lists, rather than a second copy pushed on top.
const rulesPath = '/more/rules';

/// Opens Rules from inside another screen of More.
void showRulesScreen(BuildContext context) => context.go(rulesPath);

/// Rules: every kind of automatic rule in one place (rules.md, #196), a section per kind shown when
/// it has something in it. *Give it a category* is transaction-rules.md's rules in the order they
/// are tried, each row's actions behind a tap — Move up, Move down, Edit, Apply to past rows,
/// Delete. *It pays a bill* is the bills' statement names, changed through the bill form's own
/// `PUT`. *Bank rows* is the remembered answers, taken back with *Ask again*. A `VIEWER` sees the
/// lists and no write control; the server refuses one regardless.
///
/// A server a release behind has no overview (404): the screen then shows the categorise rules
/// from `GET /api/rules` alone, as before.
class RulesScreen extends ConsumerStatefulWidget {
  const RulesScreen({this.draft, this.pushed = false, super.key});

  /// What "Create a rule" on a transaction fills in: the add sheet opens on top with it.
  final RuleDraft? draft;

  /// Pushed over another screen (a transaction's sheet) rather than opened from More: it then has
  /// a back arrow. More's children have none (mobile-app.md).
  final bool pushed;

  @override
  ConsumerState<RulesScreen> createState() => _RulesScreenState();
}

enum _Action { up, down, edit, apply, delete, askAgain }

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
      case _Action.askAgain:
        // A bank row's action, never offered on a categorise rule.
        return;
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

  Future<void> _billActions(BillRule name) async {
    final l = context.l10n;
    final choice = await showRowActions<_Action>(
      context,
      title: '${context.message(matchKindKey(name.matchKind))} ${name.matchText}',
      online: canWriteNow(ref),
      actions: [
        RowAction(_Action.edit, Icons.edit_outlined, l.rules_edit),
        RowAction(_Action.delete, Icons.delete_outline, l.rules_remove, danger: true),
      ],
    );
    if (choice == null || !mounted) return;
    if (choice == _Action.edit) {
      setState(_clear);
      final accounts = ref.read(accountsProvider).data?.toList() ?? const <Account>[];
      final notice = await showStatementNameSheet(context, name: name, accounts: accounts);
      if (notice != null && mounted) setState(() => _notice = notice);
      return;
    }
    final confirmed = await confirmAction(
      context,
      heading: l.rules_bill_removeHeading,
      message: l.rules_bill_removeMessage(name.billName),
      action: l.rules_remove,
      destructive: true,
    );
    if (!confirmed) return;
    await _act(() async {
      final removed = await ref
          .read(statementNamesWriterProvider)
          .rewriteOne(name.billId, name.id, null);
      if (mounted) setState(() => _notice = removed ? l.rules_bill_removed : l.rules_bill_gone);
    });
  }

  Future<void> _bankActions(BankRowRule row) async {
    final l = context.l10n;
    final choice = await showRowActions<_Action>(
      context,
      title: row.payeeName ?? l.rules_bank_noPayee,
      online: canWriteNow(ref),
      actions: [RowAction(_Action.askAgain, Icons.replay, l.rules_bank_askAgain)],
    );
    if (choice == null || !mounted) return;
    final confirmed = await confirmAction(
      context,
      heading: l.rules_bank_askAgainHeading,
      message: l.rules_bank_askAgainMessage,
      action: l.rules_bank_askAgain,
    );
    if (!confirmed) return;
    await _act(() async {
      await ref.read(bankPairsWriterProvider).forget(row.transactionId);
      if (mounted) setState(() => _notice = l.rules_bank_asked);
    });
  }

  /// *"Matched 4 rows in 90 days. Latest: Kroger, -$54.20, Dec 2"*, or that nothing did.
  String _recentLine(BuildContext context, RecentMatch recent, int days) {
    final l = context.l10n;
    final latest = recent.latest;
    if (recent.count == 0 || latest == null) return l.rules_recentNone('$days');
    final payee = latest.payee ?? l.rules_bank_noPayee;
    final amount = context.money(Money.fromWire(latest.amount, latest.currency));
    final date = context.date(CalendarDate.parse(latest.date));
    return recent.count == 1
        ? l.rules_recentOne('$days', payee, amount, date)
        : l.rules_recent('${recent.count}', '$days', payee, amount, date);
  }

  List<RowLine> _billLines(BuildContext context, BillRule name, int days) {
    final l = context.l10n;
    String money(String amount) => context.money(Money.fromWire(amount, name.currency));
    return [
      if (name.amountFrom == name.amountTo)
        RowLine(l.rules_bill_pays(name.billName, money(name.amountTo)))
      else
        RowLine(
          l.rules_bill_paysRange(name.billName, money(name.amountFrom), money(name.amountTo)),
        ),
      if (name.accountName case final account?) RowLine(l.rules_onlyInAccount(account)),
      // Rule 13: a card's bill is marked by the card payment, never by a name.
      if (name.paysACard)
        RowLine(l.rules_bill_byCard)
      else ...[
        RowLine(l.rules_bill_records),
        if (name.debtName case final debt?) RowLine(l.rules_bill_paysDown(debt)),
      ],
      if (name.remembered) RowLine(l.rules_bill_remembered),
      if (!name.billActive) RowLine(l.rules_bill_inactive, emphasis: true),
      RowLine(_recentLine(context, name.recent, days)),
    ];
  }

  List<RowLine> _bankLines(BuildContext context, BankRowRule row) {
    final l = context.l10n;
    return [
      RowLine(
        l.rules_bank_row(
          context.money(Money.fromWire(row.amount, row.currency)),
          context.date(CalendarDate.parse(row.date)),
          row.accountName,
        ),
      ),
      RowLine(row.answer == 'OUTSIDE' ? l.rules_bank_OUTSIDE : l.rules_bank_NONE),
    ];
  }

  TextDirection? _direction(String text) =>
      Bidi.detectRtlDirectionality(text) ? TextDirection.rtl : null;

  List<RowLine> _lines(
    BuildContext context,
    Rule rule,
    String currency, [
    RecentMatch? recent,
    int days = 90,
  ]) {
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
      if (recent != null) RowLine(_recentLine(context, recent, days)),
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
    final overview = ref.watch(rulesOverviewProvider);
    // A server a release behind has no overview: the categorise rules alone, as before.
    final behind = overview.data == null && overview.error?.status == 404;
    final Snapshot<RulesOverview> snapshot;
    if (behind) {
      final rules = ref.watch(rulesProvider);
      snapshot = Snapshot(
        data: rules.data == null ? null : RulesOverview.onlyCategorise(rules.data!),
        fetchedAt: rules.fetchedAt,
        loading: rules.loading,
        error: rules.error,
      );
    } else {
      snapshot = overview;
    }
    Future<void> refresh() => behind
        ? ref.read(rulesProvider.notifier).refresh()
        : ref.read(rulesOverviewProvider.notifier).refresh();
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
      leading: widget.pushed
          ? IconButton(
              tooltip: l.rules_back,
              icon: const Icon(Icons.arrow_back),
              onPressed: () => Navigator.of(context).maybePop(),
            )
          : null,
      onRefresh: refresh,
      actions: [
        if (canWrite)
          TextButton.icon(
            onPressed: online
                ? _open
                : () => setState(() {
                    _clear();
                    _error = writesOffNow(context, ref);
                  }),
            style: online ? null : TextButton.styleFrom(foregroundColor: c.ink2),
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
          SnapshotView<RulesOverview>(
            snapshot: snapshot,
            onRetry: refresh,
            builder: (context, found, stale) {
              final rules = found.categorise;
              final days = found.recentDays;
              return Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null) Gutter(child: stale),
                  if (found.isEmpty) ...[
                    Overline(l.rules_emptyHeading),
                    Lede(l.rules_emptyAll),
                    Lede(l.rules_emptyHow),
                    if (!canWrite) Lede(l.rules_emptyReadOnly),
                  ],
                  if (rules.isNotEmpty) ...[
                    Overline(l.rules_section_categorise),
                    Lede(l.rules_orderNote),
                    for (var i = 0; i < rules.length; i++)
                      Builder(
                        builder: (context) {
                          final lines = _lines(
                            context,
                            rules[i],
                            currency,
                            found.recent[rules[i].id],
                            days,
                          );
                          final title =
                              '${context.message(matchKindKey(rules[i].matchKind))} '
                              '${rules[i].matchText}';
                          return GroupedRow(
                            title: title,
                            titleDirection: _direction(rules[i].matchText),
                            semanticLabel: [title, for (final line in lines) line.text].join(', '),
                            lines: lines,
                            first: i == 0,
                            last: i == rules.length - 1,
                            onTap: canWrite ? () => _rowActions(rules[i], rules, i) : null,
                          );
                        },
                      ),
                  ],
                  if (found.bills.isNotEmpty) ...[
                    Overline(l.rules_section_bills),
                    Lede(l.rules_billsNote),
                    for (final (i, name) in found.bills.indexed)
                      Builder(
                        builder: (context) {
                          final lines = _billLines(context, name, days);
                          final title =
                              '${context.message(matchKindKey(name.matchKind))} ${name.matchText}';
                          return GroupedRow(
                            title: title,
                            titleDirection: _direction(name.matchText),
                            semanticLabel: [title, for (final line in lines) line.text].join(', '),
                            lines: lines,
                            first: i == 0,
                            last: i == found.bills.length - 1,
                            onTap: canWrite ? () => _billActions(name) : null,
                          );
                        },
                      ),
                  ],
                  if (found.bankRows.isNotEmpty) ...[
                    Overline(l.rules_section_bankRows),
                    Lede(l.rules_bankRowsNote),
                    for (final (i, row) in found.bankRows.indexed)
                      Builder(
                        builder: (context) {
                          final lines = _bankLines(context, row);
                          final title = row.payeeName ?? l.rules_bank_noPayee;
                          return GroupedRow(
                            title: title,
                            titleDirection: _direction(title),
                            semanticLabel: [title, for (final line in lines) line.text].join(', '),
                            lines: lines,
                            first: i == 0,
                            last: i == found.bankRows.length - 1,
                            onTap: canWrite ? () => _bankActions(row) : null,
                          );
                        },
                      ),
                    if (found.bankRowsMore > 0) Lede(l.rules_bank_more('${found.bankRowsMore}')),
                  ],
                  const SizedBox(height: SpaceTokens.s4),
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}
