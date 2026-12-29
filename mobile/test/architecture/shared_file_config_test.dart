import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

/// The native half of "share a statement to Nightjar Budget" (#119), read from the files a build
/// uses: there is no Kotlin or Swift test harness here, so what the native code promises is pinned
/// by reading it, as platform_config_test.dart does for the rest.
void main() {
  const types = [
    'text/csv',
    'text/comma-separated-values',
    'text/x-csv',
    'application/csv',
    'application/x-csv',
    'application/ofx',
    'application/x-ofx',
    'application/vnd.intu.qfx',
    'application/x-qfx',
    'application/qif',
    'application/x-qif',
    'text/x-qif',
  ];
  const kotlin = 'android/app/src/main/kotlin/app/budgetowl/budget_owl';

  String code(String path) =>
      File(path)
          .readAsStringSync()
          .replaceAll(RegExp(r'/\*.*?\*/', dotAll: true), '')
          .replaceAll(RegExp('//.*'), '');

  group('Android', () {
    final manifest = File('android/app/src/main/AndroidManifest.xml').readAsStringSync();
    final filters = RegExp(
      '<intent-filter>(.*?)</intent-filter>',
      dotAll: true,
    ).allMatches(manifest).map((m) => m.group(1)!).toList();

    String filterFor(String action) =>
        filters.singleWhere((f) => f.contains('android.intent.action.$action'));

    test('SEND and VIEW offer the app for statement types only', () {
      for (final action in ['SEND', 'VIEW']) {
        final filter = filterFor(action);
        expect(filter, contains('android.intent.category.DEFAULT'));
        final declared = RegExp('android:mimeType="([^"]+)"')
            .allMatches(filter)
            .map((m) => m.group(1))
            .toList();
        expect(declared, types, reason: action);
      }
      expect(filterFor('VIEW'), contains('<data android:scheme="content"/>'));
      for (final filter in [filterFor('SEND'), filterFor('VIEW')]) {
        for (final broad in ['text/plain', '*/*', 'application/octet-stream']) {
          expect(filter, isNot(contains(broad)));
        }
      }
    });

    test(
      'MainActivity is singleTask (no second instance in the sharing app) with its launcher',
      () {
        expect(manifest, contains('android:launchMode="singleTask"'));
        expect(manifest, contains('android:taskAffinity=""'));
        expect(manifest, contains('android.intent.action.MAIN'));
      },
    );

    test('the native side takes only content:// not our own, capped at 5 MiB + 1, in memory', () {
      final shared = code('$kotlin/SharedFile.kt');
      expect(shared, contains('ContentResolver.SCHEME_CONTENT.equals(uri.scheme'));
      expect(shared, contains('context.packageName'));
      // The own-authority control has three layers; none is a bare string match.
      expect(shared, contains("'@' in authority"));
      expect(shared, contains("'@' in encoded"));
      expect(shared, contains('packageManager.resolveContentProvider(authority, 0)'));
      expect(
        shared,
        contains('provider.packageName.equals(context.packageName, ignoreCase = true)'),
      );
      expect(shared, contains('provider.applicationInfo?.uid == Process.myUid()'));
      expect(shared, contains('resolver.openFileDescriptor(uri, "r")'));
      expect(shared, contains('Os.fstat(it.fileDescriptor).st_uid == Process.myUid()'));
      expect(shared, isNot(contains('openInputStream')), reason: 'read from the checked fd only');
      expect(shared, contains('const val MAX_BYTES = 5L * 1024 * 1024'));
      expect(shared, contains('MAX_BYTES + 1 - total'));
      expect(shared, contains('if (total > MAX_BYTES) return@let null'));
      expect(shared, contains('OpenableColumns.DISPLAY_NAME'));
      expect(shared, contains('Character.FORMAT'));
      for (final type in types) {
        expect(shared, contains('"$type"'), reason: 'allowed in code as in the manifest');
      }
      for (final write in [
        'FileOutputStream',
        'openFileOutput',
        'cacheDir',
        'filesDir',
        'createTempFile',
        'FileWriter',
        'writeBytes',
      ]) {
        expect(shared, isNot(contains(write)), reason: 'the bytes are never written to storage');
      }
      expect(shared, isNot(contains('SCHEME_FILE')));
    });

    test('MainActivity handles the new intent, and a replayed one is not offered twice', () {
      final activity = code('$kotlin/MainActivity.kt');
      expect(activity, contains('override fun onNewIntent(intent: Intent)'));
      expect(activity, contains('FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY'));
      expect(activity, contains('savedInstanceState == null'));
      expect(activity, contains('SharedFile.readAsync('));
      expect(activity, contains('newSingleThreadExecutor()'));
      expect(activity, contains('SHARED_FILE_CHANNEL = "app.budgetowl/shared_file"'));
    });
  });

  group('a read is bounded and always answers once', () {
    final shared = code('$kotlin/SharedFile.kt');

    test('30 s timeout closes the descriptor; one answer, on the main thread', () {
      expect(shared, contains('const val TIMEOUT_MS = 30_000L'));
      expect(shared, contains('main.postDelayed(timeout, TIMEOUT_MS)'));
      expect(shared, contains('open.get()?.close()'));
      expect(shared, contains('done.compareAndSet(false, true)'));
      expect(shared, contains('main.post { deliver(answer) }'));
      expect(
        shared,
        contains('} catch (t: Throwable) {\n                        failure("unreadable")'),
      );
    });

    test('crafted extras are "not a share", not a crash', () {
      expect(shared, contains('} catch (e: RuntimeException) {\n            null'));
    });
  });

  group('no OS deep links', () {
    test('neither platform lets Flutter route a shared file URL', () {
      expect(
        File('android/app/src/main/AndroidManifest.xml').readAsStringSync(),
        matches(RegExp(r'android:name="flutter_deeplinking_enabled"\s+android:value="false"')),
      );
      expect(
        File('ios/Runner/Info.plist').readAsStringSync(),
        matches(RegExp(r'<key>FlutterDeepLinkingEnabled</key>\s*<false/>')),
      );
    });
  });

  group('iOS', () {
    final plist = File('ios/Runner/Info.plist').readAsStringSync();
    final delegate = code('ios/Runner/AppDelegate.swift');

    test('statement types are claimed, opened as a copy, never in place', () {
      expect(plist, contains('<key>LSSupportsOpeningDocumentsInPlace</key>\n\t<false/>'));
      for (final uti in [
        'public.comma-separated-values-text',
        'org.ofx.statement',
        'com.intuit.qfx',
        'com.intuit.qif',
      ]) {
        expect(plist, contains('<string>$uti</string>'));
      }
      for (final ext in ['ofx', 'qfx', 'qif']) {
        expect(plist, contains('<string>$ext</string>'));
      }
      expect(plist, contains('<key>UTImportedTypeDeclarations</key>'));
      expect(plist, contains('<key>CFBundleDocumentTypes</key>'));
    });

    test('the copy is read capped, deleted, and the Inbox swept; only the Inbox is trusted', () {
      expect(delegate, contains('app.budgetowl/shared_file'));
      expect(delegate, contains('static let maxBytes = 5 * 1024 * 1024'));
      expect(delegate, contains('upToCount: maxBytes + 1'));
      expect(delegate, contains('try? FileManager.default.removeItem(at: newest)'));
      expect(delegate, contains(r'inboxes.contains { path.hasPrefix(canonical($0) + "/") }'));
      expect(delegate, contains(r'"\(bundle)-Inbox"'));
      expect(delegate, contains('appendingPathComponent("Inbox"'));
      expect(delegate, contains('for inbox in inboxes'));
      expect(delegate, contains('contentsOfDirectory'));
      final scene = code('ios/Runner/SceneDelegate.swift');
      expect(scene, contains('openURLContexts'));
      expect(scene, contains('connectionOptions.urlContexts'));
    });
  });

  test('Dart and both native sides name the same channel', () {
    expect(
      File('lib/core/platform/shared_file.dart').readAsStringSync(),
      contains("MethodChannel('app.budgetowl/shared_file')"),
    );
  });
}
