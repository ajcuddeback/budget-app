import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:nightjar/core/cache/cached_resource.dart';
import 'package:nightjar/core/json/json.dart';
import 'package:nightjar/features/whats_new/domain/release.dart';

/// What changed in each release, newest first: `GET /api/release-notes`, readable by any member.
final class ReleaseNotesResource extends CachedResource<List<Release>> {
  @override
  String get path => '/api/release-notes';

  @override
  List<Release> decode(JsonMap json) => [
    for (final release in json.objects('releases')) Release.fromJson(release),
  ];
}

final releaseNotesProvider =
    NotifierProvider.autoDispose<ReleaseNotesResource, Snapshot<List<Release>>>(
      ReleaseNotesResource.new,
    );
