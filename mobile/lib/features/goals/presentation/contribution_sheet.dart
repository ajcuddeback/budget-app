import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/session/last_account.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/presentation/account_choice.dart';
import 'package:nightjar/features/bank/domain/bank.dart';
import 'package:nightjar/features/bank/presentation/bank_row_offer.dart';
import 'package:nightjar/features/goals/data/goals_repository.dart';
import 'package:nightjar/features/goals/domain/goal.dart';
import 'package:nightjar/features/goals/domain/requests.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/year_month.dart';

/// *Set money aside*, or *Take money out* — one sheet, two directions (goals.md, detail).
///
/// - **Setting aside opens with this month's still-to-come**: one tap records the plan's amount.
/// - **Taking out is its own sheet**, not a minus sign typed into the first: the field is unsigned.
/// - **Recording writes no transaction and moves no account** (ADR-0035), and the sheet says so.
class ContributionSheet extends ConsumerStatefulWidget {
  const ContributionSheet({required this.goal, required this.direction, super.key});

  final Goal goal;
  final ContributionDirection direction;

  @override
  ConsumerState<ContributionSheet> createState() => _ContributionSheetState();
}

class _ContributionSheetState extends ConsumerState<ContributionSheet> {
  final _form = GlobalKey<FormState>();

  /// What is still to come this month, when setting aside and there is any.
  late final String? _stillToCome =
      widget.direction == ContributionDirection.into &&
          isPositiveWire(widget.goal.thisPeriod.stillToCome)
      ? widget.goal.thisPeriod.stillToCome
      : null;
  late final _amount = TextEditingController(
    text: _stillToCome == null ? '' : trimAmount(_stillToCome),
  );
  final _note = TextEditingController();
  late CalendarDate _date = CalendarDate.of(ref.read(clockProvider)());
  AppError? _error;
  bool _busy = false;

  /// "From", once chosen; until then the account last used here, while it is still offered.
  String? _from;

  bool get _into => widget.direction == ContributionDirection.into;

  late final BankRows _bank = BankRows.of(ref, () => mounted ? setState(() {}) : null);

  /// Money that moves between two accounts: each side may already be in from the bank.
  List<BankLeg> _legs(List<Account> accounts) {
    final choices = _fromChoices(accounts);
    Account? named(String id) => accounts.where((a) => a.id == id).firstOrNull;
    final keptIn = widget.goal.accountId == null ? null : named(widget.goal.accountId!);
    BankLeg? leg(Account? account, {required bool out}) =>
        bankLeg(account, out: out, amount: _amount.text, date: _date);
    if (_into) {
      if (!_offersFrom) return const [];
      final from = _fromNow(choices);
      // Set aside where it already is: an earmark, and no money moves.
      if (from == widget.goal.accountId) return const [];
      return bankLegs([leg(named(from), out: true), leg(keptIn, out: false)]);
    }
    final into = _intoNow(choices);
    if (into == widget.goal.accountId) return const [];
    return bankLegs([
      if (widget.goal.accountId != null) leg(keptIn, out: true),
      leg(named(into), out: false),
    ]);
  }

  /// "Into", once chosen (`''` is none); until then the goal's own account when it has one (#89).
  String? _intoId;

  /// "Into" is offered on every withdrawal; a goal kept in no account simply defaults to none.
  bool get _offersInto => !_into;

  String _intoNow(List<Account> choices) {
    final chosen = _intoId;
    if (chosen != null) return choices.any((a) => a.id == chosen) ? chosen : '';
    final keptIn = widget.goal.accountId;
    return keptIn != null && choices.any((a) => a.id == keptIn) ? keptIn : '';
  }

  /// "From" is offered when setting aside for a goal kept in an account (money-flow.md, step 3).
  bool get _offersFrom => _into && widget.goal.accountId != null;

  List<Account> _fromChoices(List<Account> accounts) =>
      payableAccounts(accounts, widget.goal.currency);

  String _fromNow(List<Account> choices) =>
      _from ??
      ref.read(lastAccountProvider.notifier).pick(AccountAction.goalContribution, [
        for (final account in choices) account.id,
      ]);

  @override
  void dispose() {
    _amount.dispose();
    _note.dispose();
    _bank.dispose();
    super.dispose();
  }

  Future<void> _pickDate() async {
    final picked = await showDatePicker(
      context: context,
      initialDate: _date.forPicker,
      firstDate: DateTime(1970),
      lastDate: DateTime(2100),
    );
    if (picked != null) setState(() => _date = CalendarDate.of(picked));
  }

  Future<void> _save() async {
    if (_busy || _bank.looking || !(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    final known = ref.read(accountsProvider).data ?? const <Account>[];
    final from = _offersFrom ? _fromNow(_fromChoices(known)) : '';
    final into = _offersInto ? _intoNow(_fromChoices(known)) : '';
    try {
      await ref
          .read(goalsWriterProvider)
          .contribute(
            widget.goal,
            contributionBody(
              amount: _amount.text,
              date: _date,
              direction: widget.direction,
              note: _note.text,
              fromAccountId: from,
              intoAccountId: into,
              bankMatchTokens: _bank.tokens,
              bankRowsDeclined: _bank.declined,
            ),
          );
      if (_offersFrom) {
        await ref.read(lastAccountProvider.notifier).remember(AccountAction.goalContribution, from);
      }
      if (mounted) {
        Navigator.of(context)
            .pop(_into ? l.goals_contribute_recordedIn : l.goals_contribute_recordedOut);
      }
    } on AppError catch (error) {
      if (error.code == 'bank-match-stale') _bank.again();
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// The household's accounts, watched only when "From" is offered.
  List<Account> _accounts() =>
      _offersFrom ? ref.watch(accountsProvider).data ?? const <Account>[] : const <Account>[];

  /// Taking money out into no account, or into the goal's own, where it already is: nothing moves.
  bool _movesNothingOut(String into) => into.isEmpty || into == widget.goal.accountId;

  /// "Into": where a withdrawal's money goes (#89). Optional, and defaulted to the goal's own account.
  List<Widget> _intoField(BuildContext context) {
    if (!_offersInto) return const [];
    final l = context.l10n;
    final choices = _fromChoices(ref.watch(accountsProvider).data ?? const <Account>[]);
    final chosen = _intoNow(choices);
    // #93: another account moves money, so say what it records. The goal's own account, or none,
    // gets the "Recorded against the goal only" note instead.
    final keptId = widget.goal.accountId;
    final named = choices.where((a) => a.id == chosen).firstOrNull;
    final keptName = choices.where((a) => a.id == keptId).map((a) => a.name).firstOrNull;
    final hint = named == null || named.id == keptId
        ? null
        : keptId == null
        ? l.goals_withdraw_intoDepositHint(named.name)
        : l.goals_withdraw_intoHint(keptName ?? '', named.name);
    return [
      DropdownButtonFormField<String>(
        key: ValueKey('into-$chosen'),
        initialValue: chosen,
        isExpanded: true,
        decoration: InputDecoration(
          labelText: l.goals_withdraw_into,
          helperText: hint,
          helperMaxLines: 3,
        ),
        items: [
          DropdownMenuItem(value: '', child: Text(l.goals_withdraw_intoNone)),
          for (final account in choices)
            DropdownMenuItem(value: account.id, child: Text(account.label)),
        ],
        onChanged: (value) => setState(() => _intoId = value ?? ''),
      ),
      fieldGap,
    ];
  }

  List<Widget> _fromField(BuildContext context) {
    if (!_offersFrom) return const [];
    final l = context.l10n;
    ref.watch(lastAccountProvider);
    final accounts = _accounts();
    final choices = _fromChoices(accounts);
    final keptInId = widget.goal.accountId!;
    final keptIn = accounts.where((a) => a.id == keptInId).map((a) => a.name).firstOrNull ?? '';
    final chosen = _fromNow(choices);
    return [
      DropdownButtonFormField<String>(
        key: ValueKey('from-$chosen'),
        initialValue: chosen,
        isExpanded: true,
        decoration: InputDecoration(
          labelText: l.goals_contribute_from,
          helperText: chosen == keptInId
              ? l.goals_contribute_earmark(keptIn)
              : l.goals_contribute_fromHint(keptIn),
          helperMaxLines: 4,
        ),
        items: [
          DropdownMenuItem(value: '', child: Text(l.moneyFlow_notFromAnAccount)),
          for (final account in choices)
            DropdownMenuItem(value: account.id, child: Text(account.name)),
        ],
        onChanged: (value) => setState(() => _from = value ?? ''),
      ),
      fieldGap,
    ];
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final goal = widget.goal;
    final planned = _stillToCome;
    ref.watch(lastAccountProvider);
    _bank.ask(
      _legs(
        _offersFrom || _offersInto
            ? ref.watch(accountsProvider).data ?? const <Account>[]
            : const [],
      ),
      online: online,
    );
    return SheetFrame(
      title: _into ? l.goals_contribute_inTitle(goal.name) : l.goals_contribute_outTitle(goal.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        if (planned != null) ...[
          Sentence(
            l.goals_contribute_prefilled(
              monthText(goal.thisPeriod.period, context.localeName),
              context.money(goal.money(planned)),
            ),
          ),
          fieldGap,
        ],
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(labelText: l.goals_contribute_amount),
          validator: (value) => amountProblem(context, value),
          onChanged: (_) => setState(() {}),
        ),
        fieldGap,
        InkWell(
          onTap: _pickDate,
          child: InputDecorator(
            decoration: InputDecoration(
              labelText: l.goals_contribute_date,
              suffixIcon: const Icon(Icons.calendar_today_outlined),
            ),
            child: Text(context.date(_date)),
          ),
        ),
        fieldGap,
        TextFormField(
          controller: _note,
          maxLength: 500,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.goals_contribute_note),
        ),
        ..._fromField(context),
        ..._intoField(context),
        if (_offersInto
            ? _movesNothingOut(
                _intoNow(_fromChoices(ref.watch(accountsProvider).data ?? const <Account>[])),
              )
            : (!_offersFrom || _fromNow(_fromChoices(_accounts())).isEmpty))
          CardNote(l.goals_contribute_noLedger),
        fieldGap,
        BankRowPicker(rows: _bank, enabled: !_busy),
        FilledButton(
          onPressed: _busy || !online || _bank.looking ? null : _save,
          child: Text(
            _busy
                ? l.common_saving
                : (_into ? l.goals_contribute_inSave : l.goals_contribute_outSave),
          ),
        ),
        const OfflineNote(),
      ],
    );
  }
}
