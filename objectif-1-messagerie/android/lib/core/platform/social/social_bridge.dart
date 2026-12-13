import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:ngoma/core/providers/user_provider.dart';

import 'social_bridge_mock.dart';
import 'social_models.dart';

export 'social_models.dart';

/// Interface UI <-> TModeler : gestion des utilisateurs (M1 SI, module 1).
/// Lectures synchrones + `Listenable` : l'écran se reconstruit quand les données changent.
/// Remplacer le mock par une implémentation qui s'appuie sur vos modèles TModeler.
abstract class UsersBridge implements Listenable {
  /// Utilisateur connecté.
  SocialUser get me;

  /// Tous les utilisateurs (moi en premier), filtrés par la recherche (nom ou description).
  List<SocialUser> users([String query = '']);
  SocialUser? user(int id);
  void updateMyProfile({String? name, String? bio});
  Future<void> deleteAccount();
}

// Pont natif relié au canal Kotlin `com.ngoma/users`
class UsersBridgeNative extends ChangeNotifier implements UsersBridge {
  UsersBridgeNative({required this.fallbackName}) {
    _sessionSub = _accountEvents.receiveBroadcastStream().listen((_) {
      _reload();
    });
    _reload();
  }

  static const _channel = MethodChannel('com.ngoma/users');
  static const _accountEvents = EventChannel('com.ngoma/account/events');
  final String Function() fallbackName;

  StreamSubscription<dynamic>? _sessionSub;
  List<SocialUser> _cache = const [];
  SocialUser?  _me;

  SocialUser _toUser(Map<Object?, Object?> m) => SocialUser(
    id: (m['id'] as num).toInt(),
    name: (m['name'] as String?) ?? '',
    bio: (m['bio'] as String?) ?? '',
    joinedAt: DateTime.tryParse((m['joinedAt'] as String?) ?? ''),
  );

  Future<void> _reload() async {
    try {
      final rawMe = await _channel.invokeMapMethod<Object?, Object?>('me');
      _me = rawMe == null ? null : _toUser(rawMe);
    } on PlatformException {
      _me = null;
    }
    final rawList = await _channel.invokeListMethod<dynamic>('users', {
      'query': '',
    });
    _cache = (rawList ?? const [])
        .whereType<Map<Object?, Object?>>()
        .map(_toUser)
        .toList();
    notifyListeners();
  }

  @override
  SocialUser get me => _me ?? SocialUser(id: 0, name: fallbackName().trim());

  @override
  List<SocialUser> users([String query = '']) {
    final q = query.trim().toLowerCase();
    return _cache
        .where(
          (u) =>
              q.isEmpty ||
              u.name.toLowerCase().contains(q) ||
              u.bio.toLowerCase().contains(q),
        )
        .toList();
  }

  @override
  SocialUser? user(int id) {
    for (final u in _cache) {
      if (u.id == id) return u;
    }
    return null;
  }

  @override
  void updateMyProfile({String? name, String? bio}) {
    _channel
        .invokeMethod<dynamic>('updateMyProfile', {'name': name, 'bio': bio})
        .then((_) => _reload());
  }

  @override
  Future<void> deleteAccount() async {
    await _channel.invokeMethod<dynamic>('deleteAccount');
    _me = null;
    await _reload();
  }

  @override
  void dispose() {
    _sessionSub?.cancel();
    super.dispose();
  }
}

/// Interface UI <-> TModeler : publications vidéo, likes, commentaires et réponses (M1 SI, module 3).
abstract class VideoBridge implements Listenable {
  /// Fil d'actualité : toutes les publications, la plus récente en premier.
  List<VideoPost> feed();
  List<VideoPost> userPosts(int userId);
  VideoPost publish({required String caption, String? mediaPath});
  void editPost(int postId, String caption);
  void removePost(int postId);

  /// Aime ou n'aime plus (bascule) pour l'utilisateur connecté.
  void toggleLike(int postId);
  List<PostComment> comments(int postId);
  void addComment(int postId, String text, {int? parentId});
  void editComment(int commentId, String text);
  void removeComment(int commentId);
  void toggleCommentLike(int commentId);
}

// Point de bascule mock -> TModeler. Activer avec `--dart-define=NGOMA_NATIVE_USERS=true`.
final usersBridgeProvider = Provider<UsersBridge>((ref) {
  if (const bool.fromEnvironment('NGOMA_NATIVE_USERS')) {
    final bridge = UsersBridgeNative(
      fallbackName: () => ref.read(userProvider).fullName,
    );
    ref.onDispose(bridge.dispose);
    return bridge;
  }
  return UsersBridgeMock(meName: () => ref.read(userProvider).fullName);
});

final videoBridgeProvider = Provider<VideoBridge>(
  (ref) => VideoBridgeMock(),
);
