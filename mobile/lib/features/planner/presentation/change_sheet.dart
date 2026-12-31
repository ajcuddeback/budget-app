import 'package:flutter/services.dart' show LengthLimitingTextInputFormatter;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/bills/domain/bill.dart' show ScheduleKind;
import 'package:nightjar/features/bills/domain/requests.dart' show ScheduleForm;
import 'package:nightjar/features/bills/presentation/schedule_fields.dart';
import 'package:nightjar/features/planner/data/planner_repository.dart';
import 'package:nightjar/features/planner/domain/planner.dart';
import 'package:nightjar/features/planner/domain/requests.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/year_month.dart';

/// What the change sheet is open on.
final class ChangeTarget {
  const ChangeTarget({
    required this.type,
    required this.kind,
    this.targetId,
    this.existing,
    this.base,
    this.real,
  });

  final TargetType type;
  final ChangeKind kind;

  /// The line it was opened from, or null for an add.
  final String? targetId;

  /// A change that already exists for this item: saving replaces it.
  final ScenarioChange? existing;

  /// What the form starts from: the real item with the change's own values over it.
  final RealItem? base;

  /// The real item, to send only what differs. Null for an add.
  final RealItem? real;
}

/// Add, change or retire a bill, income source or envelope, or change the debt plan's extra, in the
/// scenario (planner.md, UI). **Nothing here touches the real budget**, and the sheet says so.
///
/// An edit starts from the real item and sends only the fields that differ from it, so every other
/// field keeps following the real plan. Amounts are the strings typed. The real bill and income
/// sheets are not reused: they carry a category, a paying account, a pay link and hourly pay, none
/// of which a scenario can express, so showing them would promise what is not kept.
class ChangeSheet extends ConsumerStatefulWidget {
  const ChangeSheet({
    required this.scenarioId,
    required this.target,
    required this.month,
    super.key,
  });

  final String scenarioId;
  final ChangeTarget target;

  /// The month the scenario screen is looking at: an envelope belongs to one.
  final YearMonth month;

  @override
  ConsumerState<ChangeSheet> createState() => _ChangeSheetState();
}

class _ChangeSheetState extends ConsumerState<ChangeSheet> {
  final _form = GlobalKey<FormState>();
  late final _name = TextEditingController(text: widget.target.base?.name ?? '');
  late final _amount = TextEditingController(text: trimAmount(widget.target.base?.amount ?? ''));
  late ScheduleForm _schedule = switch (widget.target.base?.schedule) {
    final schedule? => ScheduleForm.of(schedule),
    null => const ScheduleForm(),
  };
  late CalendarDate? _startDate = _parse(widget.target.base?.startDate);
  // An edit made before keeps its "from when": replacing the change must not quietly drop it.
  // A bill's amount applies from today unless said otherwise, by the real bill's rule (#85).
  late CalendarDate? _date =
      _parse(widget.target.existing?.payload.effectiveFrom) ??
      (_t.type == TargetType.bill && _t.kind == ChangeKind.edit
          ? CalendarDate.of(ref.read(clockProvider)())
          : null);
  // A bill's "Ends on" (#85): the change's own, else the real bill's.
  late CalendarDate? _endDate = _parse(widget.target.base?.endDate);
  // A goal's plan changes from this month on (#136): the change's own, else the month on screen.
  late String _goalMonth = _t.base?.period ?? widget.month.wire;
  bool _nothingChanged = false;
  bool _missingDate = false;
  AppError? _error;
  bool _busy = false;

  ChangeTarget get _t => widget.target;

  bool get _isRetire => _t.kind == ChangeKind.remove;

  bool get _isGoal => _t.type == TargetType.goal;

  bool get _hasPlanFields =>
      !_isRetire && (_t.type == TargetType.bill || _t.type == TargetType.income);

  bool get _hasName => !_isRetire && _t.type != TargetType.debtPlan && !_envelopeEdit && !_isGoal;

  bool get _envelopeEdit => _t.type == TargetType.envelope && _t.kind == ChangeKind.edit;

  static CalendarDate? _parse(String? iso) {
    if (iso == null) return null;
    try {
      return CalendarDate.parse(iso);
    } on FormatException {
      return null;
    }
  }

  @override
  void dispose() {
    _name.dispose();
    _amount.dispose();
    super.dispose();
  }

  Future<CalendarDate?> _pick(CalendarDate current) async {
    final picked = await showDatePicker(
      context: context,
      initialDate: current.forPicker,
      firstDate: DateTime(1970),
      lastDate: DateTime(2100),
    );
    return picked == null ? null : CalendarDate.of(picked);
  }

  Future<void> _save() async {
    if (_busy) return;
    final valid = _form.currentState?.validate() ?? false;
    final retireNeedsDate = _isRetire && _t.type == TargetType.income && _date == null;
    final scheduleIncomplete = _hasPlanFields && _schedule.missing.isNotEmpty;
    setState(() => _missingDate = retireNeedsDate);
    if (!valid || retireNeedsDate || scheduleIncomplete) return;
    final form = ChangeForm(
      name: _name.text,
      amount: _amount.text,
      schedule: _schedule,
      // A one-time item's date is its own start: no start date is sent (#104).
      startDate:
          _schedule.kind == ScheduleKind.oneTime || _schedule.kind == ScheduleKind.everyNMonths
          ? null
          : _startDate,
      date: _date,
      endDate: _endDate,
      month: _isGoal ? _goalMonth : null,
    );
    final payload = buildPayload(
      type: _t.type,
      kind: _t.kind,
      form: form,
      real: _t.real,
      month: widget.month.wire,
    );
    if (payload == null) {
      setState(() => _nothingChanged = true);
      return;
    }
    setState(() {
      _nothingChanged = false;
      _busy = true;
      _error = null;
    });
    final writer = ref.read(plannerWriterProvider);
    try {
      final existing = _t.existing;
      if (existing != null && _t.kind != ChangeKind.remove) {
        // A date the change had and the sheet now leaves empty is cleared out loud (#85).
        await writer.replaceChange(
          widget.scenarioId,
          existing,
          clearingDates(payload, existing, form),
        );
      } else {
        // One change per item: taking the earlier one out first lets this one stand alone.
        if (existing != null) await writer.removeChange(widget.scenarioId, existing);
        await writer.addChange(
          widget.scenarioId,
          kind: _t.kind,
          type: _t.type,
          payload: payload,
          targetId: _t.targetId,
        );
      }
      if (mounted) Navigator.of(context).pop('');
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  String get _goalName => _t.real?.name ?? _t.existing?.subject ?? '';

  String _title() {
    final l = context.l10n;
    final add = _t.kind == ChangeKind.add;
    return switch (_t.type) {
      TargetType.bill => add ? l.planner_dialog_addBill : l.planner_dialog_editBill,
      TargetType.income =>
        _isRetire
            ? l.planner_dialog_retireIncome
            : (add ? l.planner_dialog_addIncome : l.planner_dialog_editIncome),
      TargetType.envelope => add ? l.planner_dialog_addEnvelope : l.planner_dialog_editEnvelope,
      TargetType.debtPlan => l.planner_dialog_debtPlan,
      TargetType.goal => l.planner_dialog_goal(_goalName),
    };
  }

  Widget _dateField({
    required String label,
    required CalendarDate? value,
    required VoidCallback onTap,
    String? hint,
    String? error,
    VoidCallback? onClear,
  }) => Semantics(
    button: true,
    label: label,
    excludeSemantics: true,
    value: value == null ? null : context.date(value),
    onTap: onTap,
    child: InkWell(
      onTap: onTap,
      child: InputDecorator(
        decoration: InputDecoration(
          labelText: label,
          helperText: hint,
          helperMaxLines: 3,
          errorText: error,
          suffixIcon: onClear == null || value == null
              ? const Icon(Icons.calendar_today_outlined)
              : IconButton(
                  tooltip: MaterialLocalizations.of(context).deleteButtonTooltip,
                  icon: const Icon(Icons.clear),
                  onPressed: onClear,
                ),
        ),
        child: Text(value == null ? '' : context.date(value)),
      ),
    ),
  );

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final today = CalendarDate.of(ref.watch(clockProvider)());
    final amountLabel = _t.type == TargetType.debtPlan
        ? l.planner_dialog_extra
        : (_isGoal ? l.planner_dialog_goalAmount : l.planner_dialog_amount);
    // This month and the 24 after it, plus the month a change already has if it is outside them.
    final thisMonth = YearMonth.of(today);
    final months = [
      for (final m in monthOptions(thisMonth)) m.wire,
      if (YearMonth.tryParse(_goalMonth) != null &&
          !monthOptions(thisMonth).any((m) => m.wire == _goalMonth))
        _goalMonth,
    ]..sort();
    return SheetFrame(
      title: _title(),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        NoticeBanner(text: l.planner_banner, icon: Icons.science_outlined),
        fieldGap,
        if (_t.type == TargetType.envelope)
          Padding(
            padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s4),
            child: Text(
              l.planner_dialog_forMonth(widget.month.long(context.localeName)),
              style: Theme.of(context).textTheme.bodyMedium,
            ),
          ),
        if (_isGoal) ...[
          DropdownButtonFormField<String>(
            initialValue: _goalMonth,
            decoration: InputDecoration(labelText: l.planner_dialog_goalFrom),
            items: [
              for (final m in months)
                DropdownMenuItem(value: m, child: Text(monthText(m, context.localeName))),
            ],
            onChanged: (value) => setState(() => _goalMonth = value ?? _goalMonth),
          ),
          fieldGap,
        ],
        if (_hasName) ...[
          TextFormField(
            controller: _name,
            textCapitalization: TextCapitalization.sentences,
            inputFormatters: [LengthLimitingTextInputFormatter(120)],
            decoration: InputDecoration(labelText: l.planner_dialog_name),
            validator: (value) => (value ?? '').trim().isEmpty ? l.validation_required : null,
          ),
          fieldGap,
        ],
        if (!_isRetire) ...[
          TextFormField(
            controller: _amount,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: amountLabel,
              helperText: _isGoal ? l.planner_dialog_goalHint : null,
              helperMaxLines: 3,
            ),
            validator: (value) => amountProblem(context, value),
          ),
          fieldGap,
        ],
        if ((_t.type == TargetType.income || _t.type == TargetType.bill) &&
            _t.kind == ChangeKind.edit) ...[
          _dateField(
            label: l.planner_dialog_from,
            hint: l.planner_dialog_fromHint,
            value: _date,
            onTap: () async {
              final picked = await _pick(_date ?? today);
              if (picked != null) setState(() => _date = picked);
            },
            onClear: () => setState(() => _date = null),
          ),
          fieldGap,
        ],
        if (_hasPlanFields) ...[
          ScheduleFields(
            heading: _t.type == TargetType.bill ? l.bills_schedule : l.bills_income_schedule,
            value: _schedule,
            income: _t.type == TargetType.income,
            onChanged: (next) => setState(() => _schedule = next),
          ),
          fieldGap,
          // Every few months starts on its first due date, as on the web (#210).
          if (_schedule.kind != ScheduleKind.oneTime &&
              _schedule.kind != ScheduleKind.everyNMonths) ...[
            _dateField(
              label: l.planner_dialog_start,
              value: _startDate,
              onTap: () async {
                final picked = await _pick(_startDate ?? today);
                if (picked != null) setState(() => _startDate = picked);
              },
              onClear: () => setState(() => _startDate = null),
            ),
            fieldGap,
            if (_t.type == TargetType.bill) ...[
              _dateField(
                label: l.bills_endsOn,
                hint: l.bills_endsOnHint,
                value: _endDate,
                onTap: () async {
                  final picked = await _pick(_endDate ?? today);
                  if (picked != null) setState(() => _endDate = picked);
                },
                onClear: () => setState(() => _endDate = null),
              ),
              fieldGap,
            ],
          ],
        ],
        if (_isRetire && _t.type == TargetType.income) ...[
          _dateField(
            label: l.planner_dialog_lastPay,
            hint: l.planner_dialog_lastPayHint,
            value: _date,
            error: _missingDate ? l.validation_required : null,
            onTap: () async {
              final picked = await _pick(_date ?? today);
              if (picked != null) {
                setState(() {
                  _date = picked;
                  _missingDate = false;
                });
              }
            },
          ),
          fieldGap,
        ],
        if (_nothingChanged) ...[
          NoticeBanner(text: l.planner_dialog_nothingChanged, icon: Icons.info_outline),
          fieldGap,
        ],
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.common_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
