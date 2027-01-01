import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/accounts/data/accounts.dart';
import 'package:nightjar/features/assets/data/assets_repository.dart';
import 'package:nightjar/features/assets/domain/asset.dart';
import 'package:nightjar/features/categories/data/categories.dart';
import 'package:nightjar/features/rules/data/rules.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/validation.dart';
import 'package:nightjar/shared/widgets/write_failure.dart';

/// Opens the add or edit sheet on the root navigator. [draft] is what "Create a rule" on a
/// transaction fills in. Returns the notice to show, or null when nothing was saved.
Future<String?> showRuleSheet(
  BuildContext context, {
  required List<Category> categories,
  required List<Account> accounts,
  Rule? editing,
  RuleDraft? draft,
}) => Navigator.of(context, rootNavigator: true).push<String>(
  MaterialPageRoute(
    fullscreenDialog: true,
    builder: (_) =>
        RuleSheet(categories: categories, accounts: accounts, editing: editing, draft: draft),
  ),
);

/// Adding a rule or changing one — the web's dialog (transaction-rules.md, UI). A rule needs
/// something to do, a category or a new name or both, and the form says so before sending.
class RuleSheet extends ConsumerStatefulWidget {
  const RuleSheet({
    required this.categories,
    required this.accounts,
    this.editing,
    this.draft,
    super.key,
  });

  final List<Category> categories;
  final List<Account> accounts;
  final Rule? editing;
  final RuleDraft? draft;

  @override
  ConsumerState<RuleSheet> createState() => _RuleSheetState();
}

/// An unsigned amount that fits `NUMERIC(19,4)`. Compared as text, never parsed (ADR-0006).
final _amount = RegExp(r'^\d{1,15}(\.\d{1,4})?$');

class _RuleSheetState extends ConsumerState<RuleSheet> {
  final _form = GlobalKey<FormState>();
  final _text = TextEditingController();
  final _rename = TextEditingController();
  final _min = TextEditingController();
  final _max = TextEditingController();
  late String _kind;
  late String _categoryId;
  late String _accountId;
  String? _error;
  bool _nothingToDo = false;
  bool _busy = false;

  static String _trim(String? amount) {
    if (amount == null) return '';
    return amount.contains('.')
        ? amount.replaceAll(RegExp(r'0+$'), '').replaceAll(RegExp(r'\.$'), '')
        : amount;
  }

  @override
  void initState() {
    super.initState();
    final editing = widget.editing;
    final draft = editing == null ? widget.draft : null;
    _kind = editing?.matchKind ?? (draft != null ? 'EXACT' : 'CONTAINS');
    _text.text = editing?.matchText ?? draft?.matchText ?? '';
    _rename.text = editing?.renameTo ?? '';
    _min.text = _trim(editing?.amountMin);
    _max.text = _trim(editing?.amountMax);
    _categoryId = editing?.investmentId != null
        ? '$ruleMovePrefix${editing!.investmentId}'
        : editing?.categoryId ?? draft?.categoryId ?? '';
    _accountId = editing?.accountId ?? '';
  }

  @override
  void dispose() {
    _text.dispose();
    _rename.dispose();
    _min.dispose();
    _max.dispose();
    super.dispose();
  }

  String? _amountRule(String? value) {
    final text = (value ?? '').trim();
    if (text.isEmpty || _amount.hasMatch(text)) return null;
    return context.l10n.validation_positiveAmount;
  }

  Future<void> _save() async {
    if (!(_form.currentState?.validate() ?? false)) return;
    final l = context.l10n;
    final form = RuleForm(
      matchKind: _kind,
      matchText: _text.text,
      accountId: _accountId,
      amountMin: _min.text,
      amountMax: _max.text,
      categoryId: _categoryId,
      renameTo: _rename.text,
    );
    if (!form.acts) {
      setState(() => _nothingToDo = true);
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
      _nothingToDo = false;
    });
    try {
      final writer = ref.read(rulesWriterProvider);
      final editing = widget.editing;
      if (editing == null) {
        await writer.create(form);
        if (mounted) Navigator.of(context).pop(l.rules_created);
      } else {
        await writer.replace(editing, form);
        if (mounted) Navigator.of(context).pop(l.rules_updated);
      }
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
    final editing = widget.editing;
    final online = canWriteNow(ref);
    final error = _error;
    final categories = pickableCategories(widget.categories);
    final archived = editing != null && editing.categoryArchived && editing.categoryId != null;
    final accounts = widget.accounts.where((a) => !a.archived || a.id == _accountId).toList();
    // #161: the investments a rule may file matching rows to. None from a failed read.
    final investments = [
      for (final asset in ref.watch(assetsProvider).data?.content ?? const <Asset>[])
        if (asset.isInvestment && !asset.sold) asset,
    ];
    const gap = SizedBox(height: SpaceTokens.s4);

    return Scaffold(
      appBar: AppBar(
        title: Text(editing == null ? l.rules_addTitle : l.rules_editTitle, maxLines: 2),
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
              Text(l.rules_formLede),
              gap,
              if (error != null) ...[NoticeBanner(text: error), gap],
              Text(l.rules_matchLegend, style: Theme.of(context).textTheme.labelLarge),
              const SizedBox(height: SpaceTokens.s2),
              // The app's segmented choice, as an account balance's side and the web's pills.
              Semantics(
                container: true,
                label: l.rules_matchLegend,
                child: Builder(
                  builder: (context) {
                    // Three labels side by side; at a large text size they stack, so no word
                    // breaks, with a card's corners rather than a pill's.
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
                initialValue: _categoryId,
                isExpanded: true,
                isDense: false,
                decoration: InputDecoration(labelText: l.rules_fileUnder),
                items: [
                  DropdownMenuItem(value: '', child: Text(l.rules_noCategory)),
                  if (archived)
                    DropdownMenuItem(
                      value: editing.categoryId,
                      child: Text(editing.categoryName ?? ''),
                    ),
                  for (final category in categories)
                    DropdownMenuItem(value: category.id, child: Text(category.name)),
                  // #161: a matching row is money moved to or from an investment, not spending.
                  for (final asset in investments)
                    DropdownMenuItem(
                      value: '$ruleMovePrefix${asset.id}',
                      child: Text(l.moves_ruleOption(asset.name)),
                    ),
                  if (editing?.investmentId case final id?
                      when !investments.any((asset) => asset.id == id))
                    DropdownMenuItem(
                      value: '$ruleMovePrefix$id',
                      child: Text(l.moves_ruleOption(editing!.investmentName ?? '')),
                    ),
                ],
                onChanged: (value) => setState(() => _categoryId = value ?? ''),
              ),
              gap,
              TextFormField(
                controller: _rename,
                maxLength: 80,
                buildCounter: nearLimitCounter,
                decoration: InputDecoration(
                  labelText: l.rules_renameTo,
                  helperText: l.rules_renameHint,
                  helperMaxLines: 4,
                ),
              ),
              if (_nothingToDo) ...[
                const SizedBox(height: SpaceTokens.s2),
                NoticeBanner(text: l.rules_nothingToDo),
              ],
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
                ],
                onChanged: (value) => setState(() => _accountId = value ?? ''),
              ),
              gap,
              TextFormField(
                controller: _min,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                decoration: InputDecoration(labelText: l.rules_amountFrom),
                validator: _amountRule,
              ),
              gap,
              TextFormField(
                controller: _max,
                keyboardType: const TextInputType.numberWithOptions(decimal: true),
                decoration: InputDecoration(
                  labelText: l.rules_amountTo,
                  helperText: l.rules_rangeHint,
                  helperMaxLines: 4,
                ),
                validator: _amountRule,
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
