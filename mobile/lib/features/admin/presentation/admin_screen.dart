import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart' show DateFormat, NumberFormat;
import 'package:material_ui/material_ui.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/config/environment.dart';
import 'package:nightjar/core/errors/app_error.dart';
import 'package:nightjar/core/l10n/l10n.dart';
import 'package:nightjar/core/session/session.dart';
import 'package:nightjar/core/theme/app_theme.dart';
import 'package:nightjar/core/theme/tokens.dart';
import 'package:nightjar/features/admin/data/admin_repository.dart';
import 'package:nightjar/features/admin/domain/admin.dart';
import 'package:nightjar/features/admin/domain/settings_patch.dart';
import 'package:nightjar/features/admin/domain/system_health.dart';
import 'package:nightjar/features/admin/presentation/time_zone_sheet.dart';
import 'package:nightjar/features/household/presentation/section_card.dart';
import 'package:nightjar/l10n/gen/app_localizations.dart';
import 'package:nightjar/shared/widgets/bo_icon.dart';
import 'package:nightjar/shared/widgets/field_counter.dart';
import 'package:nightjar/shared/widgets/plan_widgets.dart' show CardNote, Sentence;
import 'package:nightjar/shared/widgets/screen.dart';
import 'package:nightjar/shared/widgets/status.dart';
import 'package:nightjar/shared/widgets/status_chip.dart';

/// The operator's console (admin-console.md): this instance, how people sign in, and who can.
///
/// **Reached only by the instance administrator.** More lists it only when `/api/auth/me` says
/// `instanceAdmin`, and the router sends anybody else who opens `/more/admin` back to More — but
/// both are courtesies: every route here answers `403 not-instance-admin` to anybody else, a
/// household `OWNER` included, and this screen shows that refusal translated if it ever meets it.
///
/// It holds no financial data. Four behaviours are rules rather than layout, as on the web:
///
/// - **The client secret field is empty on every load and every save**, and is sent only when
///   something was typed into it. Whether a secret is set is said in words, never as dots.
/// - **While password sign-in cannot be turned off, no switch is offered**: the rule is stated
///   beside it. Turning it off, when allowed, names the recovery command first.
/// - **Turning the provider off is confirmed**, because the server switches password sign-in back on.
/// - **A change is diffed against the copy the form was filled from**, with that copy's `version`.
///   If somebody saved first, the `409` re-reads the server's copy, names the settings that moved
///   — names only, one of them is a secret — keeps what was typed, and waits for a choice.
class AdminScreen extends ConsumerStatefulWidget {
  const AdminScreen({super.key});

  @override
  ConsumerState<AdminScreen> createState() => _AdminScreenState();
}

class _AdminScreenState extends ConsumerState<AdminScreen> {
  final _form = GlobalKey<FormState>();
  final _issuer = TextEditingController();
  final _clientId = TextEditingController();
  final _secret = TextEditingController();
  bool _registrationOpen = false;

  /// Optional features start folded (the owner's decision, 2026-12-27), as on the web: the heading
  /// says how many are on, and a tap opens the rows. Each row's state lives here, not in the row,
  /// so folding loses nothing.
  bool _featuresOpen = false;
  bool _passwordLoginEnabled = true;
  bool _oidcEnabled = false;
  bool _provisioning = false;

  /// The server's copy the form was filled from: what a change is diffed against, and whose
  /// `version` it carries. Replaced only by a fill, never behind the form's back.
  InstanceSettings? _opened;

  /// Which settings somebody else changed, while a conflict waits for a decision.
  List<SettingsField>? _conflict;

  bool _saving = false;
  bool _metalSaving = false;
  AppError? _metalError;
  bool? _metalSavedOn;
  bool _securitySaving = false;
  AppError? _securityError;
  bool? _securitySavedOn;
  bool _indexSaving = false;
  AppError? _indexError;
  bool? _indexSavedOn;
  bool _vinSaving = false;
  AppError? _vinError;
  bool? _vinSavedOn;
  bool _notificationsSaving = false;
  final _lanEntry = TextEditingController();
  AppError? _notificationsError;
  bool _notificationsSaved = false;
  bool _calendarSaving = false;
  AppError? _calendarError;
  bool? _calendarSavedOn;
  bool _bankSaving = false;
  AppError? _bankError;
  bool? _bankSavedOn;
  bool _zoneSaving = false;
  AppError? _zoneError;
  String? _zoneSaved;
  bool _zoneFromDevice = false;

  /// The device's zone is offered once per visit, however the save goes.
  bool _deviceZoneTried = false;
  String? _notice;
  AppError? _error;

  @override
  void initState() {
    super.initState();
    final first = ref.read(settingsProvider).data;
    if (first != null) _fill(first);
    ref.listenManual(settingsProvider, (_, next) {
      unawaited(_adoptDeviceZone(next));
      final latest = next.data;
      // A newer copy (the cached one, then the server's) fills a form nobody has touched. A form
      // somebody is editing keeps what they typed; its save carries the version it was filled
      // from, so a change made elsewhere meanwhile is a 409, never silently undone.
      if (latest == null || _conflict != null || (_opened != null && _dirty)) return;
      setState(() => _fill(latest));
    });
    unawaited(_adoptDeviceZone(ref.read(settingsProvider)));
  }

  /// Once, and only while no zone has ever been chosen (`null`; an explicit UTC is a choice) and
  /// the copy is the server's own, not a cached one: this device says where the household is. Only
  /// the administrator reaches this screen. A refused save is not retried; the row is there.
  Future<void> _adoptDeviceZone(Snapshot<InstanceSettings> snapshot) async {
    final latest = snapshot.data;
    if (_deviceZoneTried ||
        latest == null ||
        snapshot.loading ||
        snapshot.error != null ||
        !latest.hasTimeZone ||
        latest.timeZone != null) {
      return;
    }
    _deviceZoneTried = true;
    final device = await ref.read(deviceTimeZoneProvider)();
    if (!mounted || device == null || device.isEmpty) return;
    await _setTimeZone(latest, device, fromDevice: true);
  }

  @override
  void dispose() {
    _issuer.dispose();
    _clientId.dispose();
    _secret.dispose();
    _lanEntry.dispose();
    super.dispose();
  }

  SigningInForm get _value => SigningInForm(
    registrationOpen: _registrationOpen,
    passwordLoginEnabled: _passwordLoginEnabled,
    oidcEnabled: _oidcEnabled,
    oidcIssuerUri: _issuer.text,
    oidcClientId: _clientId.text,
    oidcClientSecret: _secret.text,
    oidcProvisioningEnabled: _provisioning,
  );

  bool get _dirty {
    final opened = _opened;
    if (opened == null) return false;
    final now = _value;
    final then = SigningInForm.of(opened);
    return now.registrationOpen != then.registrationOpen ||
        now.passwordLoginEnabled != then.passwordLoginEnabled ||
        now.oidcEnabled != then.oidcEnabled ||
        now.oidcIssuerUri != then.oidcIssuerUri ||
        now.oidcClientId != then.oidcClientId ||
        now.oidcClientSecret.isNotEmpty ||
        now.oidcProvisioningEnabled != then.oidcProvisioningEnabled;
  }

  /// Fills the form from [settings], which becomes the copy changes are diffed against. The
  /// secret is emptied: there is no value to show, and none was ever sent here.
  void _fill(InstanceSettings settings) {
    final form = SigningInForm.of(settings);
    _opened = settings;
    _registrationOpen = form.registrationOpen;
    _passwordLoginEnabled = form.passwordLoginEnabled;
    _oidcEnabled = form.oidcEnabled;
    _issuer.text = form.oidcIssuerUri;
    _clientId.text = form.oidcClientId;
    _secret.clear();
    _provisioning = form.oidcProvisioningEnabled;
  }

  Future<void> _refresh() => Future.wait([
    ref.read(instanceProvider.notifier).refresh(),
    ref.read(settingsProvider.notifier).refresh(),
    ref.read(adminAccountsProvider.notifier).refresh(),
  ]);

  /// Save. Turning the provider off is confirmed first; everything else goes straight through.
  Future<void> _submit() async {
    final opened = _opened;
    if (opened == null || _saving || _conflict != null) return;
    if (!(_form.currentState?.validate() ?? false)) return;
    if (opened.oidcEnabled && !_oidcEnabled) {
      final l = context.l10n;
      final confirmed = await confirmAction(
        context,
        heading: l.admin_oidcOffHeading,
        message: l.admin_oidcOffMessage,
        action: l.admin_oidcOffConfirm,
        destructive: true,
      );
      if (!mounted) return;
      if (!confirmed) {
        // Nothing was sent, so the provider is still on: only that switch goes back, and
        // everything else that was typed stays.
        setState(() => _oidcEnabled = opened.oidcEnabled);
        return;
      }
    }
    await _save(opened);
  }

  Future<void> _save(InstanceSettings opened) async {
    final patch = buildSettingsPatch(opened, _value);
    setState(() {
      _notice = null;
      _error = null;
    });
    if (settingsPatchIsEmpty(patch)) {
      setState(() => _notice = context.l10n.admin_nothingChanged);
      return;
    }
    setState(() => _saving = true);
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings(patch);
      if (!mounted) return;
      setState(() {
        _fill(saved);
        _notice = context.l10n.admin_saved;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      if (error.status == 409 && error.code == 'stale-version') {
        await _explainConflict(opened);
      } else if (error.status == 409 && error.code == 'password-login-locked') {
        // The rule was met between the read and the save: say so, and show what is true now.
        setState(() => _error = error);
        await ref.read(settingsProvider.notifier).refresh();
        final latest = ref.read(settingsProvider).data;
        if (mounted && latest != null) setState(() => _fill(latest));
      } else {
        setState(() => _error = error);
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  /// Somebody else saved first. Re-read, name what moved, and stop: the next move is the
  /// administrator's. What they typed stays, and nothing has been written.
  Future<void> _explainConflict(InstanceSettings opened) async {
    await ref.read(settingsProvider.notifier).refresh();
    if (!mounted) return;
    final snapshot = ref.read(settingsProvider);
    final latest = snapshot.data;
    if (snapshot.error != null || latest == null || latest.version == opened.version) {
      // The re-read failed too. Say that rather than inventing a list of what changed.
      setState(() => _error = snapshot.error ?? const AppError.unexpected());
      return;
    }
    setState(() {
      _conflict = differingSettings(opened, latest);
      // "Save mine anyway" sends against the copy the person has now been told about.
      _opened = latest;
    });
  }

  void _takeLatest() {
    final latest = _opened;
    setState(() {
      _conflict = null;
      if (latest != null) _fill(latest);
    });
  }

  Future<void> _keepMine() async {
    setState(() => _conflict = null);
    // Through submit, so a conflict cannot become the one route that turns the provider off
    // without the confirmation.
    await _submit();
  }

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final instance = ref.watch(instanceProvider);
    final settings = ref.watch(settingsProvider);
    final accounts = ref.watch(adminAccountsProvider);
    final myUserId = ref.watch(signedInProvider)?.user.id ?? '';
    return Screen(
      title: l.nav_admin,
      onRefresh: _refresh,
      body: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Lede(l.admin_lede),
          SnapshotView(
            snapshot: instance,
            onRetry: () => unawaited(ref.read(instanceProvider.notifier).refresh()),
            builder: (context, info, stale) => Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (stale != null) Gutter(child: stale),
                // Health, Last backup and Version, from System health's own read
                // (`GET /api/admin/health`) and the instance block. Never "Up to date": knowing
                // that would mean asking a server we run (non-negotiable 9).
                _StatusTiles(health: ref.watch(systemHealthProvider), version: info.version),
                _InstanceFacts(
                  info: info,
                  below: [if (_opened?.hasTimeZone ?? false) _timeZone(context, _opened!)],
                ),
              ],
            ),
          ),
          // Logs (logs.md, ADR-0090): its own screen, read only when opened. A server a
          // release behind has no such routes, and the screen says so when it is opened.
          if (instance.hasData)
            SectionCard(
              title: l.admin_logs_heading,
              children: [
                ListTile(
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(l.admin_logs_open),
                  subtitle: Text(l.admin_logs_lede),
                  trailing: const Icon(Icons.chevron_right),
                  onTap: () => context.go('/more/admin/logs'),
                ),
              ],
            ),
          if (instance.hasData)
            SnapshotView(
              snapshot: settings,
              onRetry: () => unawaited(ref.read(settingsProvider.notifier).refresh()),
              builder: (context, _, stale) => Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  if (stale != null && !instance.isStale) Gutter(child: stale),
                  if (_opened case final opened?) ...[
                    if (_hasFeatures(opened)) _features(context, opened),
                    _signingIn(context, opened),
                  ],
                ],
              ),
            ),
          if (instance.hasData)
            SnapshotView(
              snapshot: accounts,
              onRetry: () => unawaited(ref.read(adminAccountsProvider.notifier).refresh()),
              builder: (context, list, _) => _Accounts(accounts: list, myUserId: myUserId),
            ),
        ],
      ),
    );
  }

  static bool _hasFeatures(InstanceSettings o) =>
      o.bankConnectionsEnabled != null ||
      o.metalPricesSource != null ||
      o.securityPricesSource != null ||
      o.housePriceIndexSource != null ||
      o.vinLookupSource != null ||
      o.notificationsEnabled != null ||
      o.calendarFeedsEnabled != null;

  /// Optional features: folded under a heading that says how many are on; open, one row per
  /// switch, each its name, one line saying what it sends, and the switch; under each, the full
  /// disclosure it always carried. A switch saves at once, as its button did, against the version
  /// the screen holds.
  Widget _features(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    return SettingsCard(
      children: [
        FeaturesHeading(
          on: optionalFeaturesOn(opened),
          open: _featuresOpen,
          onToggle: () => setState(() => _featuresOpen = !_featuresOpen),
        ),
        Padding(
          padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s2),
          child: Text(
            l.admin_features_lede,
            style: Theme.of(context).textTheme.bodySmall?.copyWith(color: context.colors.ink3),
          ),
        ),
        if (_featuresOpen) ..._featureRows(context, opened),
      ],
    );
  }

  List<Widget> _featureRows(BuildContext context, InstanceSettings opened) => [
    if (opened.bankConnectionsEnabled != null) _bankConnections(context, opened),
    if (opened.metalPricesSource != null) _metalPrices(context, opened),
    if (opened.securityPricesSource != null) _securityPrices(context, opened),
    if (opened.housePriceIndexSource != null) _houseIndex(context, opened),
    if (opened.vinLookupSource != null) _vinLookup(context, opened),
    if (opened.notificationsEnabled != null) _notifications(context, opened),
    if (opened.calendarFeedsEnabled != null) _calendarFeeds(context, opened),
  ];

  /// The instance's time zone (ADR-0053), under "This instance" as on the web. Its own save, and
  /// the list is read only when the picker opens.
  Widget _timeZone(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final error = _zoneError;
    final saved = _zoneSaved;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Semantics(header: true, child: Text(l.admin_timeZone_heading, style: text.titleSmall)),
        const SizedBox(height: SpaceTokens.s1),
        Hint(l.admin_timeZone_note),
        ListTile(
          contentPadding: EdgeInsetsDirectional.zero,
          title: Text(l.admin_timeZone_label),
          subtitle: Text(opened.timeZone ?? l.admin_timeZone_choose),
          trailing: const Icon(Icons.chevron_right),
          enabled: !_zoneSaving && canWriteNow(ref),
          onTap: () => unawaited(_pickTimeZone(opened)),
        ),
        if (_zoneFromDevice) Hint(l.admin_timeZone_fromDevice),
        if (error != null)
          NoticeBanner(icon: Icons.error_outline, text: writeErrorText(context, ref, error)),
        if (saved != null) NoticeBanner(success: true, text: l.admin_timeZone_saved(saved)),
        const OfflineNote(),
      ],
    );
  }

  Future<void> _pickTimeZone(InstanceSettings opened) async {
    final picked = await showTimeZoneSheet(context, current: opened.timeZone);
    if (!mounted || picked == null || picked == opened.timeZone) return;
    await _setTimeZone(_opened ?? opened, picked);
  }

  Future<void> _setTimeZone(InstanceSettings opened, String name, {bool fromDevice = false}) async {
    if (_zoneSaving) return;
    setState(() {
      _zoneSaving = true;
      _zoneError = null;
      _zoneSaved = null;
      _zoneFromDevice = false;
    });
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings({
        'timeZone': name,
        'version': opened.version,
      });
      if (!mounted) return;
      setState(() {
        _opened = saved;
        _zoneSaved = fromDevice ? null : saved.timeZone ?? name;
        _zoneFromDevice = fromDevice;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() => _zoneError = error);
      await ref.read(settingsProvider.notifier).refresh();
      final latest = ref.read(settingsProvider).data;
      if (mounted && latest != null) setState(() => _opened = latest);
    } finally {
      if (mounted) setState(() => _zoneSaving = false);
    }
  }

  /// Live metal prices (ADR-0050): what is sent and where, said whether the switch is on or off,
  /// and its own save — never half a signing-in form. What was typed below stays as it was.
  Widget _metalPrices(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final on = opened.metalPricesEnabled ?? false;
    final host = opened.metalPricesSource ?? '';
    final online = canWriteNow(ref);
    final error = _metalError;
    return _FeatureRow(
      name: l.admin_metalPrices_heading,
      hint: l.admin_sends_metalPrices,
      on: on,
      onChanged: _metalSaving || !online ? null : (to) => _setMetalPrices(opened, to),
      children: [
        CardNote(on ? l.admin_metalPrices_on : l.admin_metalPrices_off),
        const SizedBox(height: SpaceTokens.s2),
        Sentence(l.admin_metalPrices_whatIsSent(host)),
        CardNote(l.admin_metalPrices_whenOff),
        if (error != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: context.errorMessage(error)),
          ),
        if (_metalSavedOn != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(
              success: true,
              text: _metalSavedOn! ? l.admin_metalPrices_savedOn : l.admin_metalPrices_savedOff,
            ),
          ),
      ],
    );
  }

  Future<void> _setMetalPrices(InstanceSettings opened, bool on) async {
    setState(() {
      _metalSaving = true;
      _metalError = null;
      _metalSavedOn = null;
    });
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings({
        'metalPricesEnabled': on,
        'version': opened.version,
      });
      if (!mounted) return;
      setState(() {
        _opened = saved;
        _metalSavedOn = saved.metalPricesEnabled ?? false;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() => _metalError = error);
      await ref.read(settingsProvider.notifier).refresh();
      final latest = ref.read(settingsProvider).data;
      if (mounted && latest != null) setState(() => _opened = latest);
    } finally {
      if (mounted) setState(() => _metalSaving = false);
    }
  }

  /// Investment prices (ADR-0071): what is sent, to whom and what that tells them, said whether the
  /// switch is on or off; without the self-hoster's key, how to add one and no switch.
  Widget _securityPrices(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final on = opened.securityPricesEnabled ?? false;
    final host = opened.securityPricesSource ?? '';
    final online = canWriteNow(ref);
    final error = _securityError;
    final usable = opened.securityPricesConfigured || on;
    return _FeatureRow(
      name: l.admin_securityPrices_heading,
      hint: l.admin_sends_securityPrices,
      on: on,
      // Without the self-hoster's key: how to add one, and no switch.
      showSwitch: usable,
      onChanged: _securitySaving || !online ? null : (to) => _setSecurityPrices(opened, to),
      children: [
        CardNote(on ? l.admin_securityPrices_on : l.admin_securityPrices_off),
        const SizedBox(height: SpaceTokens.s2),
        // What is sent, to whom, and what that tells them: one plain sentence each.
        for (final sentence in [
          l.admin_securityPrices_sent_asks(host),
          l.admin_securityPrices_sent_which,
          l.admin_securityPrices_sent_carries,
          l.admin_securityPrices_sent_learns(host),
          l.admin_securityPrices_sent_timing(host),
          l.admin_securityPrices_sent_ip(host),
        ])
          Sentence(sentence),
        CardNote(l.admin_securityPrices_whenOff),
        if (error != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: context.errorMessage(error)),
          ),
        if (_securitySavedOn != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(
              success: true,
              text: _securitySavedOn!
                  ? l.admin_securityPrices_savedOn
                  : l.admin_securityPrices_savedOff,
            ),
          ),
        if (!usable) CardNote(l.admin_securityPrices_noKey),
      ],
    );
  }

  Future<void> _setSecurityPrices(InstanceSettings opened, bool on) async {
    setState(() {
      _securitySaving = true;
      _securityError = null;
      _securitySavedOn = null;
    });
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings({
        'securityPricesEnabled': on,
        'version': opened.version,
      });
      if (!mounted) return;
      setState(() {
        _opened = saved;
        _securitySavedOn = saved.securityPricesEnabled ?? false;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() => _securityError = error);
      await ref.read(settingsProvider.notifier).refresh();
      final latest = ref.read(settingsProvider).data;
      if (mounted && latest != null) setState(() => _opened = latest);
    } finally {
      if (mounted) setState(() => _securitySaving = false);
    }
  }

  /// The house price index (ADR-0072): what is downloaded, from whom, and that nothing is sent,
  /// said whether the switch is on or off, with its own save.
  Widget _houseIndex(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final on = opened.housePriceIndexEnabled ?? false;
    final host = opened.housePriceIndexSource ?? '';
    final loaded = opened.housePriceIndexLoadedAt;
    final online = canWriteNow(ref);
    final error = _indexError;
    return _FeatureRow(
      name: l.admin_housePriceIndex_heading,
      hint: l.admin_sends_housePriceIndex,
      on: on,
      onChanged: _indexSaving || !online ? null : (to) => _setHouseIndex(opened, to),
      children: [
        CardNote(on ? l.admin_housePriceIndex_on : l.admin_housePriceIndex_off),
        const SizedBox(height: SpaceTokens.s2),
        for (final sentence in [
          l.admin_housePriceIndex_whatIsSent(host),
          l.admin_housePriceIndex_public,
          l.admin_housePriceIndex_ip(host),
        ])
          Sentence(sentence),
        CardNote(l.admin_housePriceIndex_whenOff),
        if (on)
          CardNote(
            loaded == null
                ? l.admin_housePriceIndex_notLoaded
                : l.admin_housePriceIndex_loadedAt(_dateTime(context, loaded)),
          ),
        if (error != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: context.errorMessage(error)),
          ),
        if (_indexSavedOn != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(
              success: true,
              text: _indexSavedOn!
                  ? l.admin_housePriceIndex_savedOn
                  : l.admin_housePriceIndex_savedOff,
            ),
          ),
      ],
    );
  }

  Future<void> _setHouseIndex(InstanceSettings opened, bool on) async {
    setState(() {
      _indexSaving = true;
      _indexError = null;
      _indexSavedOn = null;
    });
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings({
        'housePriceIndexEnabled': on,
        'version': opened.version,
      });
      if (!mounted) return;
      setState(() {
        _opened = saved;
        _indexSavedOn = saved.housePriceIndexEnabled ?? false;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() => _indexError = error);
      await ref.read(settingsProvider.notifier).refresh();
      final latest = ref.read(settingsProvider).data;
      if (mounted && latest != null) setState(() => _opened = latest);
    } finally {
      if (mounted) setState(() => _indexSaving = false);
    }
  }

  /// VIN lookup (ADR-0073): that only the VIN is sent, to whom and when, said whether it is on or
  /// off.
  Widget _vinLookup(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final on = opened.vinLookupEnabled ?? false;
    final host = opened.vinLookupSource ?? '';
    final online = canWriteNow(ref);
    final error = _vinError;
    return _FeatureRow(
      name: l.admin_vinLookup_heading,
      hint: l.admin_sends_vinLookup,
      on: on,
      onChanged: _vinSaving || !online ? null : (to) => _setVinLookup(opened, to),
      children: [
        CardNote(on ? l.admin_vinLookup_on : l.admin_vinLookup_off),
        const SizedBox(height: SpaceTokens.s2),
        for (final sentence in [
          l.admin_vinLookup_sent_when(host),
          l.admin_vinLookup_sent_who(host),
          l.admin_vinLookup_sent_only,
          l.admin_vinLookup_sent_ip(host),
        ])
          Sentence(sentence),
        CardNote(l.admin_vinLookup_whenOff),
        if (error != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: context.errorMessage(error)),
          ),
        if (_vinSavedOn != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(
              success: true,
              text: _vinSavedOn! ? l.admin_vinLookup_savedOn : l.admin_vinLookup_savedOff,
            ),
          ),
      ],
    );
  }

  Future<void> _setVinLookup(InstanceSettings opened, bool on) async {
    setState(() {
      _vinSaving = true;
      _vinError = null;
      _vinSavedOn = null;
    });
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings({
        'vinLookupEnabled': on,
        'version': opened.version,
      });
      if (!mounted) return;
      setState(() {
        _opened = saved;
        _vinSavedOn = saved.vinLookupEnabled ?? false;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() => _vinError = error);
      await ref.read(settingsProvider.notifier).refresh();
      final latest = ref.read(settingsProvider).data;
      if (mounted && latest != null) setState(() => _opened = latest);
    } finally {
      if (mounted) setState(() => _vinSaving = false);
    }
  }

  /// Notifications (ADR-0074): what is sent, to whom and who decides; the switch, or without the
  /// instance key how to add one; and the home network switch, with what it widens.
  Widget _notifications(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final on = opened.notificationsEnabled ?? false;
    final lan = opened.notificationsLanHosts;
    final online = canWriteNow(ref);
    final error = _notificationsError;
    final busy = _notificationsSaving || !online;
    final usable = opened.notificationsConfigured || on;
    return _FeatureRow(
      name: l.admin_notifications_heading,
      hint: l.admin_sends_notifications,
      on: on,
      showSwitch: usable,
      onChanged: busy ? null : (to) => _setNotifications(opened, {'notificationsEnabled': to}),
      children: [
        CardNote(on ? l.admin_notifications_on : l.admin_notifications_off),
        const SizedBox(height: SpaceTokens.s2),
        for (final sentence in [
          l.admin_notifications_sent_who,
          l.admin_notifications_sent_where,
          l.admin_notifications_sent_what,
          l.admin_notifications_sent_sealed,
        ])
          Sentence(sentence),
        if (error != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: context.errorMessage(error)),
          ),
        if (_notificationsSaved)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(success: true, text: l.admin_notifications_saved),
          ),
        if (!usable) CardNote(l.admin_notifications_noKey),
        const SizedBox(height: SpaceTokens.s3),
        Text(l.admin_notifications_lanHeading, style: Theme.of(context).textTheme.titleSmall),
        const SizedBox(height: SpaceTokens.s1),
        Sentence(l.admin_notifications_lanHelp),
        if (lan.isEmpty) CardNote(l.admin_notifications_lanNone),
        for (final host in lan)
          ListTile(
            contentPadding: EdgeInsetsDirectional.zero,
            title: Text(host, textDirection: TextDirection.ltr),
            trailing: IconButton(
              tooltip: l.admin_notifications_lanRemove(host),
              icon: const Icon(Icons.close),
              onPressed: busy
                  ? null
                  : () => _setNotifications(opened, {
                      'notificationsLanHosts': [
                        for (final entry in lan)
                          if (entry != host) entry,
                      ],
                    }),
            ),
          ),
        if (lan.length < 10) ...[
          const SizedBox(height: SpaceTokens.s2),
          TextField(
            controller: _lanEntry,
            enabled: !busy,
            autocorrect: false,
            enableSuggestions: false,
            keyboardType: TextInputType.url,
            inputFormatters: [LengthLimitingTextInputFormatter(260)],
            decoration: InputDecoration(
              labelText: l.admin_notifications_lanEntry,
              helperText: '${l.admin_notifications_lanFormat}\n${l.admin_notifications_lanDns}',
              helperMaxLines: 5,
            ),
          ),
          const SizedBox(height: SpaceTokens.s2),
          Align(
            alignment: AlignmentDirectional.centerStart,
            child: OutlinedButton(
              onPressed: busy
                  ? null
                  : () {
                      final typed = _lanEntry.text.trim();
                      if (typed.isEmpty) return;
                      _lanEntry.clear();
                      unawaited(
                        _setNotifications(opened, {
                          'notificationsLanHosts': [...lan, typed],
                        }),
                      );
                    },
              child: Text(l.admin_notifications_lanAdd),
            ),
          ),
        ],
        const SizedBox(height: SpaceTokens.s2),
        CardNote(l.admin_notifications_lanNever),
      ],
    );
  }

  Future<void> _setNotifications(InstanceSettings opened, Map<String, Object> change) async {
    setState(() {
      _notificationsSaving = true;
      _notificationsError = null;
      _notificationsSaved = false;
    });
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings({
        ...change,
        'version': opened.version,
      });
      if (!mounted) return;
      setState(() {
        _opened = saved;
        _notificationsSaved = true;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() => _notificationsError = error);
      await ref.read(settingsProvider.notifier).refresh();
      final latest = ref.read(settingsProvider).data;
      if (mounted && latest != null) setState(() => _opened = latest);
    } finally {
      if (mounted) setState(() => _notificationsSaving = false);
    }
  }

  /// Bank connections (ADR-0077): who links a bank, what the server then asks and of whom, and
  /// that off keeps what is stored, in the shape of the other switches. Without a usable
  /// key it says why in one line and offers no switch.
  Widget _bankConnections(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final on = opened.bankConnectionsEnabled ?? false;
    final online = canWriteNow(ref);
    final error = _bankError;
    final usable = opened.bankConnectionsConfigured || on;
    return _FeatureRow(
      name: l.admin_bankConnections_heading,
      hint: l.admin_sends_bankConnections,
      on: on,
      showSwitch: usable,
      onChanged: _bankSaving || !online ? null : (to) => _setBankConnections(opened, to),
      children: [
        CardNote(on ? l.admin_bankConnections_on : l.admin_bankConnections_off),
        const SizedBox(height: SpaceTokens.s2),
        for (final sentence in [
          l.admin_bankConnections_what_who,
          l.admin_bankConnections_what_asks,
          l.admin_bankConnections_what_readOnly,
        ])
          Sentence(sentence),
        const SizedBox(height: SpaceTokens.s2),
        CardNote(l.admin_bankConnections_whenOff),
        for (final code in opened.bankConnectionsWarnings)
          if (switch (code) {
                'STORED_UNREADABLE' => l.bank_keyWarning_STORED_UNREADABLE,
                'FILE_UNUSED' => l.bank_keyWarning_FILE_UNUSED,
                _ => null,
              }
              case final warning?)
            Padding(
              padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
              child: Sentence(
                warning,
                style: Theme.of(context).textTheme.bodySmall
                    ?.copyWith(color: context.colors.warning),
              ),
            ),
        if (error != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: context.errorMessage(error)),
          ),
        if (_bankSavedOn != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(
              success: true,
              text: _bankSavedOn!
                  ? l.admin_bankConnections_savedOn
                  : l.admin_bankConnections_savedOff,
            ),
          ),
        if (!usable) CardNote(l.admin_bankConnections_noKey),
      ],
    );
  }

  Future<void> _setBankConnections(InstanceSettings opened, bool on) async {
    setState(() {
      _bankSaving = true;
      _bankError = null;
      _bankSavedOn = null;
    });
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings({
        'bankConnectionsEnabled': on,
        'version': opened.version,
      });
      if (!mounted) return;
      setState(() {
        _opened = saved;
        _bankSavedOn = saved.bankConnectionsEnabled ?? false;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() => _bankError = error);
      await ref.read(settingsProvider.notifier).refresh();
      final latest = ref.read(settingsProvider).data;
      if (mounted && latest != null) setState(() => _opened = latest);
    } finally {
      if (mounted) setState(() => _bankSaving = false);
    }
  }

  /// Calendar links (ADR-0075): what a link lets anyone who holds it read, and that off ends every
  /// link. Nothing is sent by the server either way; calendar apps fetch from it.
  Widget _calendarFeeds(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final on = opened.calendarFeedsEnabled ?? false;
    final online = canWriteNow(ref);
    final error = _calendarError;
    return _FeatureRow(
      name: l.admin_calendarFeeds_heading,
      hint: l.admin_sends_calendarFeeds,
      on: on,
      onChanged: _calendarSaving || !online ? null : (to) => _setCalendarFeeds(opened, to),
      children: [
        CardNote(on ? l.admin_calendarFeeds_on : l.admin_calendarFeeds_off),
        const SizedBox(height: SpaceTokens.s2),
        for (final sentence in [
          l.admin_calendarFeeds_what_link,
          l.admin_calendarFeeds_what_anyone,
          l.admin_calendarFeeds_what_content,
          l.admin_calendarFeeds_what_off,
        ])
          Sentence(sentence),
        if (error != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(icon: Icons.error_outline, text: context.errorMessage(error)),
          ),
        if (_calendarSavedOn != null)
          Padding(
            padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s2),
            child: NoticeBanner(
              success: true,
              text: _calendarSavedOn!
                  ? l.admin_calendarFeeds_savedOn
                  : l.admin_calendarFeeds_savedOff,
            ),
          ),
      ],
    );
  }

  Future<void> _setCalendarFeeds(InstanceSettings opened, bool on) async {
    setState(() {
      _calendarSaving = true;
      _calendarError = null;
      _calendarSavedOn = null;
    });
    try {
      final saved = await ref.read(adminWriterProvider).saveSettings({
        'calendarFeedsEnabled': on,
        'version': opened.version,
      });
      if (!mounted) return;
      setState(() {
        _opened = saved;
        _calendarSavedOn = saved.calendarFeedsEnabled ?? false;
      });
    } on AppError catch (error) {
      if (!mounted) return;
      setState(() => _calendarError = error);
      await ref.read(settingsProvider.notifier).refresh();
      final latest = ref.read(settingsProvider).data;
      if (mounted && latest != null) setState(() => _opened = latest);
    } finally {
      if (mounted) setState(() => _calendarSaving = false);
    }
  }

  Widget _signingIn(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    final online = canWriteNow(ref);
    final error = _error;
    final notice = _notice;
    final conflict = _conflict;
    final turningOidcOff = opened.oidcEnabled && !_oidcEnabled;
    final turningPasswordOff = opened.passwordLoginEnabled && !_passwordLoginEnabled;
    final openingRegistration = !opened.registrationOpen && _registrationOpen;
    final proven = opened.oidcOwnerLoginAt;
    const gap = SizedBox(height: SpaceTokens.s3);

    Widget group(String legend, List<Widget> children) => Padding(
      padding: const EdgeInsetsDirectional.only(top: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Semantics(header: true, child: Text(legend, style: text.titleSmall)),
          const SizedBox(height: SpaceTokens.s1),
          ...children,
        ],
      ),
    );

    return SettingsCard(
      title: l.admin_signingInHeading,
      children: [
        if (notice != null) ...[NoticeBanner(text: notice, success: true), gap],
        if (conflict != null) ...[_ConflictNotice(changed: conflict, l: l), gap],
        if (conflict != null)
          Wrap(
            spacing: SpaceTokens.s2,
            runSpacing: SpaceTokens.s2,
            children: [
              OutlinedButton(onPressed: _takeLatest, child: Text(l.admin_useLatest)),
              OutlinedButton(
                onPressed: online ? () => unawaited(_keepMine()) : null,
                child: Text(l.admin_keepMine),
              ),
            ],
          ),
        if (error != null) ...[NoticeBanner(text: writeErrorText(context, ref, error)), gap],
        Form(
          key: _form,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SettingsRow(
                    label: l.admin_registrationLegend,
                    hint: l.admin_registrationHint,
                    below: Semantics(
                      label: l.admin_registrationLegend,
                      child: SegmentedButton<bool>(
                        segments: [
                          ButtonSegment(value: false, label: Text(l.admin_registrationClosed)),
                          ButtonSegment(value: true, label: Text(l.admin_registrationOpen)),
                        ],
                        selected: {_registrationOpen},
                        showSelectedIcon: false,
                        onSelectionChanged: (chosen) =>
                            setState(() => _registrationOpen = chosen.first),
                      ),
                    ),
                  ),
                  // In the flow and at full size, never a tooltip: this is the one setting here
                  // that can let a stranger in, and the words are the control.
                  NoticeBanner(
                    text: openingRegistration
                        ? '${l.admin_registrationConsequence}\n\n${l.admin_registrationOpening}'
                        : l.admin_registrationConsequence,
                    icon: Icons.warning_amber_outlined,
                  ),
                ],
              ),
              group(l.admin_passwordLegend, [
                if (opened.offerPasswordSwitch) ...[
                  SwitchListTile(
                    contentPadding: EdgeInsetsDirectional.zero,
                    title: Text(l.admin_passwordSwitch),
                    value: _passwordLoginEnabled,
                    onChanged: (on) => setState(() => _passwordLoginEnabled = on),
                  ),
                  Hint(l.admin_passwordHint),
                  if (turningPasswordOff) ...[gap, _RecoveryNotice(l: l)],
                ] else ...[
                  Text(l.admin_passwordOn, style: text.bodyMedium),
                  gap,
                  NoticeBanner(
                    text: '${l.admin_passwordLockedTitle}\n${l.admin_passwordLockedRule}',
                    icon: Icons.lock_outline,
                  ),
                ],
              ]),
              group(l.admin_oidcLegend, [
                Hint(l.admin_oidcLede),
                SwitchListTile(
                  contentPadding: EdgeInsetsDirectional.zero,
                  title: Text(l.admin_oidcSwitch),
                  value: _oidcEnabled,
                  onChanged: (on) => setState(() => _oidcEnabled = on),
                ),
                if (turningOidcOff) NoticeBanner(text: l.admin_oidcOffWarning),
                if (opened.oidcEnabled && !turningOidcOff)
                  Hint(
                    proven == null
                        ? l.admin_oidcNotProven
                        : l.admin_oidcProven(_dateTime(context, proven)),
                  ),
                if (_oidcEnabled) ..._providerFields(context, opened),
              ]),
              gap,
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: FilledButton(
                  onPressed: _saving || conflict != null || !online
                      ? null
                      : () => unawaited(_submit()),
                  child: Text(_saving ? l.common_saving : l.common_save),
                ),
              ),
              const OfflineNote(),
            ],
          ),
        ),
      ],
    );
  }

  List<Widget> _providerFields(BuildContext context, InstanceSettings opened) {
    final l = context.l10n;
    final text = Theme.of(context).textTheme;
    const gap = SizedBox(height: SpaceTokens.s3);
    return [
      gap,
      TextFormField(
        controller: _issuer,
        keyboardType: TextInputType.url,
        autocorrect: false,
        enableSuggestions: false,
        maxLength: AdminLimits.issuer,
        buildCounter: nearLimitCounter,
        decoration: InputDecoration(
          labelText: l.admin_oidcIssuer,
          helperText: l.admin_oidcIssuerHint,
          helperMaxLines: 12,
        ),
        validator: (value) {
          final typed = value ?? '';
          if (typed.trim().isEmpty) return l.validation_required;
          return isIssuerUrl(typed) ? null : l.validation_issuerUrl;
        },
        onChanged: (_) => setState(() {}),
      ),
      gap,
      TextFormField(
        controller: _clientId,
        autocorrect: false,
        enableSuggestions: false,
        maxLength: AdminLimits.clientId,
        buildCounter: nearLimitCounter,
        decoration: InputDecoration(
          labelText: l.admin_oidcClientId,
          helperText: l.admin_oidcClientIdHint,
          helperMaxLines: 12,
        ),
        validator: (value) => (value ?? '').trim().isEmpty ? l.validation_required : null,
        onChanged: (_) => setState(() {}),
      ),
      gap,
      // Empty on every load and every save, and bound to nothing but its controller: there is no
      // stored value to show. Obscured, never suggested, never autofilled.
      TextFormField(
        controller: _secret,
        obscureText: true,
        autocorrect: false,
        enableSuggestions: false,
        // No keyboardType: obscureText picks the password variation. visiblePassword would tell
        // an Android keyboard the text is shown in clear (security audit, phase 2, L3).
        maxLength: AdminLimits.secret,
        // No character counter: on a secret it would say how long the typed one is.
        decoration: InputDecoration(labelText: l.admin_oidcSecret, counterText: ''),
        validator: (value) => !opened.oidcClientSecretSet && (value ?? '').trim().isEmpty
            ? l.validation_required
            : null,
        onChanged: (_) => setState(() {}),
      ),
      // Said in words, never as dots standing in for a value this screen does not have.
      Text(
        opened.oidcClientSecretSet ? l.admin_secretSet : l.admin_secretNotSet,
        style: text.bodyMedium,
      ),
      Hint(l.admin_oidcSecretHint),
      gap,
      SwitchListTile(
        contentPadding: EdgeInsetsDirectional.zero,
        title: Text(l.admin_oidcProvisioning),
        value: _provisioning,
        onChanged: (on) => setState(() => _provisioning = on),
      ),
      Hint(l.admin_oidcProvisioningHint),
    ];
  }
}

String _dateTime(BuildContext context, DateTime at) =>
    DateFormat.yMMMd(context.localeName).add_jm().format(at.toLocal());

/// Version, when setup finished, who the administrator is, how many accounts exist. A count of
/// people — nothing on this screen is a figure of anybody's money (ADR-0026).
class _InstanceFacts extends StatelessWidget {
  const _InstanceFacts({required this.info, this.below = const []});

  final InstanceInfo info;

  /// What else is about this instance and has its own save: the time zone.
  final List<Widget> below;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final setup = info.setupCompletedAt;
    Widget fact(String label, String value, [String? sub]) => Padding(
      padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: text.labelMedium?.copyWith(color: c.ink2)),
          Text(value, style: text.bodyLarge),
          if (sub != null) Text(sub, style: text.bodySmall?.copyWith(color: c.ink2)),
        ],
      ),
    );
    return SettingsCard(
      title: l.admin_instanceHeading,
      children: [
        fact(
          l.admin_setupLabel,
          setup == null ? l.admin_setupUnrecorded : _dateTime(context, setup),
        ),
        fact(l.admin_administratorLabel, info.administratorName, info.administratorEmail),
        fact(
          l.admin_accountCountLabel,
          NumberFormat.decimalPattern(context.localeName).format(info.accountCount),
        ),
        ...below,
      ],
    );
  }
}

/// Said before it happens, naming the command: a recovery path nobody can find at 11pm is not a
/// recovery path.
///
/// The command has a line of its own that **never wraps** — it scrolls sideways instead, at any
/// text size — because it has hyphens in it, and a reader cannot tell a hyphen in the filename
/// from one a line break added. It is the one string on the screen that has to be unambiguous.
class _RecoveryNotice extends StatefulWidget {
  const _RecoveryNotice({required this.l});

  final AppLocalizations l;

  @override
  State<_RecoveryNotice> createState() => _RecoveryNoticeState();
}

class _RecoveryNoticeState extends State<_RecoveryNotice> {
  final _scroll = ScrollController();

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l = widget.l;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        NoticeBanner(text: l.admin_passwordOffRecovery, icon: Icons.warning_amber_outlined),
        const SizedBox(height: SpaceTokens.s2),
        Container(
          padding: const EdgeInsetsDirectional.fromSTEB(
            SpaceTokens.s3,
            SpaceTokens.s3,
            SpaceTokens.s3,
            SpaceTokens.s2,
          ),
          decoration: BoxDecoration(
            color: c.surface,
            borderRadius: BorderRadius.circular(RadiusTokens.sm),
            border: Border.all(color: c.line),
          ),
          // A visible scrollbar whenever the line is wider than the box, so a cut-off command at
          // large text sizes says that it continues.
          child: Scrollbar(
            controller: _scroll,
            thumbVisibility: true,
            child: SingleChildScrollView(
              controller: _scroll,
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsetsDirectional.only(bottom: SpaceTokens.s3),
              child: SelectableText(
                l.admin_passwordOffRecoveryCommand,
                textDirection: TextDirection.ltr,
                maxLines: 1,
                style: text.bodyMedium?.copyWith(fontWeight: FontWeight.w700),
              ),
            ),
          ),
        ),
        Hint(l.admin_passwordOffRecoveryAfter),
      ],
    );
  }
}

/// "Somebody else saved first": what moved, by name only, and nothing saved.
class _ConflictNotice extends StatelessWidget {
  const _ConflictNotice({required this.changed, required this.l});

  final List<SettingsField> changed;
  final AppLocalizations l;

  String _label(SettingsField field) => switch (field) {
    SettingsField.registrationOpen => l.admin_field_registrationOpen,
    SettingsField.passwordLoginEnabled => l.admin_field_passwordLoginEnabled,
    SettingsField.oidcEnabled => l.admin_field_oidcEnabled,
    SettingsField.oidcIssuerUri => l.admin_field_oidcIssuerUri,
    SettingsField.oidcClientId => l.admin_field_oidcClientId,
    SettingsField.oidcClientSecret => l.admin_field_oidcClientSecret,
    SettingsField.oidcProvisioningEnabled => l.admin_field_oidcProvisioningEnabled,
  };

  @override
  Widget build(BuildContext context) {
    final lines = [
      l.admin_conflictTitle,
      l.admin_conflictMessage,
      if (changed.isEmpty)
        l.admin_conflictNothingVisible
      else ...[
        l.admin_conflictChanged,
        for (final field in changed) '•  ${_label(field)}',
      ],
    ];
    return NoticeBanner(text: lines.join('\n'), icon: Icons.sync_problem_outlined);
  }
}

/// People on this server: name, email and when they joined, with an *Instance admin* chip and the
/// account's status. Read-only: suspending or removing an account is out of scope
/// (admin-console.md). No household (an instance holds one, ADR-0026) and no "last seen" (the API
/// has no such field).
class _Accounts extends StatelessWidget {
  const _Accounts({required this.accounts, required this.myUserId});

  final List<AdminAccount> accounts;
  final String myUserId;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final dates = DateFormat.yMMMd(context.localeName);
    return SettingsCard(
      title: l.admin_accountsHeading,
      children: [
        if (accounts.isEmpty) Text(l.admin_accountsEmpty, style: text.bodyMedium),
        for (final (index, account) in accounts.indexed) ...[
          if (index > 0) Divider(height: 1, color: c.line),
          Padding(
            padding: const EdgeInsetsDirectional.symmetric(vertical: SpaceTokens.s3),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  account.id == myUserId
                      ? '${account.displayName} ${l.members_you}'
                      : account.displayName,
                  style: text.titleMedium,
                ),
                Text(account.email, style: text.bodySmall?.copyWith(color: c.ink3)),
                Text(
                  '${l.admin_column_joined} ${dates.format(account.createdAt.toLocal())}',
                  style: text.bodySmall?.copyWith(color: c.ink3),
                ),
                const SizedBox(height: SpaceTokens.s2),
                Wrap(
                  spacing: SpaceTokens.s2,
                  runSpacing: SpaceTokens.s1,
                  children: [
                    if (account.instanceAdmin)
                      StatusChip(
                        tone: ChipTone.brand,
                        icon: BoIcons.shield,
                        label: l.admin_administratorTag,
                      ),
                    accountStatusChip(l, account.status),
                  ],
                ),
              ],
            ),
          ),
        ],
        const SizedBox(height: SpaceTokens.s2),
        Hint(l.admin_accountsFooter),
      ],
    );
  }
}

/// An account's status in words and tone: *Active* with a check, *Disabled* with a warning.
StatusChip accountStatusChip(AppLocalizations l, String status) => switch (status) {
  'ACTIVE' => StatusChip(tone: ChipTone.positive, label: l.admin_status_ACTIVE),
  'DISABLED' => StatusChip(tone: ChipTone.negative, label: l.admin_status_DISABLED),
  _ => StatusChip(tone: ChipTone.info, label: l.admin_status_unknown),
};

/// How many optional features are on, for the folded heading's *"Optional features (3 on)"*. A
/// switch an older server does not send is not on: the card draws no row for it either.
int optionalFeaturesOn(InstanceSettings o) => [
  o.bankConnectionsEnabled,
  o.metalPricesEnabled,
  o.securityPricesEnabled,
  o.housePriceIndexEnabled,
  o.vinLookupEnabled,
  o.notificationsEnabled,
  o.calendarFeedsEnabled,
].where((on) => on ?? false).length;

/// Optional features' heading, which is also the button that folds them: the name, how many are
/// on, and a chevron that turns. A screen reader hears a heading and a button, and whether it is
/// open.
class FeaturesHeading extends StatelessWidget {
  const FeaturesHeading({required this.on, required this.open, required this.onToggle, super.key});

  final int on;
  final bool open;
  final VoidCallback onToggle;

  @override
  Widget build(BuildContext context) {
    final l = context.l10n;
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    final count = on == 0 ? l.admin_features_allOff : l.admin_features_onCount('$on');
    final disableAnimations = MediaQuery.maybeDisableAnimationsOf(context) ?? false;
    return Semantics(
      header: true,
      button: true,
      expanded: open,
      label: '${l.admin_features_heading} $count',
      excludeSemantics: true,
      onTap: onToggle,
      child: InkWell(
        onTap: onToggle,
        borderRadius: BorderRadius.circular(RadiusTokens.sm),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 48),
          child: Row(
            children: [
              Expanded(
                child: Text.rich(
                  TextSpan(
                    children: [
                      TextSpan(text: l.admin_features_heading, style: text.titleLarge),
                      const TextSpan(text: ' '),
                      TextSpan(
                        text: count,
                        style: text.bodyMedium?.copyWith(color: c.ink2),
                      ),
                    ],
                  ),
                ),
              ),
              const SizedBox(width: SpaceTokens.s2),
              AnimatedRotation(
                turns: open ? 0.5 : 0,
                duration: disableAnimations ? Duration.zero : MotionTokens.base,
                child: BoIcon(BoIcons.chevD, color: c.ink3),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// A feature's row in Optional features: its name, one line of what it sends, the switch, and
/// under them the disclosure it always carried, saved notices and errors included.
class _FeatureRow extends StatelessWidget {
  const _FeatureRow({
    required this.name,
    required this.hint,
    required this.on,
    required this.onChanged,
    required this.children,
    this.showSwitch = true,
  });

  final String name;
  final String hint;
  final bool on;

  /// Null while saving or offline: the switch shows the state and cannot be moved.
  final ValueChanged<bool>? onChanged;

  /// False where the feature cannot be turned on yet (no key): the disclosure says how instead.
  final bool showSwitch;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      Divider(height: 1, color: context.colors.line),
      SettingsRow(
        label: name,
        hint: hint,
        control: showSwitch
            ? Semantics(
                label: name,
                child: Switch(value: on, onChanged: onChanged),
              )
            : null,
      ),
      ...children,
      const SizedBox(height: SpaceTokens.s3),
    ],
  );
}

/// Health, Last backup and Version, side by side where there is room and stacked on a phone.
class _StatusTiles extends ConsumerWidget {
  const _StatusTiles({required this.health, required this.version});

  final Snapshot<SystemHealth> health;
  final String version;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final l = context.l10n;
    final c = context.colors;
    final data = health.data;
    final now = ref.watch(clockProvider)();
    final Widget healthTile;
    final Widget backupTile;
    if (data == null) {
      final line = health.loading ? l.admin_tile_checking : l.admin_tile_unknown;
      healthTile = _Tile(label: l.admin_tile_health, value: line);
      backupTile = _Tile(label: l.admin_tile_backup, value: line);
    } else {
      final count = data.warnings.length;
      healthTile = count == 0
          ? _Tile(
              label: l.admin_tile_health,
              value: l.admin_tile_healthy,
              icon: BoIcons.check,
              color: c.positive,
            )
          : _Tile(
              label: l.admin_tile_health,
              value: count == 1 ? l.admin_tile_lookAt_one : l.admin_tile_lookAt_many('$count'),
              icon: BoIcons.alert,
              color: c.warning,
            );
      final finished = data.backup.finishedAt;
      backupTile = finished == null
          ? _Tile(
              label: l.admin_tile_backup,
              value: l.admin_tile_noBackup,
              icon: BoIcons.alert,
              color: c.negative,
            )
          : _Tile(label: l.admin_tile_backup, value: backupWhen(context, finished, now));
    }
    final tiles = [
      // The health tile opens System health, where every warning is said in full.
      _Tappable(
        label: l.admin_health_open,
        onTap: () => context.go('/more/admin/health'),
        child: healthTile,
      ),
      backupTile,
      _Tile(label: l.admin_versionLabel, value: version),
    ];
    return Padding(
      padding: const EdgeInsetsDirectional.symmetric(
        horizontal: SpaceTokens.s4,
        vertical: SpaceTokens.s2,
      ),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final wide =
              constraints.maxWidth >= 600 && MediaQuery.textScalerOf(context).scale(10) <= 15;
          return wide
              ? IntrinsicHeight(
                  child: Row(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    spacing: SpaceTokens.s3,
                    children: [for (final tile in tiles) Expanded(child: tile)],
                  ),
                )
              : Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  spacing: SpaceTokens.s3,
                  children: tiles,
                );
        },
      ),
    );
  }
}

/// "Today, 3:00 AM", or the date and time of an older backup, in the viewer's own time.
String backupWhen(BuildContext context, DateTime finished, DateTime now) {
  final at = finished.toLocal();
  final local = now.toLocal();
  final time = DateFormat.jm(context.localeName).format(at);
  final today = at.year == local.year && at.month == local.month && at.day == local.day;
  return today
      ? context.l10n.admin_tiles_today(time)
      : DateFormat.yMMMd(context.localeName).add_jm().format(at);
}

class _Tappable extends StatelessWidget {
  const _Tappable({required this.label, required this.onTap, required this.child});

  final String label;
  final VoidCallback onTap;
  final Widget child;

  @override
  Widget build(BuildContext context) => Semantics(
    button: true,
    label: label,
    child: Material(
      type: MaterialType.transparency,
      child: InkWell(
        borderRadius: BorderRadius.circular(RadiusTokens.md),
        onTap: onTap,
        child: child,
      ),
    ),
  );
}

class _Tile extends StatelessWidget {
  const _Tile({required this.label, required this.value, this.icon, this.color});

  final String label;
  final String value;
  final BoIcons? icon;
  final Color? color;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final text = Theme.of(context).textTheme;
    return Container(
      constraints: const BoxConstraints(minHeight: SizeTokens.touchLg),
      padding: const EdgeInsetsDirectional.all(SpaceTokens.s4),
      decoration: BoxDecoration(
        color: c.surface,
        borderRadius: BorderRadius.circular(RadiusTokens.md),
        border: Border.all(color: cardRing(context)),
        boxShadow: cardShadow(context),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: text.labelMedium?.copyWith(color: c.ink3)),
          const SizedBox(height: SpaceTokens.s1),
          Row(
            children: [
              if (icon case final shown?) ...[
                BoIcon(shown, size: 18, color: color),
                const SizedBox(width: SpaceTokens.s2),
              ],
              Flexible(
                child: Text(value, style: text.titleMedium?.copyWith(color: color ?? c.ink)),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
