import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/features/bills/data/bills_repository.dart';
import 'package:nightjar/features/transactions/domain/transaction.dart';

/// "Delete this transaction?" in words, led by one line for a bill's payment that has a move from
/// savings (#212): one it recorded is removed too; the bank's transfer it linked is only unlinked.
Future<String> deleteMessageFor(BuildContext context, WidgetRef ref, Transaction row) async {
  final l = context.l10n;
  final chip = row.bill;
  final move = chip == null
      ? null
      : await readPaymentMove(ref.read(apiClientProvider), chip.billId, chip.dueDate);
  if (move == null || !context.mounted) return l.transactions_deleteMessage;
  final line = move.recorded
      ? l.transactions_deleteAlsoMove(context.money(move.amount), move.account)
      : l.transactions_deleteUnlinksMove(move.account);
  return '$line ${l.transactions_deleteMessage}';
}
