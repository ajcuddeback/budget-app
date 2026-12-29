import 'dart:async';

import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/preferences/data/password_change.dart';
import 'package:budget_owl/shared/widgets/sheet.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:budget_owl/shared/widgets/validation.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';

/// Preferences → Password → **Change**: the current password and a new one, in a sheet.
Future<void> showPasswordSheet(BuildContext context) => showBoSheet<void>(
  context,
  label: context.l10n.password_save,
  initialHeight: 0.75,
  builder: (context, controller) => PasswordForm(controller: controller),
);

/// The change-password form (`POST /api/auth/password`).
///
/// - The new password follows the rule the setup and join forms use (at least 12 characters, at
///   most 72 bytes), in the same words; the server checks it again, and its refusal is shown.
/// - **A wrong current password** (`403 current-password-incorrect`) is said under the field, and
///   nothing else happens: the server revoked nothing, so the phone stays signed in.
/// - **On success** every session and token of the member is gone on the server, this phone's
///   too, so the sheet closes and the phone signs out the ordinary way; sign-in then says the
///   password changed.
/// - Both passwords live in the two text fields only, and both are cleared after every attempt.
///   They are never logged, cached or kept in state.
class PasswordForm extends ConsumerStatefulWidget {
  const PasswordForm({this.controller, super.key});

  final ScrollController? controller;

  @override
  ConsumerState<PasswordForm> createState() => _PasswordFormState();
}

class _PasswordFormState extends ConsumerState<PasswordForm> {
  final _form = GlobalKey<FormState>();
  final _current = TextEditingController();
  final _next = TextEditingController();
  bool _busy = false;

  /// The server's words for a wrong current password, shown under that field.
  String? _wrongCurrent;
  AppError? _error;

  @override
  void dispose() {
    _current.dispose();
    _next.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_busy) return;
    setState(() {
      _wrongCurrent = null;
      _error = null;
    });
    if (!(_form.currentState?.validate() ?? false)) return;
    setState(() => _busy = true);
    final changer = ref.read(passwordChangerProvider);
    var changed = false;
    try {
      await changer.change(current: _current.text, next: _next.text);
      changed = true;
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() {
        if (error.status == 403 && error.code == currentPasswordIncorrect) {
          _wrongCurrent = context.errorMessage(error);
        } else {
          _error = error;
        }
      });
    } finally {
      // The passwords leave memory with the fields, whatever the answer.
      _current.clear();
      _next.clear();
      if (mounted) setState(() => _busy = false);
    }
    if (!changed) return;
    // The server has already ended this phone's token: close the sheet, then sign out the
    // ordinary way. The router takes the phone to sign-in, which says why.
    if (mounted) Navigator.of(context).pop();
    await changer.signOutAfterChange();
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final error = _error;
    final online = canWriteNow(ref);
    const gap = SizedBox(height: SpaceTokens.s4);
    return Form(
      key: _form,
      child: ListView(
        controller: widget.controller,
        padding: const EdgeInsetsDirectional.fromSTEB(
          SpaceTokens.s5,
          SpaceTokens.s2,
          SpaceTokens.s5,
          SpaceTokens.s8,
        ),
        children: [
          Semantics(header: true, child: Text(l.password_save, style: text.titleLarge)),
          const SizedBox(height: SpaceTokens.s1),
          Text(l.password_signsOut, style: text.bodyMedium),
          gap,
          AutofillGroup(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                TextFormField(
                  controller: _current,
                  obscureText: true,
                  autocorrect: false,
                  enableSuggestions: false,
                  autofillHints: const [AutofillHints.password],
                  textInputAction: TextInputAction.next,
                  decoration: InputDecoration(
                    labelText: l.password_current,
                    errorText: _wrongCurrent,
                  ),
                  validator: (v) => Rules.required(l, v ?? ''),
                ),
                gap,
                TextFormField(
                  controller: _next,
                  obscureText: true,
                  autocorrect: false,
                  enableSuggestions: false,
                  autofillHints: const [AutofillHints.newPassword],
                  textInputAction: TextInputAction.done,
                  onFieldSubmitted: (_) => unawaited(_submit()),
                  decoration: InputDecoration(
                    labelText: l.password_new,
                    helperText: l.setup_passwordHint('${Rules.minimumPasswordLength}'),
                  ),
                  validator: (v) => Rules.password(l, v ?? ''),
                ),
              ],
            ),
          ),
          if (_wrongCurrent case final wrong?)
            // Drawn as the field's error; announced here, because a field's error is not read out
            // when it appears.
            Semantics(liveRegion: true, label: wrong, child: const SizedBox.shrink()),
          if (error != null) ...[
            gap,
            NoticeBanner(text: context.errorMessage(error), icon: Icons.error_outline),
          ],
          gap,
          FilledButton(
            onPressed: _busy || !online ? null : () => unawaited(_submit()),
            child: Text(_busy ? l.password_saving : l.password_save),
          ),
          const OfflineNote(),
        ],
      ),
    );
  }
}
