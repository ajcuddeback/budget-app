import 'dart:async';

import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/app_theme.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/accounts/data/accounts.dart';
import 'package:budget_owl/features/bills/data/statement_names.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// "How it shows on your statement" on the bill sheet (#163, ADR-0083): one text box most people
/// need, a live preview of the recent rows it matches, and the match kind, an account and more
/// names behind **More options**. It edits a list; the sheet sends it after the bill is saved.
class StatementNamesField extends ConsumerStatefulWidget {
  const StatementNamesField({
    required this.names,
    required this.onChanged,
    required this.billName,
    required this.currency,
    this.accounts = const [],
    this.enabled = true,
    super.key,
  });

  /// The names, the first one the text box.
  final List<StatementNameDraft> names;
  final ValueChanged<List<StatementNameDraft>> onChanged;
  final String billName;
  final String currency;
  final List<Account> accounts;
  final bool enabled;

  @override
  ConsumerState<StatementNamesField> createState() => _StatementNamesFieldState();
}

class _StatementNamesFieldState extends ConsumerState<StatementNamesField> {
  /// The most a bill carries, as the server holds it.
  static const int _maximum = 10;

  final List<TextEditingController> _texts = [];
  Timer? _timer;
  int _asked = 0;
  StatementPreview? _preview;

  List<StatementNameDraft> get _names =>
      widget.names.isEmpty ? const [StatementNameDraft(matchText: '')] : widget.names;

  @override
  void initState() {
    super.initState();
    _sync();
    _schedule();
  }

  @override
  void didUpdateWidget(StatementNamesField old) {
    super.didUpdateWidget(old);
    _sync();
  }

  @override
  void dispose() {
    _timer?.cancel();
    for (final text in _texts) {
      text.dispose();
    }
    super.dispose();
  }

  /// One controller per name, kept when the text already says it, so the caret stays put.
  void _sync() {
    final names = _names;
    while (_texts.length < names.length) {
      _texts.add(TextEditingController());
    }
    while (_texts.length > names.length) {
      _texts.removeLast().dispose();
    }
    for (var i = 0; i < names.length; i++) {
      if (_texts[i].text != names[i].matchText) _texts[i].text = names[i].matchText;
    }
  }

  void _edit(int index, StatementNameDraft Function(StatementNameDraft) change) {
    final next = [..._names];
    next[index] = change(next[index]);
    widget.onChanged(next);
    if (index == 0) _schedule(next.first);
  }

  void _schedule([StatementNameDraft? draft]) {
    _timer?.cancel();
    final first = draft ?? _names.first;
    final asked = ++_asked;
    if (first.matchText.trim().isEmpty) {
      setState(() => _preview = null);
      return;
    }
    _timer = Timer(const Duration(milliseconds: 300), () async {
      final found = await ref.read(statementNamesWriterProvider).preview(first, widget.currency);
      if (mounted && asked == _asked) setState(() => _preview = found);
    });
  }

  String? _previewText(BuildContext context) {
    final l = context.l10n;
    final found = _preview;
    if (found == null || _names.first.matchText.trim().isEmpty) return null;
    if (found.payeeName == null) return l.billMatch_preview_none;
    final amount = context.money(found.amount!);
    final date = context.date(found.date!);
    return found.matched == 1
        ? l.billMatch_preview_one(found.payeeName!, amount, date)
        : l.billMatch_preview_some('${found.matched}', found.payeeName!, amount, date);
  }

  String _kindLabel(BuildContext context, MatchKind kind) => switch (kind) {
    MatchKind.contains => context.l10n.billMatch_kind_CONTAINS,
    MatchKind.startsWith => context.l10n.billMatch_kind_STARTS_WITH,
    MatchKind.exact => context.l10n.billMatch_kind_EXACT,
  };

  List<Widget> _options(BuildContext context, int index) {
    final l = context.l10n;
    final name = _names[index];
    final known = widget.accounts.any((a) => a.id == name.accountId);
    return [
      DropdownButtonFormField<MatchKind>(
        initialValue: name.matchKind,
        isExpanded: true,
        decoration: InputDecoration(labelText: l.billMatch_kind_label),
        items: [
          for (final kind in MatchKind.values)
            DropdownMenuItem(value: kind, child: Text(_kindLabel(context, kind))),
        ],
        onChanged: widget.enabled
            ? (kind) => _edit(index, (one) => one.copyWith(matchKind: kind))
            : null,
      ),
      const SizedBox(height: SpaceTokens.s3),
      DropdownButtonFormField<String>(
        initialValue: known ? name.accountId : '',
        isExpanded: true,
        decoration: InputDecoration(labelText: l.billMatch_account_label),
        items: [
          DropdownMenuItem(value: '', child: Text(l.billMatch_account_any)),
          for (final account in widget.accounts)
            DropdownMenuItem(value: account.id, child: Text(account.name)),
        ],
        onChanged: widget.enabled
            ? (id) => _edit(
                index,
                (one) => one.copyWith(accountId: () => id == null || id.isEmpty ? null : id),
              )
            : null,
      ),
    ];
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final names = _names;
    final preview = _previewText(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        TextField(
          controller: _texts.first,
          enabled: widget.enabled,
          autocorrect: false,
          enableSuggestions: false,
          maxLength: 80,
          decoration: InputDecoration(
            labelText: l.billMatch_field_label,
            hintText: l.billMatch_field_placeholder(
              widget.billName.trim().isEmpty ? 'TECO' : widget.billName.trim(),
            ),
            helperText: l.billMatch_field_hint,
            helperMaxLines: 3,
            counterText: '',
          ),
          onChanged: (value) => _edit(0, (one) => one.copyWith(matchText: value)),
        ),
        if (preview != null)
          Padding(
            // In line with the field's own helper text.
            padding: const EdgeInsetsDirectional.only(start: SpaceTokens.s3, top: SpaceTokens.s1),
            child: Semantics(
              liveRegion: true,
              child: Text(preview, style: text.bodySmall?.copyWith(color: context.colors.muted)),
            ),
          ),
        ExpansionTile(
          tilePadding: EdgeInsetsDirectional.zero,
          // Room above the first field for its floating label.
          childrenPadding: const EdgeInsetsDirectional.only(
            top: SpaceTokens.s2,
            bottom: SpaceTokens.s3,
          ),
          title: Text(l.billMatch_more, style: text.bodyMedium),
          children: [
            ..._options(context, 0),
            for (var i = 1; i < names.length; i++) ...[
              const Divider(height: SpaceTokens.s6),
              TextField(
                controller: _texts[i],
                enabled: widget.enabled,
                autocorrect: false,
                enableSuggestions: false,
                maxLength: 80,
                decoration: InputDecoration(labelText: l.billMatch_others, counterText: ''),
                onChanged: (value) => _edit(i, (one) => one.copyWith(matchText: value)),
              ),
              const SizedBox(height: SpaceTokens.s3),
              ..._options(context, i),
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: TextButton(
                  onPressed: widget.enabled
                      ? () => widget.onChanged([...names]..removeAt(i))
                      : null,
                  child: Text(l.billMatch_remove),
                ),
              ),
            ],
            if (names.length < _maximum)
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: OutlinedButton(
                  onPressed: widget.enabled && names.first.matchText.trim().isNotEmpty
                      ? () => widget.onChanged([...names, const StatementNameDraft(matchText: '')])
                      : null,
                  child: Text(l.billMatch_add),
                ),
              ),
          ],
        ),
      ],
    );
  }
}
