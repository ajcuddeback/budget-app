import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/kept_later.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bank/data/bank_pairs_repository.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bills/data/bill_suggestions.dart';
import 'package:budget_owl/features/bills/data/bills_repository.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:budget_owl/features/home/domain/home_cards.dart' show openAccounts;
import 'package:budget_owl/features/needs_you/domain/needs_you.dart';
import 'package:budget_owl/features/transactions/data/transactions_repository.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart';
import 'package:budget_owl/shared/year_month.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The rows with no category: the Transactions filter's own read, so they share one cached copy.
const LedgerQuery uncategorisedQuery = LedgerQuery(uncategorised: true);

/// The month bills are read for, and the next one when [keptDaysAhead] reaches into it.
List<YearMonth> keptPeriods(CalendarDate today) {
  final period = YearMonth.of(today);
  final last = CalendarDate.of(DateTime.utc(today.year, today.month, today.day + keptDaysAhead));
  return [period, if (YearMonth.of(last) != period) period.shift(1)];
}

/// Kind 5, the bills kept by hand that are due, worked out on this device from the bills and
/// accounts reads with the device's date; *Not yet* hides one on this device only. Empty until
/// every read it needs has landed.
final keptBillsProvider = Provider.autoDispose<List<KeptBill>>((ref) {
  final today = CalendarDate.of(ref.watch(clockProvider)());
  final pages = [
    for (final period in keptPeriods(today)) ref.watch(billsProvider(BillsQuery(period))).data,
  ];
  final accounts = ref.watch(accountsProvider).data;
  if (accounts == null || pages.any((p) => p == null)) return const [];
  return keptByHand(
    pages.nonNulls,
    openAccounts(accounts),
    today,
    hidden: ref.watch(keptLaterProvider),
  );
});

/// Everything *Needs you* lists, from the reads it makes, each kind on its own: a read with nothing
/// yet, or that failed, leaves its kind out.
final needsYouProvider = Provider.autoDispose<NeedsYouReads>((ref) {
  final same = ref.watch(bankQuestionsProvider).data;
  final pairs = ref.watch(bankPairsProvider).data;
  return NeedsYouReads(
    bills: ref.watch(billMatchesProvider).data,
    sameOne: same == null ? null : (listed: same.content.length, total: same.totalElements),
    pairs: pairs == null ? null : (questions: pairs.questions.length, asks: pairs.asks.length),
    kept: ref.watch(keptBillsProvider),
    suggestions: ref.watch(billSuggestionsProvider).data?.length ?? 0,
    uncategorised: ref.watch(ledgerProvider(uncategorisedQuery)).data?.totalElements ?? 0,
  );
});

/// `GET /api/needs-you/summary` (bank-connections.md, *Needs you summary*): the server's count of
/// every question but kind 5, with the device's date for the bill suggestions (ADR-0043). Counts
/// only, so nothing is cached. A server a release behind answers 404.
final class NeedsYouSummaryResource extends CachedResource<int> {
  @override
  String get path => '/api/needs-you/summary';

  @override
  Map<String, String> get query => {'today': CalendarDate.of(ref.read(clockProvider)()).iso};

  @override
  bool get cacheable => false;

  @override
  int decode(JsonMap json) => json.integer('total');
}

final needsYouSummaryProvider =
    NotifierProvider.autoDispose<NeedsYouSummaryResource, Snapshot<int>>(
      NeedsYouSummaryResource.new,
    );

/// The number on the app bar's inbox, More's line, Home's badge and the page's heading: the
/// server's summary plus the bills kept by hand this device shows. Re-read after every write, as
/// every read is. Nothing (no badge) until the first answer. When the server has none (a release
/// behind) or the read failed (offline, say), the count is added up from the reads *Needs you*
/// makes, as before, which keep their cached copies.
final needsYouCountProvider = Provider.autoDispose<int>((ref) {
  final summary = ref.watch(needsYouSummaryProvider);
  final total = summary.data;
  if (total != null) return total + ref.watch(keptBillsProvider).length;
  if (summary.error == null) return 0;
  return ref.watch(needsYouProvider).count;
});
