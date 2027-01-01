import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/money/money.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/assets/data/assets_repository.dart';
import 'package:nightjar/features/assets/domain/asset.dart';
import 'package:nightjar/features/assets/domain/vehicle.dart';
import 'package:nightjar/features/assets/presentation/asset_text.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';

/// **About this car** (#151, assets.md "Vehicle value"), on the car's value screen: what it is, the
/// end of its VIN, what was paid, and its estimate. A writer edits it in a sheet. Shown only when
/// the server sent the car's details: a server a release behind shows the screen as before.
class VehicleCard extends ConsumerWidget {
  const VehicleCard({required this.asset, required this.canWrite, this.onSaved, super.key});

  final Asset asset;
  final bool canWrite;

  /// What the sheet said, once it saved.
  final ValueChanged<String>? onSaved;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final v = asset.vehicle!;
    final price = v.purchasePrice;
    final bought = v.purchaseDate;
    final title = v.title;
    final said = v.boughtNew;
    return PlanCard(
      title: l.assets_vehicle_title,
      children: [
        if (title != null) Sentence(title) else CardNote(l.assets_vehicle_none),
        if (v.vinEnding != null) CardNote(l.assets_vehicle_vinEnding(v.vinEnding!)),
        if (price != null && bought != null)
          CardNote(
            [
              l.assets_vehicle_bought(
                context.money(Money.fromWire(price, asset.currency)),
                context.date(CalendarDate.parse(bought)),
              ),
              if (said == true) l.assets_vehicle_boughtNew,
              if (said == false) l.assets_vehicle_boughtUsed,
            ].join(' · '),
          ),
        Sentence(estimateText(context, asset) ?? l.assets_vehicle_notEstimated),
        if (asset.estimate == 'DEPRECIATION' && v.estimateShowsFrom != null)
          CardNote(
            l.assets_vehicle_showsFrom(context.date(CalendarDate.parse(v.estimateShowsFrom!))),
          ),
        if (canWrite && !asset.sold) ...[
          const SizedBox(height: SpaceTokens.s2),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(
              onPressed: () async {
                final saved = await openSheet(context, VehicleSheet(asset: asset));
                if (saved != null) onSaved?.call(saved);
              },
              child: Text(l.assets_vehicle_edit),
            ),
          ),
        ],
      ],
    );
  }
}

/// A car's details and its estimate, saved together — the web's vehicle card form.
///
/// - **The VIN field starts empty**: the server sends only the last six characters, and an empty
///   field keeps the saved VIN. Forgetting it is a tick of its own.
/// - **Look up** is offered only while the administrator has VIN lookup on, sends nothing until it
///   is tapped, and only ever sends the VIN, through the server (ADR-0073). It fills what it knew;
///   nothing is saved until Save.
/// - **Estimate its value for me** asks for what was paid and when; the curve is the server's.
class VehicleSheet extends ConsumerStatefulWidget {
  const VehicleSheet({required this.asset, this.startEstimating = false, super.key});

  final Asset asset;

  /// Opened from the Assets list's "Estimate its value from what you paid": ticked (#173).
  final bool startEstimating;

  @override
  ConsumerState<VehicleSheet> createState() => _VehicleSheetState();
}

class _VehicleSheetState extends ConsumerState<VehicleSheet> {
  final _form = GlobalKey<FormState>();
  late final VehicleForm _start = VehicleForm.from(widget.asset);
  final _vin = TextEditingController();
  late final _year = TextEditingController(text: _start.modelYear);
  late final _make = TextEditingController(text: _start.make);
  late final _model = TextEditingController(text: _start.model);
  late final _trim = TextEditingController(text: _start.trim);
  late final _price = TextEditingController(text: _start.purchasePrice);
  late final _rate = TextEditingController(text: _start.yearlyRate);
  late String _date = _start.purchaseDate;
  late Condition _condition = _start.condition;
  late bool _estimate = _start.estimate || widget.startEstimating;
  late String _startFrom = _start.startFrom;
  bool _forgetVin = false;
  bool _busy = false;
  bool _looking = false;
  bool _lookedUp = false;
  bool _tried = false;
  AppError? _error;

  @override
  void dispose() {
    for (final c in [_vin, _year, _make, _model, _trim, _price, _rate]) {
      c.dispose();
    }
    super.dispose();
  }

  VehicleForm get _value => VehicleForm(
    vin: _vin.text,
    forgetVin: _forgetVin,
    modelYear: _year.text,
    make: _make.text,
    model: _model.text,
    trim: _trim.text,
    purchasePrice: _price.text,
    purchaseDate: _date,
    condition: _condition,
    estimate: _estimate,
    yearlyRate: _rate.text,
    startFrom: _startFrom,
  );

  Future<void> _pickDate() async {
    final today = ref.read(clockProvider)();
    final picked = await showDatePicker(
      context: context,
      initialDate: DateTime.tryParse(_date) ?? today,
      firstDate: DateTime(1900),
      lastDate: today,
    );
    if (picked != null && mounted) setState(() => _date = CalendarDate.of(picked).toString());
  }

  Future<void> _lookUp() async {
    if (_looking || !isVin(_vin.text)) {
      _form.currentState?.validate();
      return;
    }
    setState(() {
      _looking = true;
      _lookedUp = false;
      _error = null;
    });
    try {
      final decoded = await ref.read(assetsWriterProvider).lookUpVin(normalizeVin(_vin.text));
      if (!mounted) return;
      final filled = _value.withDecoded(decoded);
      setState(() {
        _year.text = filled.modelYear;
        _make.text = filled.make;
        _model.text = filled.model;
        _trim.text = filled.trim;
        _lookedUp = true;
      });
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _looking = false);
    }
  }

  Future<void> _save() async {
    final l = context.l10n;
    setState(() => _tried = true);
    // The date is picked, not typed, so the form cannot check it; an estimate needs it.
    if (!(_form.currentState?.validate() ?? false) || (_estimate && _date.isEmpty)) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref.read(assetsWriterProvider).saveVehicle(widget.asset, _value);
      if (mounted) Navigator.of(context).pop(l.assets_vehicle_saved);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  String? _vinProblem(AppLocalizations l, String? typed) {
    final text = (typed ?? '').trim();
    return text.isEmpty || isVin(text) ? null : l.assets_vehicle_invalidVin;
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final lookup = ref.watch(vinLookupProvider).data;
    final canLookUp = lookup?.enabled ?? false;
    final ending = widget.asset.vehicle?.vinEnding;
    final dateMissing = _tried && _estimate && _date.isEmpty;
    return SheetFrame(
      title: l.assets_vehicle_title,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _vin,
          maxLength: 40,
          buildCounter: nearLimitCounter,
          autocorrect: false,
          enableSuggestions: false,
          textCapitalization: TextCapitalization.characters,
          decoration: InputDecoration(
            labelText: l.assets_vehicle_field_vin,
            helperText: ending == null
                ? l.assets_vehicle_field_vinHint
                : l.assets_vehicle_field_vinSaved(ending),
            helperMaxLines: 3,
          ),
          validator: (typed) => _vinProblem(l, typed),
        ),
        if (canLookUp) ...[
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(
              onPressed: _looking || _busy || !online ? null : _lookUp,
              child: Text(l.assets_vehicle_lookup),
            ),
          ),
          CardNote(l.assets_vehicle_sends, key: const ValueKey('vin-lookup-note')),
          if (_lookedUp) CardNote(l.assets_vehicle_lookedUp),
        ],
        if (ending != null)
          CheckboxListTile(
            value: _forgetVin,
            contentPadding: EdgeInsetsDirectional.zero,
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l.assets_vehicle_forgetVin),
            onChanged: (on) => setState(() => _forgetVin = on ?? false),
          ),
        fieldGap,
        TextFormField(
          controller: _year,
          maxLength: 4,
          buildCounter: nearLimitCounter,
          keyboardType: TextInputType.number,
          decoration: InputDecoration(labelText: l.assets_vehicle_field_modelYear),
          validator: (typed) => isModelYear(typed ?? '') ? null : l.assets_vehicle_invalidYear,
        ),
        fieldGap,
        TextFormField(
          controller: _make,
          maxLength: 60,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.assets_vehicle_field_make),
        ),
        fieldGap,
        TextFormField(
          controller: _model,
          maxLength: 60,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.assets_vehicle_field_model),
        ),
        fieldGap,
        TextFormField(
          controller: _trim,
          maxLength: 60,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.assets_vehicle_field_trim),
        ),
        fieldGap,
        TextFormField(
          controller: _price,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: '${l.assets_vehicle_field_purchasePrice} (${widget.asset.currency})',
          ),
          validator: (typed) => amountProblem(context, typed, required: _estimate),
        ),
        fieldGap,
        InkWell(
          onTap: _pickDate,
          child: ConstrainedBox(
            constraints: const BoxConstraints(minHeight: 48),
            child: InputDecorator(
              decoration: InputDecoration(
                labelText: l.assets_vehicle_field_purchaseDate,
                suffixIcon: const Icon(Icons.calendar_today_outlined),
                errorText: dateMissing ? l.validation_required : null,
              ),
              child: Text(_date.isEmpty ? '' : context.date(CalendarDate.parse(_date))),
            ),
          ),
        ),
        fieldGap,
        DropdownButtonFormField<Condition>(
          initialValue: _condition,
          isExpanded: true,
          decoration: InputDecoration(labelText: l.assets_vehicle_field_condition),
          items: [
            DropdownMenuItem(
              value: Condition.unknown,
              child: Text(l.assets_vehicle_condition_unknown),
            ),
            DropdownMenuItem(value: Condition.bought, child: Text(l.assets_vehicle_condition_new)),
            DropdownMenuItem(value: Condition.used, child: Text(l.assets_vehicle_condition_used)),
          ],
          onChanged: (picked) => setState(() => _condition = picked ?? _condition),
        ),
        fieldGap,
        CheckboxListTile(
          value: _estimate,
          contentPadding: EdgeInsetsDirectional.zero,
          controlAffinity: ListTileControlAffinity.leading,
          title: Text(l.assets_vehicle_estimate_toggle),
          subtitle: Text(l.assets_vehicle_estimate_note),
          onChanged: (on) => setState(() => _estimate = on ?? false),
        ),
        if (_estimate) ...[
          CardNote(l.assets_vehicle_estimate_how),
          fieldGap,
          TextFormField(
            controller: _rate,
            maxLength: 4,
            buildCounter: nearLimitCounter,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            decoration: InputDecoration(
              labelText: l.assets_vehicle_field_yearlyRate,
              helperText: l.assets_vehicle_field_yearlyRateHint,
            ),
            validator: (typed) {
              if ((typed ?? '').trim().isEmpty) return l.validation_required;
              return isYearlyRate(typed ?? '') ? null : l.assets_vehicle_invalidRate;
            },
          ),
          Text(l.assets_vehicle_startFrom, style: Theme.of(context).textTheme.titleSmall),
          RadioGroup<String>(
            groupValue: _startFrom,
            onChanged: (picked) => setState(() => _startFrom = picked ?? _startFrom),
            child: Column(
              children: [
                RadioListTile<String>(
                  value: 'PURCHASE',
                  title: Text(l.assets_vehicle_startFrom_PURCHASE),
                  contentPadding: EdgeInsetsDirectional.zero,
                ),
                RadioListTile<String>(
                  value: 'VALUE',
                  title: Text(l.assets_vehicle_startFrom_VALUE),
                  contentPadding: EdgeInsetsDirectional.zero,
                ),
              ],
            ),
          ),
          CardNote(l.assets_vehicle_estimate_typedOff),
        ],
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.assets_vehicle_save),
        ),
        const OfflineNote(),
        const SizedBox(height: SpaceTokens.s4),
      ],
    );
  }
}
