import 'package:budget_owl/core/session/session.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The native side of "share a statement to Nightjar Budget": MainActivity.kt on Android (an
/// `ACTION_SEND` or `ACTION_VIEW` of a `content://` file) and AppDelegate.swift on iOS (a file the
/// system copied into `Documents/Inbox`). #119.
///
/// Native does the guarding (scheme, authority, 5 MiB cap, name cleaning); this is the other end.
const MethodChannel sharedFileChannel = MethodChannel('app.budgetowl/shared_file');

/// Why a shared file could not be used. Typed, so Import can say something true.
enum SharedFileProblem {
  /// Over 5 MiB. Never a truncated file.
  tooLarge,

  /// The sending app's file could not be opened or read.
  unreadable,

  /// Not something Nightjar Budget takes: not a `content://` file, one of our own, or not a
  /// statement type.
  unsupported,
}

/// One thing shared to the app: a file, or the reason it could not be used.
sealed class SharedArrival {
  const SharedArrival();
}

/// A shared statement. **In memory only**: never written to the phone's storage.
final class SharedFile extends SharedArrival {
  const SharedFile({required this.name, required this.bytes});

  /// Cleaned by the native side (a base name, no control or path characters). Used only to guess
  /// the format; like a picked file's, it is never sent.
  final String name;
  final Uint8List bytes;
}

/// A share that could not be used, kept so Import can say why.
final class SharedFileRefused extends SharedArrival {
  const SharedFileRefused(this.problem);

  final SharedFileProblem problem;
}

/// The phone's side of sharing, behind an interface so a test can stand in for it.
abstract interface class SharedFilePlatform {
  /// What was shared and not yet taken, or null. The native side forgets it once it is handed over.
  Future<SharedArrival?> take();

  /// Calls [onArrived] whenever a newer share arrives while the app is running. Replaces any
  /// earlier listener.
  void listen(void Function() onArrived);

  void stopListening();
}

/// The real channel. Any failure to ask (no such channel on this platform, a native error) is
/// "nothing shared": a share that cannot be asked about is not a reason to show an error.
final class ChannelSharedFilePlatform implements SharedFilePlatform {
  const ChannelSharedFilePlatform();

  @override
  Future<SharedArrival?> take() async {
    final Map<String, Object?>? answer;
    try {
      answer = await sharedFileChannel.invokeMapMethod<String, Object?>('take');
    } on Object {
      return null;
    }
    if (answer == null) return null;
    final error = answer['error'];
    if (error is String) {
      return SharedFileRefused(switch (error) {
        'tooLarge' => SharedFileProblem.tooLarge,
        'unreadable' => SharedFileProblem.unreadable,
        _ => SharedFileProblem.unsupported,
      });
    }
    final name = answer['name'];
    final bytes = answer['bytes'];
    if (name is String && bytes is Uint8List) return SharedFile(name: name, bytes: bytes);
    return const SharedFileRefused(SharedFileProblem.unreadable);
  }

  @override
  void listen(void Function() onArrived) {
    sharedFileChannel.setMethodCallHandler((call) async {
      if (call.method == 'arrived') onArrived();
      return null;
    });
  }

  @override
  void stopListening() => sharedFileChannel.setMethodCallHandler(null);
}

final sharedFilePlatformProvider = Provider<SharedFilePlatform>(
  (ref) => const ChannelSharedFilePlatform(),
);

/// Whether the app is behind a lock screen. There is no app lock yet (mobile-app.md: a later
/// slice), so nothing sets this; the lock will, and a share neither waits behind it nor survives
/// it: it is cleared on lock, as on sign-out.
final class AppLocked extends Notifier<bool> {
  @override
  bool build() => false;

  void lock() => state = true;

  void unlock() => state = false;
}

final appLockedProvider = NotifierProvider<AppLocked, bool>(AppLocked.new);

/// The one shared file waiting to be handed to Import (#119).
///
/// - **Replaced** by a newer share, never queued: the last one is the one the person means.
/// - **Cleared** on sign-out (any end of a signed-in session, or a different sign-in) and on lock.
/// - **Consumed once**: [consume] hands it over and forgets it.
/// - Memory only. Nothing here is ever written down.
final class SharedFileInbox extends Notifier<SharedArrival?> {
  @override
  SharedArrival? build() {
    ref.listen<SessionState>(sessionProvider, (previous, next) {
      if (previous is! SessionSignedIn) return;
      final sameSignIn = next is SessionSignedIn && next.epoch == previous.epoch;
      if (!sameSignIn) state = null;
    });
    ref.listen<bool>(appLockedProvider, (_, locked) {
      if (locked) state = null;
    });
    return null;
  }

  /// A share arrived: it replaces whatever waited.
  // ignore: use_setters_to_change_properties, an arrival is an event, not an assignment.
  void offer(SharedArrival arrival) => state = arrival;

  void clear() => state = null;

  /// The waiting share, forgotten as it is handed over.
  SharedArrival? consume() {
    final waiting = state;
    state = null;
    return waiting;
  }
}

final sharedFileInboxProvider = NotifierProvider<SharedFileInbox, SharedArrival?>(
  SharedFileInbox.new,
);

/// Whether something from outside the app (a share, a tapped reminder) may open a screen now:
/// signed in, in a household, not locked.
bool canOpenFromOutside(SessionState session, {required bool locked}) =>
    !locked && session is SessionSignedIn && session.membership != null;
