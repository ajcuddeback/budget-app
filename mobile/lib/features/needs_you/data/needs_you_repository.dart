import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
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

/// Everything *Needs you* lists, from the reads it makes, each kind on its own: a read with nothing
/// yet, or that failed, leaves its kind out.
final needsYouProvider = Provider.autoDispose<NeedsYouReads>((ref) {
  final today = CalendarDate.of(ref.watch(clockProvider)());
  final pages = [
    for (final period in keptPeriods(today)) ref.watch(billsProvider(BillsQuery(period))).data,
  ];
  final accounts = ref.watch(accountsProvider).data;
  final same = ref.watch(bankQuestionsProvider).data;
  final pairs = ref.watch(bankPairsProvider).data;
  return NeedsYouReads(
    bills: ref.watch(billMatchesProvider).data,
    sameOne: same == null ? null : (listed: same.content.length, total: same.totalElements),
    pairs: pairs == null ? null : (questions: pairs.questions.length, asks: pairs.asks.length),
    kept: accounts == null || pages.any((p) => p == null)
        ? const []
        : keptByHand(
            pages.nonNulls,
            openAccounts(accounts),
            today,
            hidden: ref.watch(keptLaterProvider),
          ),
    suggestions: ref.watch(billSuggestionsProvider).data?.length ?? 0,
    uncategorised: ref.watch(ledgerProvider(uncategorisedQuery)).data?.totalElements ?? 0,
  );
});

/// The number on the app bar's inbox, Home's badge and the page's heading.
final needsYouCountProvider = Provider.autoDispose<int>((ref) => ref.watch(needsYouProvider).count);
