import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/platform/device_label.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/connect/presentation/auth_card.dart';
import 'package:nightjar/features/connect/presentation/back_to_connect.dart';
import 'package:nightjar/features/household/domain/currencies.dart';
import 'package:nightjar/features/household/presentation/section_card.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/validation.dart';

/// First-run setup on a server nobody is on yet (`POST /api/setup/first-user`), offered only
/// while `GET /api/setup/status` says so. The account is created, then signed in with the same
/// credentials — the server hands out none from setup (authentication-and-households.md).
///
/// Three steps, as on the web: you, your household, then a summary with **Create my household**.
/// Each step checks only its own fields before **Continue**, and **Back** keeps what was typed.
/// Nothing is sent before the last step, which sends all five fields in the one request it always
/// has. The operator is told there that they will be able to see everything anyone in the
/// household records; anyone they invite is told the same before joining.
class SetupScreen extends ConsumerStatefulWidget {
  const SetupScreen({super.key});

  @override
  ConsumerState<SetupScreen> createState() => _SetupScreenState();
}

class _SetupScreenState extends ConsumerState<SetupScreen> {
  static const _steps = 3;

  final _form = GlobalKey<FormState>();
  final _name = TextEditingController();
  final _email = TextEditingController();
  final _password = TextEditingController();
  final _household = TextEditingController();
  // The web's default too: most households start in dollars, and it is one field to change.
  final _currency = TextEditingController(text: 'USD');
  int _step = 1;
  AppError? _error;
  bool _busy = false;

  @override
  void dispose() {
    for (final c in [_name, _email, _password, _household, _currency]) {
      c.dispose();
    }
    super.dispose();
  }

  void _continue() {
    if (!(_form.currentState?.validate() ?? false)) return;
    setState(() => _step++);
  }

  void _back() => setState(() {
    _step--;
    _error = null;
  });

  Future<void> _create() async {
    final api = ref.read(apiClientProvider);
    if (api == null) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    final email = _email.text.trim();
    final password = _password.text;
    try {
      // A launch check that failed is waited for or run again here, so the first tap works.
      await ref.read(sessionProvider.notifier).ensureVersionConfirmed();
      final csrf = await csrfForPublicWrite(api);
      await api.write(
        'POST',
        '/api/setup/first-user',
        public: true,
        headers: csrf.headers,
        body: {
          'displayName': _name.text.trim(),
          'email': email,
          'password': password,
          'householdName': _household.text.trim(),
          'baseCurrency': _currency.text.trim().toUpperCase(),
        },
      );
      if (!mounted) return;
      await ref
          .read(sessionProvider.notifier)
          .signIn(
            email: email,
            password: password,
            deviceLabel: deviceLabelFor(ref.read(targetPlatformProvider), context.l10n),
          );
    } on AppError catch (error) {
      // Refused or unreachable: back to the first step, where the password is typed again.
      if (mounted) {
        setState(() {
          _error = error;
          _step = 1;
        });
      }
    } finally {
      // Cleared whatever happened, as before the steps: kept no longer than this attempt.
      _password.clear();
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final error = _error;
    final last = _step == _steps;
    return AuthCard(
      leading: const BackToConnect(),
      title: switch (_step) {
        1 => l.setup_step1,
        2 => l.setup_step2,
        _ => l.setup_step3,
      },
      subtitle: l.setup_step('$_step', '$_steps'),
      body: Form(
        key: _form,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            ...switch (_step) {
              1 => _you(l),
              2 => _yourHousehold(l),
              _ => _summary(l),
            },
            if (error != null) Gutter(child: NoticeBanner(text: context.errorMessage(error))),
            Gutter(
              child: Row(
                children: [
                  if (_step > 1) ...[
                    OutlinedButton(onPressed: _busy ? null : _back, child: Text(l.setup_back)),
                    const SizedBox(width: SpaceTokens.s2),
                  ],
                  Expanded(
                    child: FilledButton(
                      onPressed: _busy ? null : (last ? _create : _continue),
                      child: Text(
                        last ? (_busy ? l.setup_creating : l.setup_create) : l.setup_continue,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  List<Widget> _you(AppLocalizations l) => [
    Gutter(
      child: TextFormField(
        controller: _name,
        textInputAction: TextInputAction.next,
        decoration: InputDecoration(labelText: l.setup_name),
        validator: (v) => Rules.required(l, v ?? ''),
      ),
    ),
    Gutter(
      child: TextFormField(
        controller: _email,
        keyboardType: TextInputType.emailAddress,
        autocorrect: false,
        enableSuggestions: false,
        textInputAction: TextInputAction.next,
        decoration: InputDecoration(labelText: l.setup_email),
        validator: (v) => Rules.email(l, v ?? ''),
      ),
    ),
    Gutter(
      child: TextFormField(
        controller: _password,
        obscureText: true,
        autocorrect: false,
        enableSuggestions: false,
        decoration: InputDecoration(
          labelText: l.setup_password,
          helperText: l.setup_passwordHint('${Rules.minimumPasswordLength}'),
          helperMaxLines: 3,
        ),
        validator: (v) => Rules.password(l, v ?? ''),
      ),
    ),
  ];

  List<Widget> _yourHousehold(AppLocalizations l) => [
    Lede(l.setup_step2Lede),
    Gutter(
      child: TextFormField(
        controller: _household,
        textInputAction: TextInputAction.next,
        decoration: InputDecoration(labelText: l.setup_householdName),
        validator: (v) => Rules.required(l, v ?? ''),
      ),
    ),
    Gutter(
      child: TextFormField(
        controller: _currency,
        autocorrect: false,
        textCapitalization: TextCapitalization.characters,
        maxLength: 3,
        buildCounter: nearLimitCounter,
        decoration: InputDecoration(
          labelText: l.setup_baseCurrency,
          helperText: l.setup_baseCurrencyHint,
          helperMaxLines: 3,
        ),
        validator: (v) => Rules.currency(l, v ?? ''),
      ),
    ),
  ];

  List<Widget> _summary(AppLocalizations l) => [
    Gutter(
      child: SettingsRow(label: _household.text.trim(), hint: l.setup_householdName),
    ),
    Gutter(
      child: SettingsRow(
        label: currencyLabel(_currency.text.trim().toUpperCase(), context.localeName),
        hint: l.setup_baseCurrency,
      ),
    ),
    Gutter(child: Text(l.setup_youOwn)),
    Gutter(child: NoticeBanner(text: l.setup_operatorNote)),
  ];
}
