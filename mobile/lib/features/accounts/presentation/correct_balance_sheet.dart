import 'dart:async';

import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/accounts/domain/balance_correction.dart';
import 'package:budget_owl/features/accounts/domain/requests.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/write_failure.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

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
/// - The amount is text, signed, sent as typed (ADR-0006). The date is never after today.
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
  final _stated = TextEditingController();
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
      _stated.text = stated;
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

  bool get _valid => isOpeningBalance(_stated.text);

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
    final stated = _stated.text.trim();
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
            statedBalance: _stated.text,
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
        TextFormField(
          controller: _stated,
          keyboardType: const TextInputType.numberWithOptions(decimal: true, signed: true),
          autocorrect: false,
          decoration: InputDecoration(labelText: l.accounts_correctBalance_stated),
          onChanged: (_) => _changed(),
          validator: (typed) => (typed ?? '').trim().isEmpty
              ? l.validation_required
              : (isOpeningBalance(typed!) ? null : l.validation_amount),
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
                Text(
                  l.accounts_correctBalance_have(context.money(figures.balanceAsOf)),
                  style: text.bodyLarge,
                ),
                const SizedBox(height: 4),
                Text(
                  l.accounts_correctBalance_difference(context.money(figures.difference)),
                  style: text.titleMedium,
                ),
                if (figures.laterEntries) ...[
                  const SizedBox(height: 4),
                  Text(
                    l.accounts_correctBalance_later(
                      context.date(figures.asOf),
                      context.money(figures.balance),
                    ),
                    style: text.bodySmall?.copyWith(color: c.muted),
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
