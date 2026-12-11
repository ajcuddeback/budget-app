import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:material_ui/material_ui.dart';

/// The accounts a plan item may name as what paid it: open, and in [currency] — the household's.
/// An archived one is a `409` and one in another currency a `400` (ADR-0022), so neither is offered.
List<Account> payableAccounts(Iterable<Account> accounts, String currency) => [
  for (final account in accounts)
    if (!account.archived && account.currency == currency) account,
];

/// "Paid with" / "Paid from" (money-flow.md): **"Not from an account" first and always**, then
/// each account. [value] is an account id, or `''` for none — cash, a gift, a household that does
/// not track accounts — which records the plan item alone.
class AccountChoiceField extends StatelessWidget {
  const AccountChoiceField({
    required this.label,
    required this.hint,
    required this.accounts,
    required this.value,
    required this.onChanged,
    this.allowNone = true,
    this.validator,
    super.key,
  });

  final String label;
  final String hint;
  final List<Account> accounts;
  final String value;
  final ValueChanged<String> onChanged;

  /// False where the money must come from an account (Mark paid on Budget records a transaction,
  /// #115): there is then no "Not from an account", and an empty [value] reads "Choose an account".
  final bool allowNone;
  final FormFieldValidator<String>? validator;

  @override
  Widget build(BuildContext context) => DropdownButtonFormField<String>(
    // Keyed by the choice, so a default that arrives after the sheet opened (the remembered
    // account, read from the phone) is the one shown.
    key: ValueKey('account-choice-$value'),
    initialValue: value.isEmpty && !allowNone ? null : value,
    isExpanded: true,
    decoration: InputDecoration(
      labelText: label,
      helperText: hint,
      helperMaxLines: 6,
      hintText: allowNone ? null : context.l10n.transfers_chooseAccount,
    ),
    items: [
      if (allowNone)
        DropdownMenuItem(value: '', child: Text(context.l10n.moneyFlow_notFromAnAccount)),
      for (final account in accounts)
        DropdownMenuItem(value: account.id, child: Text(account.label)),
    ],
    validator: validator,
    onChanged: (chosen) => onChanged(chosen ?? ''),
  );
}
