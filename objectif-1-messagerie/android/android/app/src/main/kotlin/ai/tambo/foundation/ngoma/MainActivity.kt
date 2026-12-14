package ai.tambo.foundation.ngoma

import ai.tambo.foundation.ngoma.bridge.AccountHandler
import ai.tambo.foundation.ngoma.bridge.EventHub
import ai.tambo.foundation.ngoma.bridge.MessagingHandler
import ai.tambo.foundation.ngoma.bridge.PostHandler
import ai.tambo.foundation.ngoma.bridge.UsersHandler
import io.flutter.embedding.android.FlutterFragmentActivity
import io.flutter.embedding.engine.FlutterEngine

class MainActivity : FlutterFragmentActivity() {
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        val messenger = flutterEngine.dartExecutor.binaryMessenger

        val messagingEvents = EventHub(messenger, "com.ngoma/messaging/events")
        MessagingHandler(messagingEvents).register(messenger)

        val accountEvents = EventHub(messenger, "com.ngoma/account/events")
        val accountHandler = AccountHandler(applicationContext, accountEvents)
        accountHandler.register(messenger)

        UsersHandler(onAccountDeleted = { accountHandler.clearSession() }).register(messenger)
        PostHandler().register(messenger)
    }
}
