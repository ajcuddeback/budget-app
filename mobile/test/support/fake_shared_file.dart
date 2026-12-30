import 'dart:async';
import 'dart:typed_data';

import 'package:nightjar/core/platform/shared_file.dart';

/// The platform's share hand-over, stood in for (#119): what a test "shares" is what [take]
/// answers once, and [arrive] is the native side calling `arrived` while the app is open.
final class FakeSharedFilePlatform implements SharedFilePlatform {
  FakeSharedFilePlatform([this.waiting]);

  SharedArrival? waiting;
  void Function()? _onArrived;
  int takes = 0;
  bool listening = false;

  /// While set, every `take` waits for the test to complete it, in the order they were asked.
  bool hold = false;
  final List<Completer<SharedArrival?>> held = [];

  @override
  Future<SharedArrival?> take() {
    takes++;
    if (hold) {
      final completer = Completer<SharedArrival?>();
      held.add(completer);
      return completer.future;
    }
    final answer = waiting;
    waiting = null;
    return Future.value(answer);
  }

  @override
  void listen(void Function() onArrived) {
    _onArrived = onArrived;
    listening = true;
  }

  @override
  void stopListening() {
    _onArrived = null;
    listening = false;
  }

  /// Another app shares [arrival] while Nightjar Budget is running.
  void arrive(SharedArrival arrival) {
    waiting = arrival;
    _onArrived?.call();
  }
}

SharedFile sharedStatement(Uint8List bytes, {String name = 'Riverbank export.csv'}) =>
    SharedFile(name: name, bytes: bytes);
