import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/features/bank/data/bank_repository.dart';
import 'package:budget_owl/features/bank/presentation/bank_text.dart';
import 'package:budget_owl/shared/widgets/plan_widgets.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Where a SimpleFIN setup token is pasted, for a first connection or, with [reconnect] naming
/// one, a new credential. Pops with the connection's id, or null.
///
/// The token is a credential (bank-connections.md rule 5, control C11): it lives only in this
/// field's controller, which is emptied the moment it is sent, whether or not the send works. It is
/// obscured, kept out of the keyboard's learning and suggestions, never restored, queued or
/// retried, and not in any provider. A failed attempt asks for it to be pasted again.
class SetupTokenSheet extends ConsumerStatefulWidget {
  const SetupTokenSheet({this.reconnect, this.replacesOther = false, super.key});

  final String? reconnect;

  /// The connection was made by somebody else, and this replaces their credential.
  final bool replacesOther;

  @override
  ConsumerState<SetupTokenSheet> createState() => _SetupTokenSheetState();
}

class _SetupTokenSheetState extends ConsumerState<SetupTokenSheet> {
  final _token = TextEditingController();

  /// Bumped on every send: a new field has no undo history holding the old text.
  int _attempt = 0;
  bool _busy = false;
  AppError? _error;

  @override
  void dispose() {
    _token
      ..clear()
      ..dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final token = _token.text.trim();
    if (token.isEmpty || _busy) return;
    _token.clear();
    setState(() {
      _attempt++;
      _busy = true;
      _error = null;
    });
    final writer = ref.read(bankWriterProvider);
    try {
      final id = widget.reconnect;
      final made = id == null ? await writer.connect(token) : await writer.reconnect(id, token);
      if (mounted) Navigator.of(context).pop(made.id);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } on Object {
      // Nothing about a failure here may carry what was sent.
      if (mounted) setState(() => _error = const AppError.unexpected());
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final online = canWriteNow(ref);
    final error = _error;
    return SheetFrame(
      title: widget.reconnect == null ? l.bank_connect : l.bank_reconnect,
      busy: _busy,
      children: [
        if (error != null) ...[
          NoticeBanner(
            // A lost answer may have spent the token, which "you're offline" would not say.
            text: error.kind == AppErrorKind.noAnswer
                ? l.bank_connect_noAnswer
                : bankErrorText(context, ref, error),
            icon: Icons.error_outline,
          ),
          fieldGap,
          Sentence(l.bank_connect_pasteAgain),
          fieldGap,
        ],
        if (widget.replacesOther) ...[
          NoticeBanner(text: l.bank_reconnect_replaces, icon: Icons.info_outline),
          fieldGap,
        ],
        Sentence(widget.reconnect == null ? l.bank_connect_lede : l.bank_reconnect_lede),
        fieldGap,
        TextField(
          key: ValueKey(_attempt),
          controller: _token,
          enabled: !_busy,
          obscureText: true,
          autocorrect: false,
          enableSuggestions: false,
          enableIMEPersonalizedLearning: false,
          smartDashesType: SmartDashesType.disabled,
          smartQuotesType: SmartQuotesType.disabled,
          keyboardType: TextInputType.visiblePassword,
          inputFormatters: [LengthLimitingTextInputFormatter(4096)],
          decoration: InputDecoration(labelText: l.bank_connect_token),
          onChanged: (_) => setState(() {}),
          onSubmitted: (_) => _submit(),
        ),
        fieldGap,
        FilledButton(
          onPressed: online && !_busy && _token.text.trim().isNotEmpty ? _submit : null,
          child: Text(_busy ? l.bank_connect_submitting : l.bank_connect_submit),
        ),
        const OfflineNote(),
      ],
    );
  }
}
