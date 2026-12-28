import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/routing/router.dart' show Routes;
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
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

/// A tag another screen asked the ledger to filter by — a tag's count on Categories (#96), as the
/// web's `/transactions?tagId=`. The Transactions tab takes it, opens filtered to that tag alone,
/// and clears it.
final class LedgerTagFocusNotifier extends Notifier<String?> {
  @override
  String? build() {
    // A focus belongs to the session it was asked in.
    ref.watch(signedInProvider.select((session) => session?.user.id));
    return null;
  }

  /// The tag to filter by, or null once the ledger has taken it.
  String? get tagId => state;

  set tagId(String? tagId) => state = tagId;
}

final ledgerTagFocusProvider = NotifierProvider<LedgerTagFocusNotifier, String?>(
  LedgerTagFocusNotifier.new,
);

/// An account whose new bank rows another screen asked the ledger to show: the account's status
/// line, *"2 new transactions from your bank"* (#184, rule 33g), as the web's
/// `/transactions?accountId=…&newFromBank=true`. The Transactions tab takes it, opens filtered to
/// that account and its New rows, and clears it.
final class LedgerNewRowsFocusNotifier extends Notifier<String?> {
  @override
  String? build() {
    // A focus belongs to the session it was asked in.
    ref.watch(signedInProvider.select((session) => session?.user.id));
    return null;
  }

  /// The account to show, or null once the ledger has taken it.
  String? get accountId => state;

  set accountId(String? accountId) => state = accountId;
}

final ledgerNewRowsFocusProvider = NotifierProvider<LedgerNewRowsFocusNotifier, String?>(
  LedgerNewRowsFocusNotifier.new,
);

/// "Paid from Everyday Checking", on an envelope entry or a paid bill: opens the transaction that
/// paid it, in the ledger. Offered to a `VIEWER` too — it only reads.
class PaidFromLink extends ConsumerWidget {
  const PaidFromLink({required this.account, required this.transactionId, super.key});

  final String account;
  final String transactionId;

  @override
  Widget build(BuildContext context, WidgetRef ref) => Align(
    alignment: AlignmentDirectional.centerStart,
    child: TextButton.icon(
      style: TextButton.styleFrom(
        padding: const EdgeInsetsDirectional.symmetric(horizontal: SpaceTokens.s1),
      ),
      onPressed: () {
        ref.read(ledgerFocusProvider.notifier).transaction = transactionId;
        context.go(Routes.transactions);
      },
      icon: const Icon(Icons.receipt_long_outlined, size: 18),
      label: Text(context.l10n.moneyFlow_paidFrom(account)),
    ),
  );
}
