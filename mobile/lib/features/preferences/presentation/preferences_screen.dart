import 'dart:async';

import 'package:budget_owl/core/config/app_version.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/l10n/l10n.dart';
import 'package:budget_owl/core/platform/reminders.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/core/theme/tokens.dart';
import 'package:budget_owl/features/devices/data/devices.dart';
import 'package:budget_owl/features/household/data/household_repository.dart';
import 'package:budget_owl/features/household/domain/currencies.dart';
import 'package:budget_owl/features/household/presentation/section_card.dart';
import 'package:budget_owl/features/preferences/data/card_reminders_choice.dart';
import 'package:budget_owl/features/preferences/data/theme_choice.dart';
import 'package:budget_owl/features/preferences/domain/locales.dart';
import 'package:budget_owl/features/preferences/presentation/password_sheet.dart';
import 'package:budget_owl/l10n/gen/app_localizations.dart';
import 'package:budget_owl/shared/widgets/bo_icon.dart';
import 'package:budget_owl/shared/widgets/screen.dart';
import 'package:budget_owl/shared/widgets/status.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';

/// The member's own preferences (authentication-and-households.md, `/preferences`, and its
/// *Redesign (A)* section): rows in four cards, each a label, one hint line and a control.
///
/// - **Look and language.** The theme is kept on this phone only and applied at once; it needs no
///   connection and is never sent. Language and display currency are the member's, saved with
///   `PATCH …/members/me`, so they follow the member to the web. Each saves as it is chosen, as on
///   the web: there is no Save button, and a choice made while an earlier one is still saving is
///   sent once that save is done (the latest only). "Follow the household" and "Follow this
///   device" are sent as `null`. A `VIEWER` may save them: they are self-scoped.
/// - **Privacy and sign-in.** *Password* opens the change form (`POST /api/auth/password`), after
///   which the phone signs out by the ordinary sign-out (the server has revoked its token).
///   *Signed-in devices* summarises `GET /api/auth/devices` and opens Devices. *Sign out* is More's
///   sign-out, unchanged.
/// - **Reminders and calendars.** Card reminders are this phone's own (ADR-0080): on by default,
///   never offered to a `VIEWER`. The server's notifications and the calendar link open their pages.
/// - **About.** This app's version and What's new; where the data lives.
///
/// Not drawn, because nothing is built behind them: *Week starts on*, *Hide amounts on open*,
/// *Changed … ago* and *Updated … ago* (the spec's cut rows).
class PreferencesScreen extends ConsumerStatefulWidget {
  const PreferencesScreen({super.key});

  @override
  ConsumerState<PreferencesScreen> createState() => _PreferencesScreenState();
}

class _PreferencesScreenState extends ConsumerState<PreferencesScreen> {
  String _currency = '';
  String _locale = '';
  int _formRevision = 0;
  bool _saving = false;
  bool _queued = false;
  bool _saved = false;
  bool _remindersBlocked = false;
  AppError? _error;

  @override
  void initState() {
    super.initState();
    // Filled from the member as the server last said, and again after a save re-reads it.
    (String, String) saved(SessionSignedIn? s) =>
        (s?.membership?.displayCurrency ?? '', s?.membership?.locale ?? '');
    final (currency, locale) = saved(ref.read(signedInProvider));
    _currency = currency;
    _locale = locale;
    // Not while a save is on its way: the fields show what was chosen and is being sent, and a
    // re-read between two saves must not snap them back to the earlier choice.
    ref.listenManual(signedInProvider.select(saved), (_, next) {
      if (_saving) return;
      setState(() {
        _currency = next.$1;
        _locale = next.$2;
        _formRevision++;
      });
    });
  }

  void _choose({String? currency, String? locale}) {
    setState(() {
      _currency = currency ?? _currency;
      _locale = locale ?? _locale;
    });
    unawaited(_save());
  }

  Future<void> _save() async {
    if (_saving) {
      _queued = true;
      return;
    }
    setState(() {
      _saving = true;
      _saved = false;
      _error = null;
    });
    try {
      await ref
          .read(householdWriterProvider)
          .savePreferences(displayCurrency: _currency, locale: _locale);
      if (mounted) setState(() => _saved = true);
    } on AppError catch (error) {
      if (mounted) setState(() => _error = error);
    } finally {
      _saving = false;
      if (mounted) setState(() {});
    }
    if (_queued && mounted) {
      _queued = false;
      await _save();
    }
  }

  /// Turning reminders on asks for notifications here, where the person has just asked for them;
  /// if the phone says no, the switch stays off and says where to allow them.
  Future<void> _setReminders({required bool on}) async {
    final allowed = !on || await ref.read(reminderPlatformProvider).ensureAllowed();
    if (!mounted) return;
    setState(() => _remindersBlocked = !allowed);
    await ref.read(cardRemindersChoiceProvider.notifier).choose(on: on && allowed);
  }

  /// More's sign-out, word for word and call for call: confirmed, then the session's sign-out.
  Future<void> _signOut() async {
    final l = context.l10n;
    final confirmed = await confirmAction(
      context,
      heading: l.more_signOutHeading,
      message: l.more_signOutMessage,
      action: l.nav_signOut,
      destructive: true,
    );
    if (confirmed) await ref.read(sessionProvider.notifier).signOut();
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final session = ref.watch(signedInProvider);
    final membership = session?.membership;
    final online = canWriteNow(ref);
    final error = _error;
    const gap = SizedBox(height: SpaceTokens.s2);
    return Screen(
      title: l.nav_preferences,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (session != null) Lede(l.preferences_lede(session.user.displayName)),
          SettingsCard(
            title: l.preferences_look_heading,
            children: [
              SettingsRow(
                label: l.preferences_theme,
                hint: l.preferences_themeHint,
                below: const _ThemeChoice(),
              ),
              if (membership != null) ...[
                if (error != null) ...[
                  NoticeBanner(text: writeErrorText(context, ref, error)),
                  gap,
                ],
                if (_saved) ...[NoticeBanner(text: l.preferences_saved, success: true), gap],
                SettingsRow(
                  label: l.preferences_locale,
                  // Not the web's "Dates and numbers follow it": this app does not format by the
                  // member's locale yet, so it says what is true here.
                  hint: l.preferences_localeHintPhone,
                  below: ChoiceField(
                    key: ValueKey('locale-$_formRevision'),
                    value: _locale,
                    label: l.preferences_locale,
                    showLabel: false,
                    choices: [
                      (value: '', label: l.preferences_followDevice, ltr: false),
                      for (final tag in localeChoices(_locale))
                        (value: tag, label: localeLabel(tag), ltr: false),
                    ],
                    onChanged: online ? (value) => _choose(locale: value ?? '') : null,
                  ),
                ),
                SettingsRow(
                  label: l.preferences_currency,
                  hint: l.preferences_currencyHint(
                    currencyLabel(membership.baseCurrency, context.localeName),
                  ),
                  below: ChoiceField(
                    key: ValueKey('currency-$_formRevision'),
                    value: _currency,
                    label: l.preferences_currency,
                    showLabel: false,
                    choices: [
                      (
                        value: '',
                        label: l.preferences_followHousehold(membership.baseCurrency),
                        ltr: false,
                      ),
                      for (final code in currencyChoices(_currency))
                        (value: code, label: currencyLabel(code, context.localeName), ltr: true),
                    ],
                    onChanged: online ? (value) => _choose(currency: value ?? '') : null,
                  ),
                ),
                const OfflineNote(),
              ],
            ],
          ),
          SettingsCard(
            title: l.preferences_privacy_heading,
            children: [
              SettingsRow(
                label: l.preferences_password,
                control: OutlinedButton(
                  onPressed: online ? () => unawaited(showPasswordSheet(context)) : null,
                  child: Text(l.preferences_passwordChange),
                ),
              ),
              SettingsRow(
                label: l.preferences_devices,
                hint: _devicesSummary(l, ref.watch(devicesProvider).data),
                control: OutlinedButton(
                  onPressed: () => context.go('/more/devices'),
                  child: Text(l.preferences_devicesReview),
                ),
              ),
              SettingsRow(
                label: l.preferences_signOut,
                hint: l.preferences_signOutHint,
                control: OutlinedButton(
                  onPressed: () => unawaited(_signOut()),
                  child: Text(l.nav_signOut),
                ),
              ),
            ],
          ),
          if (membership != null)
            SettingsCard(
              title: l.preferences_reminders_heading,
              children: [
                // A VIEWER pays no card, so is never reminded to (money-flow.md, "Card reminders").
                if (membership.role.canWrite) ?_cardReminders(context),
                SettingsRow(
                  label: l.notifications_heading,
                  hint: l.notifications_lede,
                  control: _OpenButton(
                    label: l.notifications_heading,
                    onPressed: () => context.go('/more/preferences/notifications'),
                  ),
                ),
                SettingsRow(
                  label: l.preferences_calendar,
                  hint: l.preferences_calendarHint,
                  control: _OpenButton(
                    label: l.preferences_calendar,
                    onPressed: () => context.go('/more/preferences/calendar'),
                  ),
                ),
              ],
            ),
          SettingsCard(
            title: l.preferences_about_heading,
            children: [
              SettingsRow(
                label: l.preferences_version(ref.watch(appVersionProvider)),
                control: OutlinedButton(
                  onPressed: () => context.go('/more/whats-new'),
                  child: Text(l.nav_whatsNew),
                ),
              ),
              SettingsRow(label: l.preferences_yourData, hint: l.preferences_yourDataHint),
            ],
          ),
        ],
      ),
    );
  }

  Widget? _cardReminders(BuildContext context) {
    final l = context.l10n;
    final reminders = ref.watch(cardRemindersChoiceProvider);
    final named = ref.watch(cardReminderNamesProvider);
    if (reminders == null) return null;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SettingsRow(
          label: l.preferences_cardReminders,
          hint: l.preferences_cardRemindersHint,
          control: Semantics(
            label: l.preferences_cardReminders,
            child: Switch(
              value: reminders,
              onChanged: (on) => _setReminders(on: on),
            ),
          ),
        ),
        if (_remindersBlocked) NoticeBanner(text: l.preferences_cardRemindersBlocked),
        // #199: only while there are reminders to name. Off by default, this phone only; either
        // this or "Include names and amounts" names the card (money-flow.md, "Card reminders").
        if (reminders && named != null)
          SettingsRow(
            label: l.preferences_cardReminderNames,
            hint: l.preferences_cardReminderNamesHint,
            control: Semantics(
              label: l.preferences_cardReminderNames,
              child: Switch(
                value: named,
                onChanged: (on) =>
                    unawaited(ref.read(cardReminderNamesProvider.notifier).choose(on: on)),
              ),
            ),
          ),
      ],
    );
  }
}

/// "This phone and 2 more", from `GET /api/auth/devices`: the ones that are not this phone.
/// Nothing until the list has been read; the row's **Review** opens it either way.
String? _devicesSummary(AppLocalizations l, List<Device>? devices) {
  if (devices == null) return null;
  final others = devices.where((d) => !d.current).length;
  return switch (others) {
    0 => l.preferences_devicesSummaryPhone_none,
    1 => l.preferences_devicesSummaryPhone_one,
    _ => l.preferences_devicesSummaryPhone_many('$others'),
  };
}

/// Light, Dark, Match device: on this phone only, applied at once.
class _ThemeChoice extends ConsumerWidget {
  const _ThemeChoice();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    return Semantics(
      label: l.preferences_theme,
      child: SegmentedButton<ThemeChoice>(
        segments: [
          ButtonSegment(value: ThemeChoice.light, label: Text(l.preferences_theme_light)),
          ButtonSegment(value: ThemeChoice.dark, label: Text(l.preferences_theme_dark)),
          ButtonSegment(value: ThemeChoice.system, label: Text(l.preferences_theme_system)),
        ],
        selected: {ref.watch(themeChoiceProvider)},
        showSelectedIcon: false,
        onSelectionChanged: (chosen) => ref.read(themeChoiceProvider.notifier).choose(chosen.first),
      ),
    );
  }
}

/// A row's way into its own page: a chevron that says where it goes to a screen reader.
class _OpenButton extends StatelessWidget {
  const _OpenButton({required this.label, required this.onPressed});

  final String label;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) => IconButton(
    tooltip: label,
    onPressed: onPressed,
    // The design's chevron, turned to point onward in a right-to-left layout.
    icon: Transform.flip(
      flipX: Directionality.of(context) == TextDirection.rtl,
      child: const BoIcon(BoIcons.chevR, size: 20),
    ),
  );
}
