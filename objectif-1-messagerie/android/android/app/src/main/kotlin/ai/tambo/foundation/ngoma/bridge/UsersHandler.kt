package ai.tambo.foundation.ngoma.bridge

import ai.tambo.foundation.ngoma.models.User

/** Channel wiring for com.ngoma/users. Rules live in UserRepo. */
class UsersHandler(
    private val onAccountDeleted: (Long) -> Unit = {}
) : BaseHandler("com.ngoma/users") {

    override fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "me" -> getMe()
        "users" -> listUsers(args)
        "user" -> getUser(args)
        "updateMyProfile" -> updateMyProfile(args)
        "deleteAccount" -> deleteAccount()
        else -> throw NgomaException("NOT_IMPLEMENTED")
    }

    private fun getMe(): Map<String, Any?> {
        val me = Session.userLid ?: throw NgomaException("FORBIDDEN", "not logged in")
        return userMap(UserRepo.get(me))
    }

    private fun listUsers(args: Map<String, Any?>): List<Map<String, Any?>> {
        val query = (args["query"] as? String).orEmpty()
        return UserRepo.searchProfiles(query, Session.userLid).map {userMap(it)}
    }

    private fun getUser(args: Map<String, Any?>): Map<String, Any?>? {
        val id = (args["id"] as? Number)?.toLong()
            ?: throw NgomaException("VALIDATION_FAILED", "missing id")
        val u = runCatching { UserRepo.get(id) }.getOrNull() ?: return null
        return userMap(u)
    }

    private fun updateMyProfile(args: Map<String, Any?>): Map<String, Any?> {
        val me = Session.userLid ?: throw NgomaException("FORBIDDEN", "not logged in")
        val updated = UserRepo.updateBioProfile(
            me,
            args["name"] as? String,
            args["bio"]  as? String
        )
        return userMap(updated)
    }

    private fun deleteAccount(): Any? {
        val me = Session.userLid ?: throw NgomaException("FORBIDDEN", "not logged in")
        UserRepo.deleteUser(me)
        onAccountDeleted(me)
        return null
    }

    private fun userMap(u: User): Map<String, Any?> = mapOf(
        "id" to u.lid(),
        "name" to UserRepo.displayName(u),
        "bio" to u.bio_,
        "joinedAt" to runCatching { u.createdAt_?.toString() }.getOrNull()    
    )
}