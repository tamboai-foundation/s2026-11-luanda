package ai.tambo.foundation.ngoma.bridge

import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

/** Error matching Dart's NgomaErrorCode: FORBIDDEN, NOT_FOUND, VALIDATION_FAILED... */
class NgomaException(val code: String, message: String? = null) : Exception(message)

/** Sends "something changed, reload" signals to Dart, e.g. "messages:12", "conversations". */
class EventHub(messenger: BinaryMessenger, name: String) : EventChannel.StreamHandler {
    private var sink: EventChannel.EventSink? = null

    init {
        EventChannel(messenger, name).setStreamHandler(this)
    }

    override fun onListen(args: Any?, events: EventChannel.EventSink?) {
        sink = events
    }

    override fun onCancel(args: Any?) {
        sink = null
    }

    fun emit(signal: String) {
        sink?.success(signal)
    }
}

abstract class BaseHandler(private val channelName: String) : MethodChannel.MethodCallHandler {

    fun register(messenger: BinaryMessenger) {
        MethodChannel(messenger, channelName).setMethodCallHandler(this)
    }

    /** Each module only writes this. Unknown method: throw NgomaException("NOT_IMPLEMENTED"). */
    abstract fun handle(method: String, args: Map<String, Any?>): Any?

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        try {
            @Suppress("UNCHECKED_CAST")
            val args = (call.arguments as? Map<String, Any?>) ?: emptyMap()
            result.success(handle(call.method, args))
        } catch (e: NgomaException) {
            if (e.code == "NOT_IMPLEMENTED") result.notImplemented()
            else result.error(e.code, e.message, null)
        } catch (e: Exception) {
            result.error("SERVER_ERROR", e.message, null)
        }
    }

    protected fun Map<String, Any?>.int(key: String): Int =
        (this[key] as? Number)?.toInt()
            ?: throw NgomaException("VALIDATION_FAILED", "missing $key")
}