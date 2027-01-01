import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/accounts/domain/balance_correction.dart';
import 'package:nightjar/features/accounts/domain/requests.dart';
import 'package:nightjar/features/accounts/presentation/balance_field.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

/// How long a pause in typing is before the preview is asked for.
const Duration correctBalanceDebounce = Duration(milliseconds: 400);

/// Opens **Correct balance**. Pops with the notice to show, or null when nothing was recorded.
Future<String?> showCorrectBalanceSheet(
  BuildContext context,
  Account account, {
  String? statedBalance,
  CalendarDate? asOf,
}) => openSheet(
  context,
  CorrectBalanceSheet(account: account, statedBalance: statedBalance, asOf: asOf),
);

/// **Correct balance** (accounts.md, Correct balance, #133): the bank's figure and the day it was
/// true, and the server records one correction row for the difference.
///
/// - **No money arithmetic here.** Once the amount and date are valid, the server's preview is
///   asked for (after a pause in typing) and its figures are shown as sent.
/// - **Save needs a preview that shows a difference.** A zero difference says it already matches
///   and the button stays off; a `422 balance-already-matches` on save lands in the same state.
/// - The amount is text, sent as typed (ADR-0006), with the sign the choice beside it gives
///   ([BalanceField], #147). A card is asked what is **owed**, as the bank shows it, and its
///   figures read as owed too: owing 523.10 is sent as `-523.10`. The date is never after today.
class CorrectBalanceSheet extends ConsumerStatefulWidget {
  const CorrectBalanceSheet({required this.account, this.statedBalance, this.asOf, super.key});

  final Account account;

  /// Filled in from the bank's figure and day, for the person to check before saving.
  final String? statedBalance;
  final CalendarDate? asOf;

  @override
  ConsumerState<CorrectBalanceSheet> createState() => _CorrectBalanceSheetState();
}

class _CorrectBalanceSheetState extends ConsumerState<CorrectBalanceSheet> {
  final _form = GlobalKey<FormState>();
  late final BalanceController _stated = BalanceController(card: _card);
  final _note = TextEditingController();
  late CalendarDate _date;
  Timer? _debounce;

  /// Which request the screen is waiting for: an older answer arriving late is dropped.
  int _asked = 0;
  BalanceCorrectionFigures? _figures;
  bool _asking = false;
  bool _matchesNow = false;
  AppError? _previewError;
  AppError? _error;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    final today = CalendarDate.of(ref.read(clockProvider)());
    final from = widget.asOf;
    _date = from == null || from.compareTo(today) > 0 ? today : from;
    final stated = widget.statedBalance;
    if (stated != null) {
      _stated.fill(stated);
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _changed();
      });
    }
  }

  @override
  void dispose() {
    _debounce?.cancel();
    _stated.dispose();
    _note.dispose();
    super.dispose();
  }

  bool get _card => widget.account.type == 'CREDIT_CARD';

  bool get _valid => _stated.figure.text.trim().isNotEmpty && isOpeningBalance(_stated.ledger);

  /// Anything typed makes the last preview stale: drop it and ask again after a pause.
  void _changed() {
    _debounce?.cancel();
    _asked++;
    setState(() {
      _figures = null;
      _matchesNow = false;
      _previewError = null;
      _asking = _valid;
    });
    if (_valid) _debounce = Timer(correctBalanceDebounce, _preview);
  }

  Future<void> _preview() async {
    final mine = ++_asked;
    final stated = _stated.ledger;
    final asOf = _date;
    try {
      final figures = await ref
          .read(accountsWriterProvider)
          .previewCorrection(widget.account, statedBalance: stated, asOf: asOf);
      if (!mounted || mine != _asked) return;
      setState(() {
        _figures = figures;
        _matchesNow = figures.matches;
        _asking = false;
      });
    } on AppError catch (error) {
      if (!mounted || mine != _asked) return;
      setState(() {
        _asking = false;
        if (error.code == 'balance-already-matches') {
          _matchesNow = true;
        } else {
          _previewError = error;
        }
      });
    }
  }

  Future<void> _pickDate() async {
    final today = CalendarDate.of(ref.read(clockProvider)());
    final picked = await showDatePicker(
      context: context,
      initialDate: _date.forPicker,
      firstDate: DateTime(1970),
      // Nothing after today: the server allows a day of slack, and the phone offers none.
      lastDate: today.forPicker,
    );
    if (picked == null) return;
    final chosen = CalendarDate.of(picked);
    _date = chosen.compareTo(today) > 0 ? today : chosen;
    _changed();
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(accountsWriterProvider)
          .correctBalance(
            widget.account,
            statedBalance: _stated.ledger,
            asOf: _date,
            note: _note.text,
          );
      if (mounted) Navigator.of(context).pop(l.accounts_correctBalance_saved);
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() {
        if (error.code == 'balance-already-matches') {
          _matchesNow = true;
        } else {
          _error = error;
        }
      });
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// The server's figure without its sign, for a card's "owed" wording. Formatting, not arithmetic.
  static Money _unsigned(Money money) => Money(money.amount.abs(), money.currency);

  /// A card reads as owed, the way the field asked for it; zero is nothing owed, never in credit.
  String _have(BuildContext context, Money balance) {
    final l = context.l10n;
    if (!_card) return l.accounts_correctBalance_have(context.money(balance));
    final figure = context.money(_unsigned(balance));
    return balance.amount.sign > 0
        ? l.accounts_correctBalance_haveInCredit(figure)
        : l.accounts_correctBalance_haveOwed(figure);
  }

  /// On a card a negative correction adds to what is owed.
  String _difference(BuildContext context, Money difference) {
    final l = context.l10n;
    if (!_card) return l.accounts_correctBalance_difference(context.money(difference));
    final figure = context.money(_unsigned(difference));
    return difference.isNegative
        ? l.accounts_correctBalance_moreOwed(figure)
        : l.accounts_correctBalance_lessOwed(figure);
  }

  String _later(BuildContext context, CalendarDate asOf, Money balance) {
    final l = context.l10n;
    final date = context.date(asOf);
    if (!_card) return l.accounts_correctBalance_later(date, context.money(balance));
    final figure = context.money(_unsigned(balance));
    return balance.amount.sign > 0
        ? l.accounts_correctBalance_laterInCredit(date, figure)
        : l.accounts_correctBalance_laterOwed(date, figure);
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final online = canWriteNow(ref);
    final figures = _figures;
    final canSave = online && !_busy && figures != null && !_matchesNow && !figures.matches;
    return SheetFrame(
      title: l.accounts_correctBalance_heading(widget.account.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        Sentence(l.accounts_correctBalance_lede),
        fieldGap,
        BalanceField(
          controller: _stated,
          label: _card ? l.accounts_correctBalance_owed : l.accounts_correctBalance_stated,
          onChanged: _changed,
          validator: (ledger) => _stated.figure.text.trim().isEmpty
              ? l.validation_required
              : (isOpeningBalance(ledger) ? null : l.validation_amount),
        ),
        fieldGap,
        InkWell(
          onTap: _busy ? null : _pickDate,
          child: Semantics(
            button: true,
            label: '${l.accounts_correctBalance_asOf}, ${context.date(_date)}',
            excludeSemantics: true,
            child: InputDecorator(
              decoration: InputDecoration(
                labelText: l.accounts_correctBalance_asOf,
                suffixIcon: const Icon(Icons.calendar_today_outlined),
              ),
              child: Text(context.date(_date)),
            ),
          ),
        ),
        fieldGap,
        TextFormField(
          controller: _note,
          maxLength: 500,
          buildCounter: nearLimitCounter,
          maxLines: null,
          decoration: InputDecoration(labelText: l.accounts_correctBalance_note),
        ),
        fieldGap,
        Semantics(
          liveRegion: true,
          container: true,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (_asking) const LinearProgressIndicator(),
              if (_previewError != null)
                NoticeBanner(
                  text: writeFailureText(context, ref, _previewError!),
                  icon: Icons.error_outline,
                ),
              if (_matchesNow)
                Text(l.accounts_correctBalance_matches, style: text.titleMedium)
              else if (figures != null) ...[
                Text(_have(context, figures.balanceAsOf), style: text.bodyLarge),
                const SizedBox(height: 4),
                Text(_difference(context, figures.difference), style: text.titleMedium),
                if (figures.laterEntries) ...[
                  const SizedBox(height: 4),
                  Text(
                    _later(context, figures.asOf, figures.balance),
                    style: text.bodySmall?.copyWith(color: c.ink2),
                  ),
                ],
              ],
            ],
          ),
        ),
        fieldGap,
        FilledButton(
          onPressed: canSave ? _save : null,
          child: Text(_busy ? l.common_saving : l.accounts_correctBalance_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
