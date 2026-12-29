import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/routing/router.dart' show Routes;
import 'package:budget_owl/core/session/kept_later.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/presentation/bank_pair_inbox.dart';
import 'package:budget_owl/features/bank/presentation/bank_questions.dart';
import 'package:budget_owl/features/bills/data/bill_suggestions.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/bills/domain/bill.dart';
import 'package:budget_owl/features/bills/presentation/bill_questions.dart';
import 'package:budget_owl/features/bills/presentation/bill_sheet.dart';
import 'package:budget_owl/features/bills/presentation/mark_paid_sheet.dart';
import 'package:budget_owl/features/categories/data/categories.dart';
import 'package:budget_owl/features/home/domain/home_cards.dart' show openAccounts;
import 'package:budget_owl/features/needs_you/data/answering.dart';
import 'package:budget_owl/features/needs_you/data/needs_you_repository.dart';
import 'package:budget_owl/features/needs_you/domain/needs_you.dart';
import 'package:budget_owl/features/needs_you/presentation/answer_note.dart';
import 'package:budget_owl/features/transactions/data/plan_link_repository.dart';
import 'package:budget_owl/features/transactions/data/transactions_repository.dart';
import 'package:budget_owl/features/transactions/domain/plan_link.dart' show RecordedCandidates;
import 'package:budget_owl/features/transactions/presentation/ledger_focus.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/inbox.dart';
import 'package:budget_owl/shared/widgets/payee_avatar.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/status_chip.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' as intl;
import 'package:material_ui/material_ui.dart';

/// The questions of *Needs you*, in [NeedsYouKind] order: every one on the page, the first [limit]
/// on Home. Each kind is its own section, answered through the same endpoint wherever it is tapped
/// (ADR-0085); a read that failed leaves its kind out. A reader who may not answer sees the
/// questions and no buttons, except *Sort them*, which only opens a page.
class NeedsYouList extends ConsumerWidget {
  const NeedsYouList({this.limit, super.key});

  final int? limit;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final reads = ref.watch(needsYouProvider);
    final shown = shownOf(reads.waiting, limit: limit);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        BillQuestionsSection(shown: shown),
        BankQuestionsSection(headed: false, shown: shown),
        BankPairInboxSection(headed: false, shown: shown),
        KeptByHandSection(items: reads.kept.take(shown[NeedsYouKind.kept]!).toList()),
        SuggestionsSection(count: shown[NeedsYouKind.suggestion]!),
        if (shown[NeedsYouKind.uncategorised]! > 0) const _Uncategorised(),
      ],
    );
  }
}

/// Every read *Needs you* makes, asked again (pull to refresh).
Future<void> refreshNeedsYou(WidgetRef ref) {
  final today = CalendarDate.of(ref.read(clockProvider)());
  return Future.wait([
    ref.read(billMatchesProvider.notifier).refresh(),
    ref.read(bankQuestionsProvider.notifier).refresh(),
    ref.read(bankPairsProvider.notifier).refresh(),
    for (final period in keptPeriods(today))
      ref.read(billsProvider(BillsQuery(period)).notifier).refresh(),
    ref.read(accountsProvider.notifier).refresh(),
    ref.read(billSuggestionsProvider.notifier).refresh(),
    ref.read(ledgerProvider(uncategorisedQuery).notifier).refresh(),
    ref.read(bankConnectionsProvider.notifier).refresh(),
  ]);
}

/// What an answer here did, with its Undo when the endpoint has one. Undo returns what to say
/// instead of "Undone." when it chose to leave things as they were.
typedef _Done = ({String text, Future<String?> Function()? undo});

/// The write both sections below share: one answer at a time across every kind
/// ([NeedsYouAnswering], which re-reads them all after it), what it did or why it was refused, and
/// Undo, so an answer that lost a race shows what is
/// true now.
mixin _Answering<T extends ConsumerStatefulWidget> on ConsumerState<T> {
  String? error;
  _Done? done;

  bool get busy => ref.watch(needsYouAnsweringProvider);

  Future<void> answer(Future<_Done?> Function() write) async {
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    setState(() {
      error = null;
      done = null;
    });
    try {
      final said = await write();
      if (mounted && said != null) setState(() => done = said);
    } on AppError catch (failure) {
      if (mounted) setState(() => error = writeFailureText(context, ref, failure));
    } finally {
      answering.end();
    }
  }

  /// A refused Undo keeps its notice and its button, so it can be tried again.
  Future<void> undo() async {
    final take = done?.undo;
    if (take == null) return;
    final answering = ref.read(needsYouAnsweringProvider.notifier);
    if (!answering.begin()) return;
    final undone = context.l10n.needsYou_undone;
    setState(() => error = null);
    try {
      final said = await take();
      if (mounted) setState(() => done = (text: said ?? undone, undo: null));
    } on AppError catch (failure) {
      if (mounted) setState(() => error = writeFailureText(context, ref, failure));
    } finally {
      answering.end();
    }
  }

  /// The notice and the refusal, above the items.
  List<Widget> notices({required bool writer, required bool online}) => [
    if (done case final said?)
      Gutter(
        child: NoticeBanner(
          text: said.text,
          success: true,
          action: said.undo == null || !writer
              ? null
              : TextButton(
                  onPressed: online && !busy ? undo : null,
                  child: Text(context.l10n.needsYou_undo),
                ),
        ),
      ),
    if (error case final refused?)
      Gutter(
        child: NoticeBanner(text: refused, icon: Icons.error_outline),
      ),
  ];
}

/// Kind 5, *Kept by hand* (recommendation 1): a bill due from an account the bank cannot see, so no
/// statement will settle it. **It's paid** is Bills' one-tap Mark paid from the bill's own account
/// (ADR-0045); a payment already recorded, no account to record from, or a debt's bill (#127) opens
/// the Mark paid sheet instead, so money is never recorded into an account the bill does not name.
/// Undo forgets the payment only while it is still the one recorded. **Not yet** hides it on this
/// phone until tomorrow.
class KeptByHandSection extends ConsumerStatefulWidget {
  const KeptByHandSection({required this.items, super.key});

  final List<KeptBill> items;

  @override
  ConsumerState<KeptByHandSection> createState() => _KeptByHandSectionState();
}

class _KeptByHandSectionState extends ConsumerState<KeptByHandSection>
    with _Answering<KeptByHandSection> {
  /// A payment already recorded for this date, which Mark paid offers first (#115), or null when
  /// there is none or the server has no such check (a release behind). A read that failed throws,
  /// so the answer is refused and nothing is recorded: a one-tap record past a failed check could
  /// count the same payment twice. The web refuses the same way.
  Future<RecordedCandidates?> _recorded(String billId, CalendarDate dueDate) async {
    final api = ref.read(planLinkApiProvider);
    if (!ref.read(planLinkSupportProvider).billPicker) return null;
    try {
      return await api.billTransactions(billId, dueDate.iso);
    } on AppError catch (error) {
      if (isNoSuchRoute(error)) return null;
      rethrow;
    }
  }

  Future<void> _paid(KeptBill item) => answer(() async {
    final l = context.l10n;
    final KeptBill(:bill, :occurrence, :account) = item;
    final sheet = !keptOneTap(item)
        ? MarkPaidSheet(bill: bill, occurrence: occurrence)
        : switch (await _recorded(bill.id, occurrence.dueDate)) {
            final recorded? when recorded.suggested != null => MarkPaidSheet(
              bill: bill,
              occurrence: occurrence,
              candidates: recorded,
              candidatesRead: true,
            ),
            _ => null,
          };
    if (!mounted) return null;
    if (sheet != null) {
      final said = await openSheet(context, sheet);
      return said == null ? null : (text: said, undo: null);
    }
    final writer = ref.read(billsWriterProvider);
    final recorded = await writer.markPaid(
      bill.id,
      occurrence.dueDate,
      paidFromAccountId: account!.id,
    );
    final changed = l.needsYou_undoChanged;
    // Un-paying takes back what the mark recorded, and only that (ADR-0045).
    return (
      text: l.needsYou_kept_done(bill.name),
      undo: () async =>
          await writer.forgetIfUnchanged(bill.id, occurrence.dueDate, recorded.response)
          ? null
          : changed,
    );
  });

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    if (widget.items.isEmpty && done == null && error == null) return const SizedBox.shrink();
    final ready = online && !busy;
    // The bill's account is read from these: mid-refresh they may be the cache's, so the one tap
    // waits until they are the server's again.
    final today = CalendarDate.of(ref.watch(clockProvider)());
    final settled =
        !ref.watch(accountsProvider).loading &&
        keptPeriods(today).every((p) => !ref.watch(billsProvider(BillsQuery(p))).loading);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        ...notices(writer: writer, online: online),
        for (final item in widget.items)
          Gutter(
            child: InboxItem(
              key: ValueKey('kept-${keptKey(item)}'),
              title: l.needsYou_kept_title(
                context.money(item.bill.money(item.occurrence.expectedAmount)),
              ),
              detail: _detail(context, item),
              leading: PayeeAvatar(
                name: item.bill.name,
                category: item.bill.categoryName,
                parentCategory: item.bill.categoryParentName,
                size: AvatarSize.sm,
              ),
              note: answerNoteText(context, keptNote(item)),
              actions: writer
                  ? [
                      InboxAction(
                        l.needsYou_kept_paid,
                        ready && settled ? () => _paid(item) : null,
                        primary: true,
                      ),
                      InboxAction(
                        l.needsYou_kept_notYet,
                        () => unawaited(ref.read(keptLaterProvider.notifier).putOff(keptKey(item))),
                      ),
                    ]
                  : const [],
              top: Align(
                alignment: AlignmentDirectional.centerStart,
                child: StatusChip(
                  tone: ChipTone.byHand,
                  label: l.needsYou_kept_chip(item.bill.name),
                ),
              ),
            ),
          ),
      ],
    );
  }

  /// "Your bank can't see this loan. Due Aug 25."
  String _detail(BuildContext context, KeptBill item) {
    final l = context.l10n;
    final date = context.date(item.occurrence.dueDate);
    final due = item.occurrence.overdue ? l.needsYou_kept_wasDue(date) : l.needsYou_kept_due(date);
    final named = item.bill.paidFromAccountArchived ? null : item.bill.paidFromAccountName;
    final why = item.bill.debtId != null
        ? l.needsYou_kept_loan
        : named == null
        ? null
        : l.needsYou_kept_account(named);
    return why == null ? due : '$why $due';
  }
}

/// Kind 6, *Looks like a bill* (#98): a steady charge with no bill. **Add as a bill** opens the bill
/// sheet filled in, **It's a bill I have** picks the bill it pays, and *Not a bill* stops suggesting
/// it, with Undo. Nothing is added unless the person adds it.
class SuggestionsSection extends ConsumerStatefulWidget {
  const SuggestionsSection({required this.count, super.key});

  /// How many to draw.
  final int count;

  @override
  ConsumerState<SuggestionsSection> createState() => _SuggestionsSectionState();
}

class _SuggestionsSectionState extends ConsumerState<SuggestionsSection>
    with _Answering<SuggestionsSection> {
  String get _currency => ref.read(signedInProvider)?.membership?.baseCurrency ?? '';

  List<Bill> get _bills {
    final period = YearMonth.of(CalendarDate.of(ref.read(clockProvider)()));
    return ref.read(billsProvider(BillsQuery(period))).data?.listed ?? const [];
  }

  Future<void> _add(BillSuggestion suggestion) => answer(() async {
    final said = await openSheet(
      context,
      BillSheet(
        categories: ref.read(categoriesProvider).data ?? const [],
        accounts: openAccounts(
          ref.read(accountsProvider).data ?? AccountList(const [], totalElements: 0),
        ),
        currency: _currency,
        suggestion: suggestion,
      ),
    );
    return said == null ? null : (text: said, undo: null);
  });

  Future<void> _link(BillSuggestion suggestion) async {
    final l = context.l10n;
    final bills = _bills;
    final bill = await showModalBottomSheet<Bill>(
      useRootNavigator: true,
      context: context,
      isScrollControlled: true,
      builder: (sheet) => SafeArea(
        child: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Padding(
                padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
                child: Semantics(
                  header: true,
                  child: Text(
                    l.needsYou_suggest_which,
                    style: Theme.of(sheet).textTheme.titleMedium,
                  ),
                ),
              ),
              for (final bill in bills)
                ListTile(title: Text(bill.name), onTap: () => Navigator.of(sheet).pop(bill)),
            ],
          ),
        ),
      ),
    );
    if (bill == null || !mounted) return;
    await answer(() async {
      await ref.read(billSuggestionsWriterProvider).link(suggestion, bill.id);
      return (text: l.needsYou_suggest_linked(bill.name), undo: null);
    });
  }

  Future<void> _dismiss(BillSuggestion suggestion) {
    final l = context.l10n;
    final writer = ref.read(billSuggestionsWriterProvider);
    return answer(() async {
      await writer.dismiss(suggestion);
      return (
        text: l.needsYou_suggest_dismissed(suggestion.payeeName),
        undo: () async {
          await writer.undismiss(suggestion);
          return null;
        },
      );
    });
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final writer = ref.watch(signedInProvider)?.membership?.role.canWrite ?? false;
    final online = canWriteNow(ref);
    final all = ref.watch(billSuggestionsProvider).data ?? const <BillSuggestion>[];
    final listed = all.take(widget.count).toList();
    if (listed.isEmpty && done == null && error == null) return const SizedBox.shrink();
    final ready = online && !busy;
    final numbers = intl.NumberFormat.decimalPattern(context.localeName);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: SpaceTokens.s2,
      children: [
        ...notices(writer: writer, online: online),
        for (final suggestion in listed)
          Gutter(
            child: InboxItem(
              key: ValueKey('suggestion-${suggestion.payeeId}-${suggestion.accountId}'),
              leading: PayeeAvatar(name: suggestion.payeeName, size: AvatarSize.sm),
              title: l.needsYou_suggest_title(
                suggestion.payeeName,
                context.message(cadenceKey(suggestion.cadence)),
              ),
              detail: l.needsYou_suggest_detail(
                context.money(Money.fromWire(suggestion.amount, _currency)),
                context.date(suggestion.nextDate),
                numbers.format(suggestion.occurrences),
              ),
              note: answerNoteText(
                context,
                SuggestionNote(Money.fromWire(suggestion.amount, _currency), suggestion.cadence),
              ),
              actions: writer
                  ? [
                      InboxAction(
                        l.needsYou_suggest_add,
                        ready ? () => _add(suggestion) : null,
                        primary: true,
                      ),
                      if (_bills.isNotEmpty)
                        InboxAction(
                          l.needsYou_suggest_have,
                          ready ? () => _link(suggestion) : null,
                        ),
                    ]
                  : const [],
              child: writer
                  ? Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: TextButton(
                        onPressed: ready ? () => _dismiss(suggestion) : null,
                        child: Text(l.needsYou_suggest_notBill),
                      ),
                    )
                  : null,
            ),
          ),
      ],
    );
  }
}

/// Kind 7, *Needs a category*: one item for every row with none, **Sort them** opening Transactions
/// on that filter. A link, so a viewer has it too.
class _Uncategorised extends ConsumerWidget {
  const _Uncategorised();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final ledger = ref.watch(ledgerProvider(uncategorisedQuery)).data;
    if (ledger == null) return const SizedBox.shrink();
    final count = ledger.totalElements;
    return Gutter(
      child: InboxItem(
        key: const ValueKey('uncategorised'),
        leading: const PayeeAvatar(name: '', icon: BoIcons.tag, size: AvatarSize.sm),
        title: count == 1
            ? l.needsYou_uncategorised_titleOne
            : l.needsYou_uncategorised_title(
                intl.NumberFormat.decimalPattern(context.localeName).format(count),
              ),
        detail: [for (final row in ledger.content.take(3)) row.payeeName ?? l.transactions_noPayee]
            .join(', '),
        actions: [
          InboxAction(l.needsYou_uncategorised_sort, () {
            ref.read(ledgerFilterFocusProvider.notifier).filter = uncategorisedQuery;
            context.go(Routes.transactions);
          }, primary: true),
        ],
      ),
    );
  }
}

/// "Everything else is handled.", then when the banks were last checked and, once the server says,
/// when they will be next. The bank lines are left out where bank connections are not in use.
/// [short] is Home's form.
class HandledFooter extends ConsumerWidget {
  const HandledFooter({this.short = false, super.key});

  final bool short;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final checks = bankChecks(ref.watch(bankConnectionsProvider).data);
    final now = ref.watch(clockProvider)().toLocal();
    String time(DateTime at) => intl.DateFormat.jm(context.localeName).format(at.toLocal());
    final last = checks.inUse ? checks.last : null;
    final next = checks.inUse ? checks.next : null;
    String checked(DateTime at) {
      if (short) return l.needsYou_home_checked(time(at));
      final day = CalendarDate.of(at.toLocal());
      return day == CalendarDate.of(now)
          ? l.needsYou_checkedToday(time(at))
          : l.needsYou_checkedOn(context.date(day), time(at));
    }

    String nextCheck(DateTime at) =>
        short ? l.needsYou_home_next(time(at)) : l.needsYou_nextCheck(time(at));
    final lines = [if (last != null) checked(last), if (next != null) nextCheck(next)];
    return Gutter(
      child: Container(
        padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
        decoration: BoxDecoration(
          color: c.surfaceSunk,
          borderRadius: BorderRadius.circular(RadiusTokens.md),
        ),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: SpaceTokens.s3,
          children: [
            BoIcon(BoIcons.check, color: c.positive),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(l.needsYou_handled, style: text.titleSmall),
                  for (final line in lines)
                    Text(line, style: text.bodySmall?.copyWith(color: c.ink3)),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
