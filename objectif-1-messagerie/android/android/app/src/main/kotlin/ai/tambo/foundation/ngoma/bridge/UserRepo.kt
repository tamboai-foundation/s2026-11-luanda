package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.ms.ext.iget
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.security.MessageDigest
import java.util.UUID

/** The logged-in user of the app. Set by AccountHandler. */
object Session {
    @Volatile
    var userLid: Long? = null
}

/** User CRUD on TModeler. No Flutter code here. */
object UserRepo {

    private val index = IdIndex { id -> User.tms.iget(id) }

    private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    fun all(): List<User> = index.all()

    fun get(userLid: Long): User =
        User.tms.iget(userLid) ?: throw NgomaException("NOT_FOUND", "user $userLid")

    fun displayName(u: User): String =
        "${u.firstName_} ${u.lastName_}".trim().ifBlank { u.username_ }

    fun search(query: String, excludeLid: Long): List<User> =
        all().filter {
            it.lid() != excludeLid &&
                (query.isBlank() || displayName(it).contains(query, ignoreCase = true) ||
                    it.username_.contains(query, ignoreCase = true))
        }

    /** Finds a user by e-mail or username. */
    fun findByIdentifier(identifier: String): User? =
        all().firstOrNull {
            (it.email_.isNotBlank() && it.email_.equals(identifier, ignoreCase = true)) ||
                it.username_.equals(identifier, ignoreCase = true)
        }

    // TEST ONLY: SHA-256 without salt. Replace it before a real release.
    fun hashPassword(password: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(password.toByteArray())
            .joinToString("") { "%02x".format(it) }

    // TEST ONLY: a user with an empty passwordHash accepts any password.
    fun checkPassword(user: User, password: String): Boolean =
        user.passwordHash_.isBlank() || user.passwordHash_ == hashPassword(password)

    fun create(
        extId: String,
        uname: String,
        pw: String? = null,
        first: String = "",
        last: String = "",
        mail: String = ""
    ): User {
        val u = User().apply {
            userId_ = extId
            username_ = uname
            firstName_ = first
            lastName_ = last
            email_ = mail
            passwordHash_ = if (pw == null) "" else hashPassword(pw)
            accountStatus_ = "active"
            createdAt_ = now()
        }
        u.create()
        index.add(u.lid()!!)
        return u
    }

    fun register(fullName: String, email: String, password: String): User {
        val mail = email.trim()
        if (mail.isBlank() || password.isBlank()) {
            throw NgomaException("VALIDATION_FAILED", "e-mail or password is empty")
        }
        if (all().any { it.email_.equals(mail, ignoreCase = true) || it.username_.equals(mail, ignoreCase = true) }) {
            throw NgomaException("ACCOUNT_EMAIL_TAKEN", "this e-mail is already used")
        }
        val parts = fullName.trim().split(" ").filter { it.isNotBlank() }
        val first = parts.firstOrNull() ?: mail.substringBefore("@")
        val last = parts.drop(1).joinToString(" ")
        return create(UUID.randomUUID().toString(), mail, password, first, last, mail)
    }

    fun updateProfile(userLid: Long, first: String?, last: String?, mail: String?): User {
        val u = get(userLid)
        if (mail != null && mail.isNotBlank() && !mail.equals(u.email_, ignoreCase = true) &&
            all().any { it.lid() != userLid && it.email_.equals(mail, ignoreCase = true) }
        ) {
            throw NgomaException("ACCOUNT_EMAIL_TAKEN", "this e-mail is already used")
        }
        if (first != null) u.firstName_ = first
        if (last != null) u.lastName_ = last
        if (mail != null) u.email_ = mail.trim()
        u.updatedAt_ = now()
        u.update()
        return u
    }
}
