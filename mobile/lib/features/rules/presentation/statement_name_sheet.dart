import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/bills/data/statement_names.dart';
import 'package:nightjar/features/rules/data/rules.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/validation.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

/// Opens the sheet that changes one of a bill's statement names, on the root navigator. Returns the
/// notice to show, or null when nothing was saved.
Future<String?> showStatementNameSheet(
  BuildContext context, {
  required BillRule name,
  required List<Account> accounts,
}) => Navigator.of(context, rootNavigator: true).push<String>(
  MaterialPageRoute(
    fullscreenDialog: true,
    builder: (_) => StatementNameSheet(name: name, accounts: accounts),
  ),
);

/// Changing a bill's statement name from Rules (rules.md, rule 6) — the web's dialog: how it
/// matches, its text and its account, sent back with the bill's other names through the bill
/// form's own `PUT`.
class StatementNameSheet extends ConsumerStatefulWidget {
  const StatementNameSheet({required this.name, required this.accounts, super.key});

  final BillRule name;
  final List<Account> accounts;

  @override
  ConsumerState<StatementNameSheet> createState() => _StatementNameSheetState();
}

class _StatementNameSheetState extends ConsumerState<StatementNameSheet> {
  final _form = GlobalKey<FormState>();
  final _text = TextEditingController();
  late String _kind;
  late String _accountId;
  String? _error;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _kind = widget.name.matchKind;
    _text.text = widget.name.matchText;
    _accountId = widget.name.accountId ?? '';
  }

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final saved = await ref
          .read(statementNamesWriterProvider)
          .rewriteOne(
            widget.name.billId,
            widget.name.id,
            StatementNameDraft(
              matchText: _text.text.trim(),
              matchKind: MatchKind.parse(_kind),
              accountId: _accountId.isEmpty ? null : _accountId,
            ),
          );
      if (mounted) Navigator.of(context).pop(saved ? l.rules_bill_saved : l.rules_bill_gone);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = writeFailureText(context, ref, error));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final error = _error;
    final accounts = widget.accounts.where((a) => !a.archived || a.id == _accountId).toList();
    const gap = SizedBox(height: SpaceTokens.s4);

    return Scaffold(
      appBar: AppBar(
        title: Text(l.rules_bill_editTitle, maxLines: 2),
        leading: IconButton(
          icon: const Icon(Icons.close),
          tooltip: l.common_cancel,
          onPressed: _busy ? null : () => Navigator.of(context).pop(),
        ),
      ),
      body: SafeArea(
        child: Form(
          key: _form,
          child: ListView(
            padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
            children: [
              Text(l.rules_bill_editLede(widget.name.billName)),
              if (widget.name.remembered) ...[
                const SizedBox(height: SpaceTokens.s2),
                Text(l.rules_bill_rememberedEdit),
              ],
              gap,
              if (error != null) ...[NoticeBanner(text: error), gap],
              Text(l.rules_matchLegend, style: Theme.of(context).textTheme.labelLarge),
              const SizedBox(height: SpaceTokens.s2),
              Semantics(
                container: true,
                label: l.rules_matchLegend,
                child: Builder(
                  builder: (context) {
                    final stacked = MediaQuery.textScalerOf(context).scale(1) > 1.3;
                    return SegmentedButton<String>(
                      direction: stacked ? Axis.vertical : Axis.horizontal,
                      style: ButtonStyle(
                        padding: const WidgetStatePropertyAll(
                          EdgeInsets.symmetric(
                            horizontal: SpaceTokens.s2,
                            vertical: SpaceTokens.s1,
                          ),
                        ),
                        shape: stacked
                            ? const WidgetStatePropertyAll(
                                RoundedRectangleBorder(
                                  borderRadius: BorderRadius.all(Radius.circular(RadiusTokens.md)),
                                ),
                              )
                            : null,
                      ),
                      segments: [
                        for (final kind in ruleMatchKinds)
                          ButtonSegment(
                            value: kind,
                            label: Text(
                              context.message(matchKindKey(kind)),
                              textAlign: TextAlign.center,
                            ),
                          ),
                      ],
                      selected: {_kind},
                      showSelectedIcon: false,
                      onSelectionChanged: (chosen) => setState(() => _kind = chosen.first),
                    );
                  },
                ),
              ),
              gap,
              TextFormField(
                controller: _text,
                maxLength: 80,
                buildCounter: nearLimitCounter,
                decoration: InputDecoration(
                  labelText: l.rules_matchText,
                  helperText: l.rules_matchTextHint,
                ),
                validator: (v) => Rules.required(l, v ?? ''),
              ),
              gap,
              DropdownButtonFormField<String>(
                initialValue: _accountId,
                isExpanded: true,
                isDense: false,
                decoration: InputDecoration(labelText: l.rules_onlyIn),
                items: [
                  DropdownMenuItem(value: '', child: Text(l.rules_anyAccount)),
                  for (final account in accounts)
                    DropdownMenuItem(value: account.id, child: Text(account.name)),
                  // Not in the list read here (it failed, or is still loading): kept as it is.
                  if (_accountId.isNotEmpty && !accounts.any((a) => a.id == _accountId))
                    DropdownMenuItem(value: _accountId, child: Text(widget.name.accountName ?? '')),
                ],
                onChanged: (value) => setState(() => _accountId = value ?? ''),
              ),
              gap,
              FilledButton(
                onPressed: _busy || !online ? null : _save,
                child: Text(_busy ? l.common_saving : l.common_save),
              ),
              const OfflineNote(),
            ],
          ),
        ),
      ),
    );
  }
}
