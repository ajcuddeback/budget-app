import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/dates/calendar_date.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/assets/data/assets_repository.dart';
import 'package:nightjar/features/assets/domain/asset.dart';
import 'package:nightjar/features/assets/presentation/account_field.dart';
import 'package:nightjar/features/assets/presentation/asset_text.dart';
import 'package:nightjar/features/debt/domain/debt.dart';
import 'package:nightjar/shared/figures.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/validation.dart';

/// Add an asset, or edit one (assets.md) — the web's asset dialog.
///
/// - **The kind is chosen once.** A metal holding asks for its metal, weight, unit and purity.
/// - **A live price is offered only for a metal**, and only while the administrator has live
///   prices on; otherwise the sheet says why. A live holding is in USD, so no currency is asked.
/// - **The secured debt is picked from a list**, never guessed from a name or a type.
class AssetSheet extends ConsumerStatefulWidget {
  const AssetSheet({
    required this.debts,
    required this.takenDebtIds,
    required this.baseCurrency,
    required this.livePrices,
    this.paidFields = false,
    this.asset,
    this.startFollowing = false,
    this.onCarDetails,
    super.key,
  });

  final Asset? asset;
  final List<Debt> debts;
  final Set<String> takenDebtIds;
  final String baseCurrency;
  final bool livePrices;

  /// Offer **What you paid** and **From** on a new metal holding: only a server that has them (#103).
  final bool paidFields;

  /// Opened from a home's "Follow house prices in your area": the box starts ticked (#173).
  final bool startFollowing;

  /// A car's VIN, price paid and estimate are in their own sheet: this closes this one and opens
  /// it (#173). Null offers no way there.
  final VoidCallback? onCarDetails;

  @override
  ConsumerState<AssetSheet> createState() => _AssetSheetState();
}

class _AssetSheetState extends ConsumerState<AssetSheet> {
  final _form = GlobalKey<FormState>();
  late final _name = TextEditingController(text: widget.asset?.name ?? '');
  late final _value = TextEditingController(
    text: widget.asset?.value != null && !(widget.asset?.isLive ?? false)
        ? trimAmount(widget.asset!.value!)
        : '',
  );
  late final _quantity = TextEditingController(text: trimDecimal(widget.asset?.quantity ?? ''));
  late final _purity = TextEditingController(text: trimDecimal(widget.asset?.purity ?? ''));
  final _currency = TextEditingController();
  final _note = TextEditingController();
  late String _kind = widget.asset?.kind ?? 'PROPERTY';
  late String _valuation = widget.asset?.valuation ?? 'MANUAL';
  late String? _metal = widget.asset?.metal;
  late String _unit = widget.asset?.unit ?? 'TROY_OUNCE';
  late String? _debtId = widget.asset?.debtId;
  final _paid = TextEditingController();
  String? _paidFrom;
  late String _asOf = widget.asset?.valueAsOf ?? '';
  late bool _followIndex =
      (widget.asset?.followsIndex ?? false) ||
      (widget.startFollowing && widget.asset?.kind == 'PROPERTY');
  late String _indexArea = widget.asset?.homeIndex?.area ?? 'STATE';
  late String? _indexPlaceId = widget.asset?.homeIndex?.placeId;
  AppError? _error;
  bool _busy = false;

  bool get _adding => widget.asset == null;
  bool get _metalKind => _kind == 'PRECIOUS_METAL';
  bool get _investmentKind => _kind == 'INVESTMENT';
  bool get _manual => (!_metalKind && !_investmentKind) || _valuation == 'MANUAL';
  bool get _liveOffered => widget.livePrices || (widget.asset?.isLive ?? false);

  @override
  void initState() {
    super.initState();
    _note.text = widget.asset?.note ?? '';
    if (_asOf.isEmpty) _asOf = CalendarDate.of(ref.read(clockProvider)()).toString();
    _value.addListener(_valueTyped);
  }

  /// A typed value stops the estimate (#63): the box clears to say so, and ticking it again
  /// follows on from the value just typed.
  void _valueTyped() {
    final asset = widget.asset;
    if (asset == null || !asset.followsIndex || !_followIndex) return;
    if (trimAmount(_value.text.trim()) != trimAmount(asset.value ?? '')) {
      setState(() => _followIndex = false);
    }
  }

  /// A home may follow the house price index while the server has it on; one already following
  /// keeps the choice, so it can be stopped. Editing only: a new home has no value on record yet.
  bool _indexOffered(HousePriceIndex index) =>
      !_adding && _kind == 'PROPERTY' && (index.enabled || (widget.asset?.followsIndex ?? false));

  /// The chosen area's places, with the home's own kept even if the index no longer lists it.
  List<HousePricePlace> _places(HousePriceIndex index) {
    final listed = _indexArea == 'STATE' ? index.states : index.metros;
    final own = widget.asset?.homeIndex;
    if (own != null && own.area == _indexArea && !listed.any((p) => p.placeId == own.placeId)) {
      return [HousePricePlace(own.placeId, own.placeName ?? own.placeId), ...listed];
    }
    return listed;
  }

  @override
  void dispose() {
    for (final c in [_name, _value, _quantity, _purity, _currency, _note, _paid]) {
      c.dispose();
    }
    super.dispose();
  }

  /// What you paid is asked for a new metal holding on a server that can record it.
  bool get _paidOffered => widget.paidFields && _adding && _metalKind;

  /// The currency a new holding is in: USD when live-priced, else the one typed, else the household's.
  String get _holdingCurrency => !_manual && _metalKind
      ? 'USD'
      : (_currency.text.trim().isEmpty ? widget.baseCurrency : _currency.text.trim().toUpperCase());

  AssetForm get _formValue => AssetForm(
    name: _name.text,
    kind: _kind,
    valuation: _metalKind || _investmentKind ? _valuation : 'MANUAL',
    value: _value.text,
    valueAsOf: _asOf,
    currency: _adding ? _currency.text : '',
    metal: _metal,
    quantity: _quantity.text,
    unit: _unit,
    purity: _purity.text,
    debtId: _debtId,
    note: _note.text,
    paid: _paidOffered ? _paid.text : '',
    paidFromAccountId: _paidOffered && _paid.text.trim().isNotEmpty ? _paidFrom : null,
    followIndex: _followIndex,
    indexArea: _indexArea,
    indexPlaceId: _indexPlaceId ?? '',
  );

  Future<void> _pickDate() async {
    final today = ref.read(clockProvider)();
    final initial = DateTime.tryParse(_asOf) ?? today;
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: DateTime(1900),
      lastDate: today,
    );
    if (picked == null || !mounted) return;
    setState(() => _asOf = CalendarDate.of(picked).toString());
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final form = _formValue;
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final writer = ref.read(assetsWriterProvider);
      final asset = widget.asset;
      if (asset == null) {
        await writer.create(form);
        if (mounted) Navigator.of(context).pop(l.assets_created(form.name.trim()));
      } else {
        final sent = await writer.update(asset, form);
        if (mounted) Navigator.of(context).pop(sent ? l.assets_saved(form.name.trim()) : null);
      }
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  String? _required(String? typed) =>
      (typed ?? '').trim().isEmpty ? context.l10n.validation_required : null;

  String? _decimal(String? typed, RegExp shape) {
    final text = (typed ?? '').trim();
    if (text.isEmpty) return context.l10n.validation_required;
    return shape.hasMatch(text) ? null : context.l10n.validation_positiveAmount;
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final own = widget.asset?.debtId;
    final debts = widget.debts
        .where((d) => d.id == own || (!d.archived && !widget.takenDebtIds.contains(d.id)))
        .toList();
    final ownMissing = own != null && !debts.any((d) => d.id == own);
    final openAccounts = accountsFor(
      ref.watch(accountsProvider).data ?? const <Account>[],
      _holdingCurrency,
    );
    final from = accountNamed(openAccounts, _paidFrom);
    final houseIndex = !_adding && _kind == 'PROPERTY'
        ? ref.watch(housePriceIndexProvider).data ?? HousePriceIndex.off
        : HousePriceIndex.off;
    return SheetFrame(
      title: _adding ? l.assets_dialog_addTitle : l.assets_dialog_editTitle,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        DropdownButtonFormField<String>(
          initialValue: _kind,
          isExpanded: true,
          decoration: InputDecoration(labelText: l.assets_field_kind),
          items: [
            for (final kind in assetKinds)
              DropdownMenuItem(value: kind, child: Text(kindLabel(l, kind))),
          ],
          onChanged: _adding
              ? (kind) => setState(() {
                  _kind = kind ?? _kind;
                  // A new investment starts valued from what it holds; nothing else ever is.
                  if (_kind == 'INVESTMENT') {
                    _valuation = 'HOLDINGS';
                  } else if (_valuation == 'HOLDINGS') {
                    _valuation = 'MANUAL';
                  }
                })
              : null,
        ),
        fieldGap,
        TextFormField(
          controller: _name,
          maxLength: 60,
          buildCounter: nearLimitCounter,
          decoration: InputDecoration(labelText: l.assets_field_name),
          validator: _required,
        ),
        if (_metalKind) ...[
          fieldGap,
          DropdownButtonFormField<String>(
            initialValue: _metal,
            isExpanded: true,
            decoration: InputDecoration(labelText: l.assets_field_metal),
            hint: Text(l.assets_field_chooseMetal),
            items: [
              for (final metal in metals)
                DropdownMenuItem(value: metal, child: Text(metalLabel(l, metal))),
            ],
            validator: (metal) => metal == null ? l.validation_required : null,
            onChanged: (metal) => setState(() => _metal = metal),
          ),
          fieldGap,
          TextFormField(
            controller: _quantity,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(labelText: l.assets_field_quantity),
            validator: (v) => _decimal(v, RegExp(r'^\d{1,9}(\.\d{1,6})?$')),
          ),
          fieldGap,
          DropdownButtonFormField<String>(
            initialValue: _unit,
            isExpanded: true,
            decoration: InputDecoration(labelText: l.assets_field_unit),
            items: [
              for (final unit in massUnits)
                DropdownMenuItem(value: unit, child: Text(unitLabel(l, unit))),
            ],
            onChanged: (unit) => setState(() => _unit = unit ?? _unit),
          ),
          fieldGap,
          TextFormField(
            controller: _purity,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: l.assets_field_purity,
              helperText: l.assets_field_purityHint,
              helperMaxLines: 3,
            ),
            validator: (v) => _decimal(v, RegExp(r'^(0(\.\d{1,4})?|1(\.0{1,4})?)$')),
          ),
          fieldGap,
          Text(l.assets_field_valuation, style: Theme.of(context).textTheme.titleSmall),
          RadioGroup<String>(
            groupValue: _valuation,
            onChanged: (v) => setState(() => _valuation = v ?? _valuation),
            child: Column(
              children: [
                RadioListTile<String>(
                  value: 'MANUAL',
                  title: Text(l.assets_valuation_MANUAL),
                  contentPadding: EdgeInsetsDirectional.zero,
                ),
                if (_liveOffered)
                  RadioListTile<String>(
                    value: 'LIVE_PRICE',
                    title: Text(l.assets_valuation_LIVE_PRICE),
                    contentPadding: EdgeInsetsDirectional.zero,
                  ),
              ],
            ),
          ),
          CardNote(_liveOffered ? l.assets_field_liveHint : l.assets_field_liveOff),
          if (_paidOffered) ...[
            fieldGap,
            TextFormField(
              controller: _paid,
              keyboardType: const TextInputType.numberWithOptions(decimal: true),
              autocorrect: false,
              enableSuggestions: false,
              onChanged: (_) => setState(() {}),
              decoration: InputDecoration(
                labelText: l.assets_buy_paid,
                prefixText: '$_holdingCurrency ',
              ),
              validator: (value) {
                final problem = amountProblem(context, value, required: false);
                if (problem != null) return problem;
                return from != null && (signOf((value ?? '').trim()) ?? 0) <= 0
                    ? l.assets_phone_needsAmount
                    : null;
              },
            ),
            fieldGap,
            AccountField(
              label: l.assets_buy_from,
              noneLabel: l.assets_buy_fromNone,
              accounts: openAccounts,
              value: _paidFrom,
              onChanged: (id) => setState(() => _paidFrom = id),
            ),
            CardNote(from == null ? l.assets_buy_noMoney : l.assets_buy_willTake),
          ],
        ],
        if (_investmentKind) ...[
          fieldGap,
          Text(l.assets_field_valuation, style: Theme.of(context).textTheme.titleSmall),
          RadioGroup<String>(
            groupValue: _valuation,
            onChanged: (v) => setState(() => _valuation = v ?? _valuation),
            child: Column(
              children: [
                RadioListTile<String>(
                  value: 'HOLDINGS',
                  enabled: widget.asset?.bankLinked != true,
                  title: Text(l.assets_valuation_HOLDINGS),
                  contentPadding: EdgeInsetsDirectional.zero,
                ),
                RadioListTile<String>(
                  value: 'MANUAL',
                  title: Text(l.assets_valuation_MANUAL),
                  contentPadding: EdgeInsetsDirectional.zero,
                ),
              ],
            ),
          ),
          CardNote(
            widget.asset?.bankLinked == true
                ? l.assets_invest_bankValuedHint
                : l.assets_invest_valuationHint,
          ),
          if (_adding && !_manual) ...[
            fieldGap,
            TextFormField(
              controller: _currency,
              maxLength: 3,
              buildCounter: nearLimitCounter,
              textCapitalization: TextCapitalization.characters,
              autocorrect: false,
              enableSuggestions: false,
              decoration: InputDecoration(
                labelText: l.assets_field_currency,
                helperText: l.assets_invest_currencyHint,
                helperMaxLines: 3,
              ),
            ),
          ],
        ],
        if (_manual) ...[
          fieldGap,
          TextFormField(
            controller: _value,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(labelText: l.assets_field_value),
            validator: (value) => amountProblem(context, value),
          ),
          fieldGap,
          InkWell(
            onTap: _pickDate,
            child: InputDecorator(
              decoration: InputDecoration(
                labelText: l.assets_field_valueAsOf,
                suffixIcon: const Icon(Icons.calendar_today_outlined),
              ),
              child: Text(context.date(CalendarDate.parse(_asOf))),
            ),
          ),
          if (_adding) ...[
            fieldGap,
            TextFormField(
              controller: _currency,
              maxLength: 3,
              buildCounter: nearLimitCounter,
              textCapitalization: TextCapitalization.characters,
              autocorrect: false,
              decoration: InputDecoration(
                labelText: l.assets_field_currency,
                hintText: l.assets_field_currencyDefault(widget.baseCurrency),
                helperText: l.assets_field_currencyHint,
              ),
              validator: (value) =>
                  (value ?? '').trim().isEmpty ? null : Rules.currency(l, value ?? ''),
            ),
          ],
        ],
        if (_indexOffered(houseIndex)) ..._indexFields(context, houseIndex),
        if (widget.onCarDetails case final open? when _kind == 'VEHICLE') ...[
          fieldGap,
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: TextButton(
              onPressed: () {
                Navigator.of(context).pop();
                open();
              },
              child: Text(l.assets_vehicle_detailsLink),
            ),
          ),
        ],
        fieldGap,
        DropdownButtonFormField<String?>(
          initialValue: _debtId,
          isExpanded: true,
          decoration: InputDecoration(
            labelText: l.assets_field_debt,
            helperText: l.assets_field_debtHint,
            helperMaxLines: 3,
          ),
          items: [
            DropdownMenuItem<String?>(child: Text(l.assets_field_noDebt)),
            for (final d in debts) DropdownMenuItem<String?>(value: d.id, child: Text(d.name)),
            if (ownMissing)
              DropdownMenuItem<String?>(value: own, child: Text(widget.asset?.debtName ?? '')),
          ],
          onChanged: (id) => setState(() => _debtId = id),
        ),
        fieldGap,
        TextFormField(
          controller: _note,
          maxLength: 500,
          buildCounter: nearLimitCounter,
          maxLines: 2,
          decoration: InputDecoration(labelText: l.assets_field_note),
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : (_adding ? l.assets_add : l.common_save)),
        ),
        const OfflineNote(),
        const SizedBox(height: SpaceTokens.s4),
      ],
    );
  }

  /// Follow house prices in your area (#150): the box, and once ticked the area and the place.
  List<Widget> _indexFields(BuildContext context, HousePriceIndex index) {
    final l = context.l10n;
    final loaded = index.isLoaded;
    final places = _places(index);
    return [
      fieldGap,
      Text(l.assets_index_legend, style: Theme.of(context).textTheme.titleSmall),
      CheckboxListTile(
        value: _followIndex,
        title: Text(l.assets_index_follow),
        controlAffinity: ListTileControlAffinity.leading,
        contentPadding: EdgeInsetsDirectional.zero,
        onChanged: !loaded && !_followIndex
            ? null
            : (on) => setState(() => _followIndex = on ?? false),
      ),
      CardNote(
        !loaded
            ? l.assets_index_notYet
            : _followIndex
            ? l.assets_index_fromValue
            : l.assets_index_what,
      ),
      CardNote(l.assets_index_sends, key: const ValueKey('index-sends')),
      if (_followIndex && loaded) ...[
        fieldGap,
        DropdownButtonFormField<String>(
          initialValue: _indexArea,
          isExpanded: true,
          decoration: InputDecoration(labelText: l.assets_index_area),
          items: [
            DropdownMenuItem(value: 'STATE', child: Text(l.assets_index_area_STATE)),
            DropdownMenuItem(value: 'METRO', child: Text(l.assets_index_area_METRO)),
          ],
          onChanged: (area) => setState(() {
            if (area != null && area != _indexArea) {
              _indexArea = area;
              _indexPlaceId = null;
            }
          }),
        ),
        fieldGap,
        DropdownButtonFormField<String>(
          key: ValueKey('index-place-$_indexArea'),
          initialValue: places.any((p) => p.placeId == _indexPlaceId) ? _indexPlaceId : null,
          isExpanded: true,
          decoration: InputDecoration(labelText: l.assets_index_place),
          hint: Text(l.assets_index_choosePlace),
          items: [
            for (final place in places)
              DropdownMenuItem(value: place.placeId, child: Text(place.name)),
          ],
          validator: (id) => id == null ? l.validation_required : null,
          onChanged: (id) => setState(() => _indexPlaceId = id),
        ),
        CardNote(l.assets_index_typedStops),
      ],
    ];
  }
}
