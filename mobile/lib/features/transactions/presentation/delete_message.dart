import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';

/// How long the confirmation waits for the bill's month before it stays as it is.
const paymentMoveWait = Duration(seconds: 2);

/// "Delete this transaction?" in words, led by one line for a bill's payment that has a move from
/// savings (#212): one it recorded is removed too; the bank's transfer it linked is only unlinked.
///
/// The confirmation opens at once with the plain words; these replace them when the bill's month
/// answers within [paymentMoveWait]. Null when there is nothing to ask: the row pays no bill, or
/// the bills already read show the server offers no saving up and that bill does not save up, so a
/// server a release behind is asked nothing more.
Future<String>? fullerDeleteMessage(BuildContext context, WidgetRef ref, Transaction row) {
  final chip = row.bill;
  if (chip == null || !ref.read(saveUpSeenProvider).mayHaveSavings(chip.billId)) return null;
  final l = context.l10n;
  final locale = context.localeName;
  return readPaymentMove(
    ref.read(apiClientProvider),
    chip.billId,
    chip.dueDate,
  ).timeout(paymentMoveWait, onTimeout: () => null).then((move) {
    if (move == null) return l.transactions_deleteMessage;
    final line = move.recorded
        ? l.transactions_deleteAlsoMove(formatMoney(move.amount, locale), move.account)
        : l.transactions_deleteUnlinksMove(move.account);
    return '$line ${l.transactions_deleteMessage}';
  });
}
