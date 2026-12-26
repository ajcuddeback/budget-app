import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/assets/data/moves_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/moves.dart';
import 'package:budget_owl/features/bank/presentation/bank_row_offer.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// What money moved does to this investment's value, in one sentence (ADR-0079).
String valueRuleText(BuildContext context, ValueRule rule) {
  final l = context.l10n;
  return switch (rule) {
    ValueRule.fromBank => l.moves_rule_FROM_BANK,
    ValueRule.cashLine => l.moves_rule_CASH_LINE,
    ValueRule.valueEntry => l.moves_rule_VALUE_ENTRY,
  };
}

/// **Add money / Take money out** on an investment (#161): one sheet, the direction, the account,
/// the amount and the day. Saving records the account's row and the move together (CLAUDE.md rule
/// 13); the bank's own row is offered first (rule 30), so a synced transfer is never recorded twice.
class MoveMoneySheet extends ConsumerStatefulWidget {
  const MoveMoneySheet({required this.asset, required this.rule, super.key});

  final Asset asset;
  final ValueRule rule;

  @override
  ConsumerState<MoveMoneySheet> createState() => _MoveMoneySheetState();
}

class _MoveMoneySheetState extends ConsumerState<MoveMoneySheet> {
  final _form = GlobalKey<FormState>();
  final _amount = TextEditingController();
  bool _add = true;
  String? _accountId;
  late CalendarDate _date;
  AppError? _error;
  bool _busy = false;
  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

  @override
  void initState() {
    super.initState();
    _date = CalendarDate.of(ref.read(clockProvider)());
  }

  @override
  void dispose() {
    _amount.dispose();
    _bank.dispose();
    super.dispose();
  }

  Future<void> _save(List<Account> choices) async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final amount = parseAmountInput(_amount.text);
    final accountId = _accountId ?? choices.firstOrNull?.id;
    if (amount is! ValidAmount || accountId == null || _bank.looking) return;
    final l = context.l10n;
    final account = choices.firstWhere((a) => a.id == accountId);
    final figure = context.money(Money.fromWire(amount.text, widget.asset.currency));
    final said = _add
        ? l.moves_addedNotice(figure, account.name)
        : l.moves_takenOutNotice(figure, account.name);
    final tokens = _bank.tokens;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(movesWriterProvider)
          .record(
            widget.asset.id,
            contribution: _add,
            accountId: accountId,
            amount: amount.text,
            date: _date,
            bankMatchToken: tokens.isEmpty ? null : tokens.first,
            bankRowsDeclined: _bank.declined,
          );
      if (mounted) Navigator.of(context).pop(said);
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final accounts = ref.watch(accountsProvider).data ?? const <Account>[];
    final choices = [
      for (final a in accounts)
        if (!a.archived && a.currency == widget.asset.currency) a,
    ];
    final chosen = choices.where((a) => a.id == (_accountId ?? choices.firstOrNull?.id));
    _bank.ask(
      bankLegs([bankLeg(chosen.firstOrNull, out: _add, amount: _amount.text, date: _date)]),
      online: online,
    );
    return SheetFrame(
      title: l.moves_sheet_title(widget.asset.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        // The same two-way choice as an account's balance (Money in it / Below zero).
        Semantics(
          container: true,
          label: l.moves_sheet_direction,
          child: SegmentedButton<bool>(
            style: const ButtonStyle(
              padding: WidgetStatePropertyAll(
                EdgeInsets.symmetric(horizontal: SpaceTokens.s3, vertical: SpaceTokens.s1),
              ),
            ),
            segments: [
              ButtonSegment(
                value: true,
                label: Text(l.moves_sheet_add, textAlign: TextAlign.center),
              ),
              ButtonSegment(
                value: false,
                label: Text(l.moves_sheet_takeOut, textAlign: TextAlign.center),
              ),
            ],
            selected: {_add},
            showSelectedIcon: false,
            onSelectionChanged: (picked) => setState(() => _add = picked.first),
          ),
        ),
        fieldGap,
        if (choices.isEmpty)
          Sentence(l.moves_sheet_noAccounts(widget.asset.currency))
        else
          DropdownButtonFormField<String>(
            initialValue: _accountId ?? choices.first.id,
            isExpanded: true,
            decoration: InputDecoration(labelText: _add ? l.moves_sheet_from : l.moves_sheet_into),
            items: [for (final a in choices) DropdownMenuItem(value: a.id, child: Text(a.label))],
            onChanged: (picked) => setState(() => _accountId = picked),
            validator: (picked) => picked == null ? l.validation_required : null,
          ),
        fieldGap,
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          decoration: InputDecoration(labelText: l.moves_sheet_amount(widget.asset.currency)),
          onChanged: (_) => setState(() {}),
          validator: (typed) => aboveZeroProblem(context, typed),
        ),
        fieldGap,
        InkWell(
          onTap: () async {
            final today = CalendarDate.of(ref.read(clockProvider)());
            final picked = await showDatePicker(
              context: context,
              initialDate: _date.forPicker,
              firstDate: DateTime(1970),
              lastDate: today.forPicker,
            );
            if (picked != null) setState(() => _date = CalendarDate.of(picked));
          },
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.moves_sheet_date,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_date)),
          ),
        ),
        fieldGap,
        BankRowPicker(rows: _bank, enabled: !_busy),
        CardNote(valueRuleText(context, widget.rule)),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online || _bank.looking || choices.isEmpty
              ? null
              : () => _save(choices),
          child: Text(
            _busy ? l.common_saving : (_add ? l.moves_sheet_saveAdd : l.moves_sheet_saveTakeOut),
          ),
        ),
        const OfflineNote(),
      ],
    );
  }
}
