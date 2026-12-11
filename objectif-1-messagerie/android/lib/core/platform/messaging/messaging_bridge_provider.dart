import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'messaging_bridge.dart';
import 'messaging_bridge_mock.dart';
import 'messaging_bridge_native.dart';
import '../../providers/user_provider.dart';

/// UI <-> TModeler messaging bridge. The mock stays the default while the
/// native side covers only part of the contract. Use the native one with
/// `--dart-define=NGOMA_NATIVE_MESSAGING=true`.
final messagingBridgeProvider = Provider<MessagingBridge>((ref) {
  ref.watch(userProvider.select((user) => (user.id, user.isAuthenticated)));
  if (const bool.fromEnvironment('NGOMA_NATIVE_MESSAGING')) {
    return MessagingBridgeNative();
  }
  return MessagingBridgeMock(simulatePeers: true);
});
