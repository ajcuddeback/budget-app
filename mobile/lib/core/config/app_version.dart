import 'package:flutter_riverpod/flutter_riverpod.dart';

/// The release this app is, as `version:` in pubspec.yaml names it, without the build number.
///
/// The repository's VERSION file is the release; tools/verify.sh fails when this, pubspec.yaml or
/// the server's copies disagree with it.
const appVersion = '0.11.0';

/// [appVersion], as every screen that shows or remembers it reads it.
///
/// Always [appVersion] in the app. It is a provider so the golden tests can draw a fixed version:
/// a release bump then redraws no screenshot (issue #195).
final appVersionProvider = Provider<String>((ref) => appVersion);
