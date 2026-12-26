import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/config/environment.dart';
import 'package:budget_owl/core/dates/calendar_date.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/money/money.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/assets/data/assets_repository.dart';
import 'package:budget_owl/features/assets/data/metal_history_repository.dart';
import 'package:budget_owl/features/assets/domain/asset.dart';
import 'package:budget_owl/features/assets/domain/metal_history.dart';
import 'package:budget_owl/features/assets/domain/sale.dart';
import 'package:budget_owl/features/assets/presentation/account_field.dart';
import 'package:budget_owl/features/assets/presentation/asset_text.dart';
import 'package:budget_owl/shared/figures.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// A date field that stops at today, as the server's own rule does (it allows the latest day
/// anywhere on Earth; the phone is stricter). Shared by Sell and Add more.
class _DateField extends StatelessWidget {
  const _DateField({required this.label, required this.date, required this.onPick});

  final String label;
  final CalendarDate date;
  final VoidCallback onPick;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onPick,
      child: Semantics(
        button: true,
        label: '$label ${context.date(date)}',
        excludeSemantics: true,
        child: InputDecorator(
          decoration: InputDecoration(
            labelText: label,
            suffixIcon: const Icon(Icons.calendar_today_outlined),
          ),
          child: Text(context.date(date)),
        ),
      ),
    );
  }
}

Future<CalendarDate?> _pickDay(BuildContext context, CalendarDate current, DateTime today) async {
  final picked = await showDatePicker(
    context: context,
    initialDate: current.forPicker,
    firstDate: DateTime(1900),
    lastDate: today,
  );
  return picked == null ? null : CalendarDate.of(picked);
}

/// **Sell** (#103, assets.md *Sell and Add more*): how much (a metal's part or all; absent is all),
/// the date, what you got, and an optional **Into** account. A home, vehicle or other asset is sold
/// whole, so it has no quantity.
///
/// With no account the sheet says, beside the picker, that **no money moves** (CLAUDE.md rule 13).
/// The sheet closes with the sentence a snackbar shows: what was sold for, whether the money moved,
/// and the gain or loss when the server knew the cost. Writes need a connection and are never
/// queued: what is left, and the account's balance, are the server's.
class SellSheet extends ConsumerStatefulWidget {
  const SellSheet({required this.asset, super.key});

  final Asset asset;

  @override
  ConsumerState<SellSheet> createState() => _SellSheetState();
}

class _SellSheetState extends ConsumerState<SellSheet> {
  final _form = GlobalKey<FormState>();
  final _quantity = TextEditingController();
  final _amount = TextEditingController();
  late CalendarDate _date = CalendarDate.of(ref.read(clockProvider)());
  String? _intoChosen;
  bool _intoTouched = false;
  AppError? _error;
  bool _busy = false;

  bool get _metal => widget.asset.kind == 'PRECIOUS_METAL';

  /// The account chosen, or, until the person chooses (even **No account**), the one open account
  /// in the asset's currency when there is exactly one (#105, as the check-in's surplus does, #88).
  String? _into(List<Account> open) =>
      _intoTouched ? _intoChosen : (open.length == 1 ? open.single.id : null);

  @override
  void dispose() {
    _quantity.dispose();
    _amount.dispose();
    super.dispose();
  }

  Future<void> _save(List<Account> all) async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final asset = widget.asset;
    final open = accountsFor(all, asset.currency);
    final into = accountNamed(open, _into(open));
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final sale = await ref
          .read(assetsWriterProvider)
          .sell(
            asset.id,
            saleBody(
              date: _date,
              amount: _amount.text,
              quantity: _metal ? _quantity.text : null,
              intoAccountId: into?.id,
            ),
          );
      if (!mounted) return;
      Navigator.of(context).pop(saleSentence(context, sale, all, asset.name));
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final asset = widget.asset;
    final all = ref.watch(accountsProvider).data ?? const <Account>[];
    final open = accountsFor(all, asset.currency);
    final intoId = _into(open);
    final into = accountNamed(open, intoId);
    final held = asset.quantity;
    final online = canWriteNow(ref);
    return SheetFrame(
      title: l.assets_sell_title(asset.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      errorValues: shortfall(_error, (quantity) => metalQuantityText(l, asset.unit, quantity)),
      children: [
        if (_metal) ...[
          TextFormField(
            controller: _quantity,
            keyboardType: const TextInputType.numberWithOptions(decimal: true),
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(
              labelText: '${l.assets_sell_quantity} (${unitLabel(l, asset.unit ?? 'TROY_OUNCE')})',
              helperText: held == null
                  ? null
                  : l.assets_sell_quantityHint(metalQuantityText(l, asset.unit, held)),
              helperMaxLines: 3,
            ),
            validator: (value) => (value ?? '').trim().isEmpty || isTypedQuantity(value!)
                ? null
                : l.assets_entries_quantityProblem,
          ),
          fieldGap,
        ] else ...[
          CardNote(l.assets_phone_wholeNote),
          fieldGap,
        ],
        _DateField(
          label: l.assets_sell_date,
          date: _date,
          onPick: () async {
            final picked = await _pickDay(context, _date, ref.read(clockProvider)());
            if (picked != null && mounted) setState(() => _date = picked);
          },
        ),
        fieldGap,
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.assets_sell_amount,
            prefixText: '${asset.currency} ',
          ),
          validator: (value) {
            final problem = amountProblem(context, value);
            if (problem != null) return problem;
            // An account needs more than nothing to move.
            return into != null && (signOf(value!.trim()) ?? 0) <= 0
                ? l.assets_phone_needsAmount
                : null;
          },
        ),
        fieldGap,
        AccountField(
          label: l.assets_sell_into,
          noneLabel: l.assets_sell_intoNone,
          accounts: open,
          value: intoId,
          onChanged: (id) => setState(() {
            _intoChosen = id;
            _intoTouched = true;
          }),
        ),
        if (open.isEmpty)
          CardNote(l.assets_phone_noMatching(asset.currency))
        else if (into == null)
          CardNote(l.assets_sell_noMoney)
        else
          CardNote(l.assets_sell_willAdd),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : () => _save(all),
          child: Text(_busy ? l.common_saving : l.assets_sell_submit),
        ),
        const OfflineNote(),
      ],
    );
  }
}

/// What a sale did, in a sentence for a snackbar: *Sold for $500.00. The money is in Everyday
/// Checking. Gain $100.00.* or, with no account, *Sold for $500.00. No money moved.* The gain or
/// loss is the server's figure, information only, and is left out when it did not know the cost.
String saleSentence(BuildContext context, AssetSale sale, List<Account> accounts, String what) {
  final l = context.l10n;
  final amount = context.money(Money.fromWire(sale.received, sale.currency));
  final account = accountNamed(accounts, sale.accountId);
  final said = sale.moved
      ? l.assets_sell_done_into(what, amount, account?.name ?? l.assets_history2_accountUnknown)
      : l.assets_sell_done_alone(what, amount);
  final gain = sale.gain;
  if (gain == null) return said;
  // A loss is shown as the size of it, under its own word.
  final size = context.money(Money(parseWireAmount(gain).abs(), sale.currency));
  if (parseWireAmount(gain).sign == 0) return '$said ${l.assets_sell_even}';
  return '$said ${isLoss(gain) ? l.assets_sell_loss(size) : l.assets_sell_gain(size)}';
}

/// **Add more** (#103): how much, the date, an optional price and an optional **From** account. With
/// no account, the price (if any) is recorded alone and **no money moves**.
class AddMoreSheet extends ConsumerStatefulWidget {
  const AddMoreSheet({required this.asset, super.key});

  final Asset asset;

  @override
  ConsumerState<AddMoreSheet> createState() => _AddMoreSheetState();
}

class _AddMoreSheetState extends ConsumerState<AddMoreSheet> {
  final _form = GlobalKey<FormState>();
  final _quantity = TextEditingController();
  final _paid = TextEditingController();
  late CalendarDate _date = CalendarDate.of(ref.read(clockProvider)());
  String? _fromChosen;
  bool _fromTouched = false;
  AppError? _error;
  bool _busy = false;

  /// The account chosen, or, until the person chooses (even **No account**), the one open account
  /// in the asset's currency when there is exactly one **and a price is typed** (#105). The price
  /// is optional and an account needs one, so a blank price is No account and is never refused.
  String? _from(List<Account> open) => _fromTouched
      ? _fromChosen
      : (open.length == 1 && _paid.text.trim().isNotEmpty ? open.single.id : null);

  @override
  void dispose() {
    _quantity.dispose();
    _paid.dispose();
    super.dispose();
  }

  Future<void> _save(List<Account> all) async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final asset = widget.asset;
    final open = accountsFor(all, asset.currency);
    final from = accountNamed(open, _from(open));
    final paid = _paid.text.trim();
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await ref
          .read(metalEntriesWriterProvider)
          .add(
            asset.id,
            metalEntryBody(
              kind: MetalEntryKind.bought,
              date: _date,
              quantity: _quantity.text,
              amount: paid,
              fromAccountId: paid.isEmpty ? null : from?.id,
            ),
          );
      if (!mounted) return;
      final added = metalQuantityText(l, asset.unit, _quantity.text.trim());
      Navigator.of(context).pop(
        from != null && paid.isNotEmpty
            ? l.assets_buy_done_from(
                added,
                context.money(Money.fromWire(paid, asset.currency)),
                from.name,
              )
            : l.assets_buy_done_alone(added),
      );
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final asset = widget.asset;
    final all = ref.watch(accountsProvider).data ?? const <Account>[];
    final open = accountsFor(all, asset.currency);
    final fromId = _from(open);
    final from = accountNamed(open, fromId);
    final online = canWriteNow(ref);
    return SheetFrame(
      title: l.assets_buy_title(asset.name),
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        TextFormField(
          controller: _quantity,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: '${l.assets_buy_quantity} (${unitLabel(l, asset.unit ?? 'TROY_OUNCE')})',
          ),
          validator: (value) => (value ?? '').trim().isEmpty
              ? l.validation_required
              : (isTypedQuantity(value!) ? null : l.assets_entries_quantityProblem),
        ),
        fieldGap,
        _DateField(
          label: l.assets_buy_date,
          date: _date,
          onPick: () async {
            final picked = await _pickDay(context, _date, ref.read(clockProvider)());
            if (picked != null && mounted) setState(() => _date = picked);
          },
        ),
        fieldGap,
        TextFormField(
          controller: _paid,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.assets_buy_paid,
            prefixText: '${asset.currency} ',
          ),
          onChanged: (_) => setState(() {}),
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
          accounts: open,
          value: fromId,
          onChanged: (id) => setState(() {
            _fromChosen = id;
            _fromTouched = true;
          }),
        ),
        if (open.isEmpty)
          CardNote(l.assets_phone_noMatching(asset.currency))
        else if (from == null)
          CardNote(l.assets_buy_noMoney)
        else
          CardNote(l.assets_buy_willTake),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : () => _save(all),
          child: Text(_busy ? l.common_saving : l.assets_buy_submit),
        ),
        const OfflineNote(),
      ],
    );
  }
}

/// **Set what you paid** for the entry a holding was created with, long after the money left. It
/// says so on screen: this records a price and **moves no money**, and a later sale then reads a
/// gain or a loss.
class OpeningPriceSheet extends ConsumerStatefulWidget {
  const OpeningPriceSheet({required this.asset, required this.entry, super.key});

  final Asset asset;
  final MetalEntry entry;

  @override
  ConsumerState<OpeningPriceSheet> createState() => _OpeningPriceSheetState();
}

class _OpeningPriceSheetState extends ConsumerState<OpeningPriceSheet> {
  final _form = GlobalKey<FormState>();
  late final _amount = TextEditingController(
    text: widget.entry.amount == null ? '' : trimAmount(widget.entry.amount!),
  );
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    _amount.dispose();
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
      await ref
          .read(metalEntriesWriterProvider)
          .setOpeningPrice(widget.asset.id, widget.entry.id, _amount.text);
      if (mounted) Navigator.of(context).pop(l.assets_history2_paidSaved);
    } on AppError catch (error) {
      if (error.status == 409) ref.read(dataRevisionProvider.notifier).bump();
      if (mounted) setState(() => _error = error);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    return SheetFrame(
      title: l.assets_history2_paidTitle,
      busy: _busy,
      formKey: _form,
      error: _error,
      children: [
        CardNote(l.assets_history2_paidNote),
        fieldGap,
        TextFormField(
          controller: _amount,
          keyboardType: const TextInputType.numberWithOptions(decimal: true),
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: l.assets_history2_paidTitle,
            prefixText: '${widget.asset.currency} ',
          ),
          validator: (value) => amountProblem(context, value),
        ),
        fieldGap,
        FilledButton(
          onPressed: _busy || !online ? null : _save,
          child: Text(_busy ? l.common_saving : l.common_save),
        ),
        const OfflineNote(),
      ],
    );
  }
}
