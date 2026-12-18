import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'messaging_bridge.dart';
import 'messaging_bridge_mock.dart';
import 'messaging_bridge_native.dart';
import '../../providers/user_provider.dart';

/// UI <-> TModeler messaging bridge. The native Android bridge is the default.
final messagingBridgeProvider = Provider<MessagingBridge>((ref) {
  ref.watch(userProvider.select((user) => (user.id, user.isAuthenticated)));
  return MessagingBridgeNative();
});
