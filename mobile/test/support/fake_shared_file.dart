import 'dart:typed_data';

import 'package:budget_owl/core/platform/shared_file.dart';

/// The platform's share hand-over, stood in for (#119): what a test "shares" is what [take]
/// answers once, and [arrive] is the native side calling `arrived` while the app is open.
final class FakeSharedFilePlatform implements SharedFilePlatform {
  FakeSharedFilePlatform([this.waiting]);

  SharedArrival? waiting;
  void Function()? _onArrived;
  int takes = 0;
  bool listening = false;

  @override
  Future<SharedArrival?> take() async {
    takes++;
    final answer = waiting;
    waiting = null;
    return answer;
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

  /// Another app shares [arrival] while Budget Owl is running.
  void arrive(SharedArrival arrival) {
    waiting = arrival;
    _onArrived?.call();
  }
}

SharedFile sharedStatement(Uint8List bytes, {String name = 'SoFi export.csv'}) =>
    SharedFile(name: name, bytes: bytes);
