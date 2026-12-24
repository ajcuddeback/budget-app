import 'package:budget_owl/core/cache/cached_resource.dart';
import 'package:budget_owl/core/errors/app_error.dart';
import 'package:budget_owl/core/http/api_client.dart';
import 'package:budget_owl/core/http/reachability.dart';
import 'package:budget_owl/core/json/json.dart';
import 'package:budget_owl/core/session/session.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

/// One of the household's tags, as `GET /api/tags` lists it (transactions.md rules 20–23).
final class HouseholdTag {
  const HouseholdTag({required this.id, required this.name, required this.transactionCount});

  factory HouseholdTag.fromJson(JsonMap json) => HouseholdTag(
    id: json.string('id'),
    name: json.string('name'),
    transactionCount: json.integerOr('transactionCount', fallback: 0),
  );

  final String id;

  /// Typed by a person: rendered as text, never interpreted.
  final String name;
  final int transactionCount;
}

/// The household's tags, by name. At most 200 exist (rule 20), so one page of 200 is all of them.
final class TagList {
  const TagList(this.tags, {required this.totalElements});

  final List<HouseholdTag> tags;
  final int totalElements;

  /// The tag called [name], in any case: names are unique per household case-insensitively.
  HouseholdTag? named(String name) {
    final wanted = name.trim().toLowerCase();
    for (final tag in tags) {
      if (tag.name.toLowerCase() == wanted) return tag;
    }
    return null;
  }

  HouseholdTag? byId(String? id) {
    for (final tag in tags) {
      if (tag.id == id) return tag;
    }
    return null;
  }
}

/// `GET /api/tags`, cache-first. Any member reads it; a `VIEWER` changes nothing.
///
/// **Also how the phone knows the server has tags and splits at all** (#96, one release): a server
/// a release behind answers this route `404 request-rejected`, and then the entry form offers
/// neither Split nor Tags — that server would refuse both fields (`400`).
final class TagsResource extends CachedResource<TagList> {
  @override
  String get path => '/api/tags';

  @override
  Map<String, String> get query => const {'page': '0', 'size': '200'};

  @override
  TagList decode(JsonMap json) => TagList([
    for (final tag in json.objects('content')) HouseholdTag.fromJson(tag),
  ], totalElements: json.integerOr('totalElements', fallback: 0));
}

final tagsProvider = NotifierProvider.autoDispose<TagsResource, Snapshot<TagList>>(
  TagsResource.new,
);

/// Whether this server has tags and splits, as far as the phone can tell: it has listed its tags.
/// Unknown (still loading, or offline with nothing cached) is "no", so nothing is sent that an
/// older server would refuse.
bool tagsSupported(Snapshot<TagList> snapshot) => snapshot.data != null;

/// Rename, merge and delete, from the Categories page. `TransactionsWriter`'s pattern: sent only
/// when the last request reached the server, never queued, and followed by every screen
/// re-reading. No household id anywhere: the server resolves it and looks each tag up within it.
final class TagsWriter {
  TagsWriter(this._ref);

  final Ref _ref;

  ApiClient get _api {
    final api = _ref.read(apiClientProvider);
    if (api == null) throw const AppError.unexpected();
    return api;
  }

  Future<void> _write(String method, String path, [Object? body]) async {
    if (!_ref.read(reachabilityProvider).canWrite) throw const AppError.offline();
    await _api.write(method, path, body: body);
    _ref.read(dataRevisionProvider.notifier).bump();
  }

  static String _one(String id) => '/api/tags/${Uri.encodeComponent(id)}';

  /// `409 tag-name-taken` when another tag has the name: the screen offers Merge instead.
  Future<void> rename(HouseholdTag tag, String name) =>
      _write('PATCH', _one(tag.id), {'name': name.trim()});

  /// Moves every transaction from [tag] to [into], then removes [tag]. No money moves.
  Future<void> merge(HouseholdTag tag, HouseholdTag into) =>
      _write('POST', '${_one(tag.id)}/merge', {'intoTagId': into.id});

  /// Takes the tag off every transaction. No money moves.
  Future<void> delete(HouseholdTag tag) => _write('DELETE', _one(tag.id));
}

final tagsWriterProvider = Provider<TagsWriter>(TagsWriter.new);
