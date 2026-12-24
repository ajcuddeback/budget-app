import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:budget_owl/features/admin/domain/admin.dart';
import 'package:budget_owl/features/admin/domain/system_health.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The administrator-only routes (`AdminController`), each refused by the server with
/// `403 not-instance-admin` for anybody but the one administrator — a household `OWNER` exactly
/// like a `VIEWER` (ADR-0029). Hiding the screen is a courtesy; that refusal is the control.
///
/// Nothing here is scoped by a household: this is the instance, not its money. The reads go
/// through the encrypted cache like every other, so the console can be read offline with its
/// stale label. What they hold is no financial figure and no secret: the API never returns the
/// OIDC client secret to anybody.
final class InstanceResource extends CachedResource<InstanceInfo> {
  @override
  String get path => '/api/admin/instance';

  @override
  InstanceInfo decode(JsonMap json) => InstanceInfo.fromJson(json);
}

class SettingsResource extends CachedResource<InstanceSettings> {
  @override
  String get path => '/api/admin/settings';

  @override
  InstanceSettings decode(JsonMap json) => InstanceSettings.fromJson(json);
}

/// `GET /api/admin/users`: `{content, total}`, the whole list (admin-console.md, Known gaps).
final class AdminAccountsResource extends CachedResource<List<AdminAccount>> {
  @override
  String get path => '/api/admin/users';

  @override
  List<AdminAccount> decode(JsonMap json) => [
    for (final account in json.objects('content')) AdminAccount.fromJson(account),
  ];
}

/// `GET /api/admin/time-zones`: `{content}`, the names `timeZone` accepts — the web's list too.
/// Read only when the picker opens.
final class TimeZonesResource extends CachedResource<List<String>> {
  @override
  String get path => '/api/admin/time-zones';

  @override
  List<String> decode(JsonMap json) => json.strings('content');
}

final timeZonesProvider = NotifierProvider.autoDispose<TimeZonesResource, Snapshot<List<String>>>(
  TimeZonesResource.new,
);

/// The IANA name of this device's time zone, or null where the device cannot say. It asks the
/// platform for a name and sends nothing anywhere: no permission, no location. Our own channel
/// (MainActivity.kt, AppDelegate.swift) rather than a plugin: a plugin brought ~160 build-time
/// components onto the build that holds the signing key, for one line of native code.
final deviceTimeZoneProvider = Provider<Future<String?> Function()>(
  (ref) => () async {
    try {
      return await const MethodChannel('app.budgetowl/time').invokeMethod<String>('zone');
    } on Object {
      return null;
    }
  },
);

/// `GET /api/admin/health`: System health (ADR-0070). Read-only and takes no parameters. Read only
/// when its screen opens: it sizes the database and counts rows, which opening Admin should not
/// cost. Through the encrypted cache like the rest of the console; it holds storage figures, never
/// money and never anything that names the machine.
final class SystemHealthResource extends CachedResource<SystemHealth> {
  @override
  String get path => '/api/admin/health';

  @override
  SystemHealth decode(JsonMap json) => SystemHealth.fromJson(json);
}

final systemHealthProvider =
    NotifierProvider.autoDispose<SystemHealthResource, Snapshot<SystemHealth>>(
      SystemHealthResource.new,
    );

final instanceProvider = NotifierProvider.autoDispose<InstanceResource, Snapshot<InstanceInfo>>(
  InstanceResource.new,
);

final settingsProvider = NotifierProvider.autoDispose<SettingsResource, Snapshot<InstanceSettings>>(
  SettingsResource.new,
);

final adminAccountsProvider =
    NotifierProvider.autoDispose<AdminAccountsResource, Snapshot<List<AdminAccount>>>(
      AdminAccountsResource.new,
    );

/// The console's one write, `PATCH /api/admin/settings`, sent only when the last request reached
/// the server and never queued.
///
/// **The client secret goes out in the body and never comes back** — never in a path, a query or
/// a `GET`. Neither the body nor the response is cached or logged: `ApiClient.write` caches
/// nothing, and its debug line is a method, a path and a status.
final class AdminWriter {
  AdminWriter(this._ref);

  final Ref _ref;

  /// Sends [patch] and returns the settings as the server saved them — the copy the form is filled
  /// from and the next change is diffed against, whatever the re-reads below manage.
  ///
  /// The console then re-reads its settings and the instance block (opening registration is the
  /// one setting that lets the account count move on its own), as the web does. No household data
  /// changed, so nothing else is re-read.
  Future<InstanceSettings> saveSettings(Map<String, Object?> patch) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    final body = await api.write('PATCH', '/api/admin/settings', body: patch);
    final InstanceSettings saved;
    try {
      if (body == null) throw const UnexpectedJson('no body');
      saved = InstanceSettings.fromJson(body);
    } on UnexpectedJson {
      throw const AppError.unexpected();
    }
    await Future.wait([
      _ref.read(settingsProvider.notifier).refresh(),
      _ref.read(instanceProvider.notifier).refresh(),
    ]);
    return saved;
  }
}

final adminWriterProvider = Provider<AdminWriter>(AdminWriter.new);
