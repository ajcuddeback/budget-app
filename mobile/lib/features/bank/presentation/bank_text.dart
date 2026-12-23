import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/errors/error_text.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// The codes bank connections added. Their words are under `bank.error.`.
const Set<String> _bankCodes = {
  'connections-not-configured',
  'acknowledgement-required',
  'sync-in-progress',
  'bank-match-stale',
  'account-already-linked',
  'connection-suspended',
  'provider-list-stale',
  'link-currency-mismatch',
  'setup-token-rejected',
  'provider-unavailable',
  'account-bank-linked',
  'rate-limited',
};

/// What to say about a failed bank call, as of the moment it failed.
String bankErrorText(BuildContext context, WidgetRef ref, AppError error) {
  if (error.isConnectivity) {
    return writesOffText(context.l10n, ref.read(reachabilityProvider));
  }
  final code = error.code;
  if (code == null || !_bankCodes.contains(code)) return context.errorMessage(error);
  return context.message('bank.error.$code', {
    'minutes': durationText(context.l10n, error.retryAfterSeconds ?? 0, context.localeName),
  });
}
