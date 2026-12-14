package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.User
import android.content.Context

/** Channel wiring for com.ngoma/account (login and session). Rules live in UserRepo. */
class AccountHandler(context: Context, private val events: EventHub) : BaseHandler("com.ngoma/account") {

    private val prefs = context.getSharedPreferences("ngoma_account", Context.MODE_PRIVATE)
    private val actions = listOf("explore", "message", "save", "pay", "manageAccount", "manageService")

    init {
        restore()
    }

    private fun restore() {
        val saved = prefs.getLong(KEY, -1L)
        Session.userLid = if (saved > 0 && runCatching { UserRepo.get(saved) }.isSuccess) saved else null
    }

    override fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "restoreSession" -> { restore(); snapshot() }
        "getSessionSnapshot" -> snapshot()
        "login" -> login(args)
        "logout" -> { signIn(null); snapshot() }
        "requestOtp" -> null // TEST ONLY: no code is sent
        "register" -> register(args)
        "socialLogin" -> throw NgomaException("ACCOUNT_SOCIAL_LOGIN_UNAVAILABLE", "social login is not available")
        "updateProfile" -> updateProfile(args)
        "getProfessionalSpaces" -> emptyList<Any>()
        // Not stored yet: the session is returned unchanged.
        "activateService", "setServiceRole", "deactivateService", "updateServiceData", "submitKyc" -> snapshot()
        else -> throw NgomaException("NOT_IMPLEMENTED")
    }

    private fun signIn(userLid: Long?) {
        Session.userLid = userLid
        val editor = prefs.edit()
        if (userLid != null) editor.putLong(KEY, userLid) else editor.remove(KEY)
        editor.apply()
        events.emit("session")
    }

    private fun login(args: Map<String, Any?>): Map<String, Any?> {
        val identifier = (args["identifier"] as? String).orEmpty().trim()
        val password = (args["password"] as? String).orEmpty()
        if (identifier.isBlank() || password.isBlank()) {
            throw NgomaException("VALIDATION_FAILED", "identifier or password is empty")
        }
        val user = UserRepo.findByIdentifier(identifier)
        if (user == null || !UserRepo.checkPassword(user, password)) {
            throw NgomaException("ACCOUNT_INVALID_CREDENTIALS", "wrong identifier or password")
        }
        // Older users have an unsalted hash: it is replaced by the new one at the first login.
        if (UserRepo.needsRehash(user)) UserRepo.setPassword(user.lid()!!, password)
        signIn(user.lid()!!)
        return snapshot()
    }

    // OTP verification is handled separately; phone is now persisted on User.
    private fun register(args: Map<String, Any?>): Map<String, Any?> {
        val user = UserRepo.register(
            (args["fullName"] as? String).orEmpty(),
            (args["email"] as? String).orEmpty(),
            (args["password"] as? String).orEmpty(),
            (args["phone"] as? String).orEmpty()
        )
        signIn(user.lid()!!)
        return snapshot()
    }

    private fun updateProfile(args: Map<String, Any?>): Map<String, Any?> {
        val me = Session.userLid ?: throw NgomaException("FORBIDDEN", "not logged in")
        val fields = args["fields"] as? Map<*, *> ?: emptyMap<Any, Any>()
        UserRepo.updateProfile(
            me,
            fields["firstName"] as? String,
            fields["lastName"] as? String,
            fields["email"] as? String,
            fields["phone"] as? String
        )
        events.emit("session")
        return snapshot()
    }

    private fun snapshot(): Map<String, Any?> {
        val user = Session.userLid?.let { runCatching { UserRepo.get(it) }.getOrNull() }
        val authenticated = user != null
        return mapOf(
            "status" to if (authenticated) "authenticated" else "guest",
            "user" to user?.let { userMap(it) },
            "destination" to if (authenticated) "/hub" else "/auth",
            "access" to actions.map { action ->
                val allowed = action == "explore" || authenticated
                mapOf(
                    "action" to action,
                    "allowed" to allowed,
                    "blocker" to if (allowed) "none" else "authentication",
                    "resolutionRoute" to if (allowed) null else "/auth"
                )
            }
        )
    }

    fun clearSession() {
        signIn(null)
    }

    // city, address, dob and gender are empty: the User model has no such fields.
    private fun userMap(u: User): Map<String, Any?> = mapOf(
        "id" to u.lid(),
        "firstName" to u.firstName_,
        "lastName" to u.lastName_,
        "email" to u.email_,
        "phone" to u.phone_,
        "city" to "",
        "address" to "",
        "dob" to "",
        "gender" to "",
        "profilePhotoUrl" to u.profilePicture_.ifBlank { null },
        "kycStatus" to "unverified",
        "preferredLanguage" to "fr",
        "activeServices" to listOf("hub", "activity"),
        "roles" to emptyList<String>(),
        "permissions" to emptyList<String>()
    )

    private companion object {
        const val KEY = "userLid"
    }
}
