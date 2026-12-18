package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.User
import ai.tambo.tmodeler.ms.ext.iget
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** The logged-in user of the app. Set by AccountHandler. */
object Session {
    @Volatile
    var userLid: Long? = null
}

/** User CRUD on TModeler. No Flutter code here. */
object UserRepo {

    private val index = IdIndex { id -> User.tms.iget(id) }

    private const val PREFIX = "pbkdf2"
    private const val ITERATIONS = 120_000

    private fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    /** Lists all active real users (excludes deleted accounts and the internal "local-me" fallback). */
    fun all(): List<User> = index.all().filter { it.accountStatus_ != "deleted" && it.userId_ != "local-me"}

    fun get(userLid: Long): User {
        val u = User.tms.iget(userLid) ?: throw NgomaException("NOT_FOUND", "user $userLid")
        if (u.accountStatus_ == "deleted") {
            throw NgomaException("NOT_FOUND", "user $userLid")
        }
        return u
    }
        

    fun displayName(u: User): String =
        "${u.firstName_} ${u.lastName_}".trim().ifBlank { u.username_ }

    fun search(query: String, excludeLid: Long): List<User> =
        all().filter {
            it.lid() != excludeLid &&
                (query.isBlank() || displayName(it).contains(query, ignoreCase = true) ||
                    it.username_.contains(query, ignoreCase = true))
        }

    /** Extracts digits only so "+237 690 00 00 01" and "690000001" match reliably. */
    private fun normalizePhone(raw: String): String =
        raw.filter { it.isDigit() }

    /** Finds an active user by e-mail, phone number (with or without country code/spaces) or username. */
    fun findByIdentifier(identifier: String): User? {
        val cleanId = identifier.trim()
        val idDigits = normalizePhone(cleanId)
        return all().firstOrNull { u ->
            val userDigits = normalizePhone(u.phone_)
            (u.email_.isNotBlank() && u.email_.equals(cleanId, ignoreCase = true)) ||
                u.username_.equals(cleanId, ignoreCase = true) ||
                (u.phone_.isNotBlank() && (
                    u.phone_ == cleanId ||
                    (idDigits.length >= 8 && userDigits.endsWith(idDigits)) ||
                    (userDigits.length >= 8 && idDigits.endsWith(userDigits))
            ))
        }
    }

    // ---------- Password ----------
    // Stored in passwordHash_ as "pbkdf2$<iterations>$<salt hex>$<hash hex>" (PBKDF2 with SHA-256, needs Android 8+).
    // Older users have an unsalted SHA-256 hex (64 characters): they still log in and are upgraded at login.
    // A user with an empty passwordHash cannot log in.

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun unhex(text: String): ByteArray =
        ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun pbkdf2(password: String, salt: ByteArray, iterations: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256))
            .encoded

    private fun legacyHash(password: String): String =
        hex(MessageDigest.getInstance("SHA-256").digest(password.toByteArray()))

    fun hashPassword(password: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return listOf(PREFIX, ITERATIONS.toString(), hex(salt), hex(pbkdf2(password, salt, ITERATIONS)))
            .joinToString("$")
    }

    fun needsRehash(user: User): Boolean = !user.passwordHash_.startsWith("$PREFIX$")

    fun checkPassword(user: User, password: String): Boolean {
        val stored = user.passwordHash_
        if (stored.isBlank()) return false
        if (!stored.startsWith("$PREFIX$")) {
            return MessageDigest.isEqual(stored.toByteArray(), legacyHash(password).toByteArray())
        }
        return runCatching {
            val parts = stored.split("$")
            if (parts.size != 4) return false
            val expected = unhex(parts[3])
            val actual = pbkdf2(password, unhex(parts[2]), parts[1].toInt())
            MessageDigest.isEqual(expected, actual)
        }.getOrDefault(false)
    }

    fun setPassword(userLid: Long, password: String): User {
        if (password.isBlank()) throw NgomaException("VALIDATION_FAILED", "password is empty")
        val u = get(userLid)
        u.passwordHash_ = hashPassword(password)
        u.updatedAt_ = now()
        u.update()
        return u
    }

    // ---------- Create / update ----------
    fun create(
        extId: String,
        uname: String,
        pw: String? = null,
        first: String = "",
        last: String = "",
        mail: String = "",
        phone: String = ""
    ): User {
        val u = User().apply {
            userId_ = extId
            username_ = uname
            firstName_ = first
            lastName_ = last
            email_ = mail
            phone_ = phone
            passwordHash_ = if (pw == null) "" else hashPassword(pw)
            accountStatus_ = "active"
            createdAt_ = now()
        }
        u.create()
        index.add(u.lid()!!)
        return u
    }

    /** Registers a user after checking that e-mail and phone number are unique. */
    fun register(fullName: String, email: String, password: String, phone: String = ""): User {
        val mail = email.trim()
        val cleanPhone = phone.trim()
        if (mail.isBlank() || password.isBlank()) {
            throw NgomaException("VALIDATION_FAILED", "e-mail or password is empty")
        }
        if (all().any { it.email_.equals(mail, ignoreCase = true) || it.username_.equals(mail, ignoreCase = true) }) {
            throw NgomaException("ACCOUNT_EMAIL_TAKEN", "this e-mail is already used")
        }
        if (cleanPhone.isNotBlank() && all().any { it.phone_ == cleanPhone }) {
            throw NgomaException("ACCOUNT_PHONE_TAKEN", "this phone number is already used")
        }
        val parts = fullName.trim().split(" ").filter { it.isNotBlank() }
        val first = parts.firstOrNull() ?: mail.substringBefore("@")
        val last = parts.drop(1).joinToString(" ")
        return create(UUID.randomUUID().toString(), mail, password, first, last, mail, cleanPhone)
    }

    fun updateProfile(userLid: Long, first: String?, last: String?, mail: String?, phone: String? = null): User {
        val u = get(userLid)
        if (mail != null && mail.isNotBlank() && !mail.equals(u.email_, ignoreCase = true) &&
            all().any { it.lid() != userLid && it.email_.equals(mail, ignoreCase = true) }
        ) {
            throw NgomaException("ACCOUNT_EMAIL_TAKEN", "this e-mail is already used")
        }
        // Only check uniqueness if a new non-empty phone number is provided.
        if (phone != null && phone.isNotBlank() && phone.trim() != u.phone_ &&
            all().any { it.lid() != userLid && it.phone_ == phone.trim() }
        ) {
            throw NgomaException("ACCOUNT_PHONE_TAKEN", "this phone number is already used")
        }
        if (first != null) u.firstName_ = first
        if (last != null) u.lastName_ = last
        if (mail != null) u.email_ = mail.trim()
        if (phone != null) u.phone_ = phone.trim()
        u.updatedAt_ = now()
        u.update()
        return u
    }

    fun searchProfiles(query: String, meLid: Long?): List<User> {
        val q = query.trim()
        return all()
            .filter { u ->
                q.isEmpty() || 
                displayName(u).contains(q, ignoreCase = true) ||
                u.username_.contains(q, ignoreCase = true) ||
                u.bio_.contains(q, ignoreCase = true)
            }
            .sortedBy { u -> if (u.lid() == meLid) 0 else 1}
    }

    fun updateBioProfile(userLid: Long, name: String?, bio: String?): User {
        val u = get(userLid)
        if (name != null) {
            val trimmed = name.trim()
            if (trimmed.isBlank()) {
                throw NgomaException("VALIDATION_FAILED", "name is empty")
            }
            val parts = trimmed.split(Regex("\\s+"))
            u.firstName_ = parts.first()
            u.lastName_ = parts.drop(1).joinToString(" ")
        }

        if (bio != null) {
            u.bio_ = bio.trim()
        }
        u.updatedAt_ = now()
        u.update()
        return u
    }

    fun deleteUser(userLid: Long) {
        val u = get(userLid)
        u.accountStatus_ = "deleted"
        u.updatedAt_ = now()
        u.update()
        u.idelete()
        index.remove(userLid)
    }

    // ---------- Registration OTP ----------
    // Stores pending 6-digit sign-up codes in memory with a 5-minute expiration.
    private data class PendingOtp(val code: String, val expiresAtMs: Long)

    private const val OTP_TTL_MS = 5 * 60 * 1000L
    private val pendingOtps = java.util.concurrent.ConcurrentHashMap<String, PendingOtp>()

    /**
     * Generates and stores a 6-digit OTP for [email] after validating format and uniqueness.
     * Returns the generated code so the caller can deliver or log it.
     */
     fun issueRegistrationOtp(email: String): String {
        val mail = email.trim()
        if (mail.isBlank() || !mail.contains("@")) {
            throw NgomaException("VALIDATION_FAILED", "invalid e-mail address")
        }

        if (all().any { it.email_.equals(mail, ignoreCase = true) || it.username_.equals(mail, ignoreCase = true) }) {
            throw NgomaException("ACCOUNT_EMAIL_TAKEN", "this e-mail is already used")
        }
        val code = "%06d".format(SecureRandom().nextInt(1_000_000))
        pendingOtps[mail.lowercase()] = PendingOtp(code, System.currentTimeMillis() + OTP_TTL_MS)
        return code
     }

     /** Verifies and consumes the pending OTP for [email]. Throws on missing, expired or wrong code. */
     fun verifyRegistrationOtp(email: String, code: String) {
        val key = email.trim().lowercase()
        val cleanCode = code.trim()
        if (cleanCode.isBlank()) {
            throw NgomaException("VALIDATION_FAILED", "verification code is empty")
        }
        val entry = pendingOtps[key]
            ?: throw NgomaException("ACCOUNT_OTP_INVALID", "no verification code requested for this e-mail")
        if (System.currentTimeMillis() > entry.expiresAtMs) {
            pendingOtps.remove(key)
            throw NgomaException("ACCOUNT_OTP_EXPIRES", "verification code has expired")
        }
        // Constant-time comparison to avoid timing leaks.
        if (!MessageDigest.isEqual(entry.code.toByteArray(), cleanCode.toByteArray())) {
            throw NgomaException("ACCOUNT_OTP_INVALID", "wrong verification code")
        }
        pendingOtps.remove(key)
     }
}
