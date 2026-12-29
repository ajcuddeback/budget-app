import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/routing/router.dart' show Routes;
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/transactions/domain/transaction.dart' show LedgerQuery;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// A transaction another screen asked the ledger to show — a plan item's "Paid from …". The
/// Transactions tab takes it, opens on that transaction's account and day, and clears it.
final class LedgerFocusNotifier extends Notifier<String?> {
  @override
  String? build() {
    // A focus belongs to the session it was asked in.
    ref.watch(signedInProvider.select((session) => session?.user.id));
    return null;
  }

  /// The transaction to show, or null once the ledger has taken it.
  String? get transaction => state;

  set transaction(String? transactionId) => state = transactionId;
}

final ledgerFocusProvider = NotifierProvider<LedgerFocusNotifier, String?>(LedgerFocusNotifier.new);

/// A filter another screen asked the ledger to open on — a tag's count on Categories (#96), as the
/// web's `/transactions?tagId=`, *Needs you*'s "Sort them" (uncategorised only), or an account's
/// *"2 new transactions from your bank"* (#184, that account's New rows, every date). The
/// Transactions tab takes it, opens filtered by it alone, and clears it.
final class LedgerFilterFocusNotifier extends Notifier<LedgerQuery?> {
  @override
  LedgerQuery? build() {
    // A focus belongs to the session it was asked in.
    ref.watch(signedInProvider.select((session) => session?.user.id));
    return null;
  }

  /// The filter to open on, or null once the ledger has taken it.
  LedgerQuery? get filter => state;

  set filter(LedgerQuery? filter) => state = filter;
}

final ledgerFilterFocusProvider = NotifierProvider<LedgerFilterFocusNotifier, LedgerQuery?>(
  LedgerFilterFocusNotifier.new,
);

/// "Paid from Everyday Checking", on an envelope entry or a paid bill: opens the transaction that
/// paid it, in the ledger. Offered to a `VIEWER` too — it only reads.
class PaidFromLink extends ConsumerWidget {
  const PaidFromLink({
    required this.account,
    required this.transactionId,
    this.beforeOpening,
    super.key,
  });

  final String account;
  final String transactionId;

  /// Run before the ledger opens: a sheet the link sits in closes itself first.
  final VoidCallback? beforeOpening;

  @override
  Widget build(BuildContext context, WidgetRef ref) => Align(
    alignment: AlignmentDirectional.centerStart,
    child: TextButton.icon(
      style: TextButton.styleFrom(
        padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s1),
      ),
      onPressed: () {
        beforeOpening?.call();
        ref.read(ledgerFocusProvider.notifier).transaction = transactionId;
        context.go(Routes.transactions);
      },
      icon: const Icon(Icons.receipt_long_outlined, size: 18),
      label: Text(context.l10n.moneyFlow_paidFrom(account)),
    ),
  );
}
