import 'dart:convert';
import 'dart:math';

import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/server/release_gate.dart';

/// Retry-safe money writes (#55, ADR-0063).
///
/// A write that records money may carry an `Idempotency-Key`. The server answers a repeat of the
/// same request with the first answer and records nothing more, so a tap that is sent again after a
/// dropped connection cannot record a payment twice.

/// The request header ADR-0063 names.
const String idempotencyKeyHeader = 'Idempotency-Key';

/// The last release whose server does not know the header (it would ignore it, and a retry would
/// record twice, but nothing is gained by sending it). Any release after it has it.
const String lastReleaseWithoutIdempotency = '0.6.1';

/// Whether the server whose release notes are [releaseNotes] (the body of `GET /api/release-notes`)
/// has retry-safe writes. **Unknown is "no"**: a body this phone cannot read, or one with no release
/// newer than [lastReleaseWithoutIdempotency], sends no key. A server a release behind keeps
/// working exactly as it did.
bool serverHasIdempotency(String releaseNotes) {
  try {
    final versions = [
      for (final release in decodeObject(releaseNotes).objects('releases'))
        release.string('version'),
    ];
    return serverHasReleaseAfter(versions, lastReleaseWithoutIdempotency);
  } on UnexpectedJson {
    return false;
  }
}

/// The keys of the writes that have been sent and not yet answered with a success: **one key per
/// user action**.
///
/// An action is a method, a path and a body. The first send of an action makes its key; a send of
/// the same action again — the person tapping again after a failure, with the form as it was —
/// carries the same key, so the server can tell a retry from a second payment. A form the person
/// has edited is another action with another key (the server refuses one key with two bodies, `422`).
/// A success ends the action: the next tap on the same, unchanged form is a new one, as two
/// coffees are two payments.
///
/// Held in memory only. A key outlives nothing the person can see: closing the app is a new action,
/// and the server forgets a key after 24 hours.
final class IdempotencyKeys {
  IdempotencyKeys({Random? random}) : _random = random ?? Random.secure();

  /// A person has one or two writes unanswered at a time, never this many.
  static const int _remembered = 32;

  final Random _random;
  final Map<String, String> _keys = {};

  /// The key for this action, made on its first send.
  String keyFor(String method, String path, Object? body) {
    final action = _action(method, path, body);
    final known = _keys[action];
    if (known != null) return known;
    final key = _uuid4();
    _keys[action] = key;
    if (_keys.length > _remembered) _keys.remove(_keys.keys.first);
    return key;
  }

  /// The action was answered with a success: its key is spent.
  void succeeded(String method, String path, Object? body) =>
      _keys.remove(_action(method, path, body));

  static String _action(String method, String path, Object? body) =>
      '${method.toUpperCase()} $path ${jsonEncode(body)}';

  /// A random (version 4) UUID: 36 characters of `0-9a-f-`, inside the server's 8 to 128 of
  /// `A-Za-z0-9_-`.
  String _uuid4() {
    final bytes = List<int>.generate(16, (_) => _random.nextInt(256));
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    final hex = [for (final b in bytes) b.toRadixString(16).padLeft(2, '0')].join();
    return '${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-'
        '${hex.substring(16, 20)}-${hex.substring(20)}';
  }
}
