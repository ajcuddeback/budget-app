import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:material_ui/material_ui.dart';

/// The accounts a sale or a purchase may move money in or out of: open ones, in the asset's own
/// currency. Never converted (ADR-0022); the server refuses any other, and so does this list.
List<Account> accountsFor(Iterable<Account> accounts, String currency) => [
  for (final a in accounts)
    if (!a.archived && a.currency == currency) a,
];

/// The account called [id], if the household's list has it.
Account? accountNamed(Iterable<Account> accounts, String? id) {
  if (id == null) return null;
  for (final a in accounts) {
    if (a.id == id) return a;
  }
  return null;
}

/// **Into** (a sale) or **From** (a purchase): an optional account, defaulting to none. None means
/// no money moves, and the sheet beside it says so.
class AccountField extends StatelessWidget {
  const AccountField({
    required this.label,
    required this.noneLabel,
    required this.accounts,
    required this.value,
    required this.onChanged,
    super.key,
  });

  final String label;
  final String noneLabel;
  final List<Account> accounts;
  final String? value;
  final ValueChanged<String?> onChanged;

  @override
  Widget build(BuildContext context) {
    // A chosen account that is no longer on offer (the currency changed under it) reads as none.
    final shown = accounts.any((a) => a.id == value) ? value : null;
    return DropdownButtonFormField<String?>(
      key: ValueKey('$label-$shown-${accounts.length}'),
      initialValue: shown,
      isExpanded: true,
      decoration: InputDecoration(labelText: label),
      items: [
        DropdownMenuItem<String?>(child: Text(noneLabel)),
        for (final a in accounts) DropdownMenuItem<String?>(value: a.id, child: Text(a.name)),
      ],
      onChanged: onChanged,
    );
  }
}
