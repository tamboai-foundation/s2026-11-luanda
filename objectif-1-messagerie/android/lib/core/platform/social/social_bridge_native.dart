import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'social_bridge.dart';

/// UsersBridge and VideoBridge on Kotlin + TModeler.
///
/// The screens read synchronously (`feed()` returns a list, not a Future),
/// but a MethodChannel always answers later. So each bridge keeps a local
/// copy (a cache):
///  - reads return the copy at once;
///  - `refresh()` asks Kotlin for everything, replaces the copy and calls
///    `notifyListeners()`, so the screens rebuild;
///  - each change is sent to Kotlin, then the copy is loaded again.

DateTime _time(Object? raw) =>
    DateTime.tryParse(raw as String? ?? '') ?? DateTime.now();

int _int(Object? raw) => (raw as num?)?.toInt() ?? 0;

Set<int> _ids(Object? raw) => {
  for (final id in raw is List ? raw : const []) (id as num).toInt(),
};

/// A bridge is thrown away when the logged-in user changes; an answer that
/// arrives after that must not touch it.
mixin _SafeNotifier on ChangeNotifier {
  bool _disposed = false;

  void _changed() {
    if (!_disposed) notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}

/// Who I am and the other users (Kotlin: UsersHandler, `com.ngoma/users`).
class UsersBridgeNative extends ChangeNotifier
    with _SafeNotifier
    implements UsersBridge {
  UsersBridgeNative() {
    refresh();
  }

  static const _channel = MethodChannel('com.ngoma/users');

  int _meId = -1;
  List<SocialUser> _users = const [];

  Future<void> refresh() async {
    try {
      final list = await _channel.invokeMethod<List>('users') ?? const [];
      _users = [
        for (final item in list) _user(Map<String, dynamic>.from(item as Map)),
      ];
      _meId = await _loadMeId();
      _changed();
    } on PlatformException catch (e) {
      debugPrint('[users] users failed: ${e.code} ${e.message}');
    }
  }

  /// `me` answers FORBIDDEN when nobody is logged in.
  Future<int> _loadMeId() async {
    try {
      final raw = await _channel.invokeMethod<Map>('me');
      return _int(raw?['id']);
    } on PlatformException {
      return -1;
    }
  }

  SocialUser _user(Map<String, dynamic> map) => SocialUser(
    id: _int(map['id']),
    name: map['name'] as String? ?? '',
    bio: map['bio'] as String? ?? '',
    joinedAt: DateTime.tryParse(map['joinedAt'] as String? ?? ''),
  );

  @override
  SocialUser get me =>
      user(_meId) ?? SocialUser(id: _meId, name: '');

  @override
  List<SocialUser> users([String query = '']) {
    final term = query.trim().toLowerCase();
    final found = _users.where(
      (u) =>
          term.isEmpty ||
          u.name.toLowerCase().contains(term) ||
          u.bio.toLowerCase().contains(term),
    );
    // Me first, then the others.
    return [
      ...found.where((u) => u.id == _meId),
      ...found.where((u) => u.id != _meId),
    ];
  }

  @override
  SocialUser? user(int id) => _users.where((u) => u.id == id).firstOrNull;

  /// The screen does not wait: the copy changes at once, then Kotlin saves
  /// it and the list is loaded again (a refused change comes back as before).
  @override
  void updateMyProfile({String? name, String? bio}) {
    _users = [
      for (final u in _users)
        u.id == _meId ? u.copyWith(name: name, bio: bio) : u,
    ];
    _changed();
    _channel
        .invokeMethod<Map>('updateMyProfile', {'name': name, 'bio': bio})
        .catchError((Object e) {
          debugPrint('[users] updateMyProfile failed: $e');
          return null;
        })
        .whenComplete(refresh);
  }

  /// Kotlin deletes the account and closes the session.
  @override
  Future<void> deleteAccount() => _channel.invokeMethod<void>('deleteAccount');
}

/// Posts, likes, comments and replies.
class VideoBridgeNative extends ChangeNotifier
    with _SafeNotifier
    implements VideoBridge {
  VideoBridgeNative() {
    refresh();
  }

  static const _channel = MethodChannel('com.ngoma/posts');

  int _meId = -1;
  List<VideoPost> _posts = const [];
  List<PostComment> _comments = const [];

  /// Temporary ids (negative) for a post shown before Kotlin has saved it.
  int _nextTemporaryId = -1;

  Future<void> refresh() async {
    try {
      final raw = Map<String, dynamic>.from(
        await _channel.invokeMethod<Map>('loadAll') ?? const {},
      );
      _meId = _int(raw['me']);
      _posts = [
        for (final item in raw['posts'] as List? ?? const [])
          _post(Map<String, dynamic>.from(item as Map)),
      ];
      _comments = [
        for (final item in raw['comments'] as List? ?? const [])
          _comment(Map<String, dynamic>.from(item as Map)),
      ];
      _changed();
    } on PlatformException catch (e) {
      debugPrint('[posts] loadAll failed: ${e.code} ${e.message}');
    }
  }

  /// Sends one change to Kotlin, then loads everything again.
  /// On error (for example FORBIDDEN), the reload puts the screen back as it was.
  Future<void> _send(String method, Map<String, Object?> args) async {
    try {
      await _channel.invokeMethod<void>(method, args);
    } on PlatformException catch (e) {
      debugPrint('[posts] $method failed: ${e.code} ${e.message}');
    }
    await refresh();
  }

  VideoPost _post(Map<String, dynamic> map) => VideoPost(
    id: _int(map['id']),
    authorId: _int(map['authorId']),
    caption: map['caption'] as String? ?? '',
    mediaPath: map['mediaPath'] as String? ?? '',
    time: _time(map['time']),
    edited: map['edited'] as bool? ?? false,
    likes: _ids(map['likes']),
  );

  PostComment _comment(Map<String, dynamic> map) => PostComment(
    id: _int(map['id']),
    postId: _int(map['postId']),
    authorId: _int(map['authorId']),
    text: map['text'] as String? ?? '',
    time: _time(map['time']),
    parentId: (map['parentId'] as num?)?.toInt(),
    edited: map['edited'] as bool? ?? false,
    deleted: map['deleted'] as bool? ?? false,
    likes: _ids(map['likes']),
  );

  @override
  List<VideoPost> feed() =>
      [..._posts]..sort((a, b) => b.time.compareTo(a.time));

  @override
  List<VideoPost> userPosts(int userId) =>
      feed().where((p) => p.authorId == userId).toList();

  /// Must answer at once: the post is shown with a temporary id, then replaced
  /// by the saved one when Kotlin answers.
  @override
  VideoPost publish({required String caption, String? mediaPath}) {
    final post = VideoPost(
      id: _nextTemporaryId--,
      authorId: _meId,
      caption: caption.trim(),
      mediaPath: mediaPath ?? '',
      time: DateTime.now(),
    );
    _posts = [post, ..._posts];
    _changed();
    _send('publish', {'caption': caption, 'mediaPath': mediaPath ?? ''});
    return post;
  }

  @override
  void editPost(int postId, String caption, {String? mediaPath}) =>
      _send('editPost', {'postId': postId, 'caption': caption, 'mediaPath': mediaPath});

  @override
  void removePost(int postId) => _send('removePost', {'postId': postId});

  @override
  void toggleLike(int postId) => _send('toggleLike', {'postId': postId});

  @override
  List<PostComment> comments(int postId) =>
      _comments.where((c) => c.postId == postId).toList()
        ..sort((a, b) => a.time.compareTo(b.time));

  @override
  void addComment(int postId, String text, {int? parentId}) => _send(
    'addComment',
    {'postId': postId, 'text': text, 'parentId': parentId},
  );

  @override
  void editComment(int commentId, String text) =>
      _send('editComment', {'commentId': commentId, 'text': text});

  @override
  void removeComment(int commentId) =>
      _send('removeComment', {'commentId': commentId});

  @override
  void toggleCommentLike(int commentId) =>
      _send('toggleCommentLike', {'commentId': commentId});
}
