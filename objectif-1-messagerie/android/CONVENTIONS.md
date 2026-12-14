# TModeler bridge conventions (F1-16)

Work in progress, not a finished version. It may change.

## Layers
- `XxxRepo.kt`: TModeler CRUD and business rules. No Flutter code.
- `XxxHandler.kt`: channel wiring only. Reads arguments, calls the repo, maps results. No business rules.

## Ids
- Record ids are `Long`. Read them with `lid()`.
- Do not use `id_` (it crashed in testing).

## Read one record
- `Model.tms.iget(id)` returns the record, or `null` if it does not exist.

## Create, update, delete
- `record.create()`, `record.update()`, `record.idelete()`.
- `idelete()` returns 0 even when the delete succeeds. Check with `iget` if needed.

## Relations
Tested on device:
- One record (`ModelField`): assign it (`msg.creator_ = user`) and read it with `msg.creator_?.lid()`.
- Many records (`ListField`): `c.participants.add(user)` or `.remove(user)`, then `c.update()`. Read the ids with `c.participants.ids`. The result is still there after an app restart.
- `participants.ids` returned the ids with a minus sign (`-2` for the user whose `lid()` is 2). Use `abs()` to compare them with `lid()` (tested: participants [2, 4] matched users 2 and 4).

## Lists
- Do **not** use `ibuild()`: it throws a NullPointerException when the table has rows.
- Do **not** use `filter()` to list records: results were wrong after `update` and `delete`.
- Do **not** rely on `sub()` for pagination.
- Use `IdIndex` + `iget`, then filter, sort and paginate in Kotlin (`filter`, `sortedBy`, `drop`, `take`). Tested on device: lists stay correct after create, update and delete.

Limits of `IdIndex`:
- The first scan stops after 50 missing ids in a row. Records after a larger gap are not found.
- Every listing reads each record one by one, so it only suits small data sets.
- Records created or deleted outside the repo that owns the index must also update it.

## Messaging channel (`com.ngoma/messaging`)
- The mock bridge is the default. Run the native one with `flutter run --dart-define=NGOMA_NATIVE_MESSAGING=true`.
- Ids arrive from Dart as numbers. Read them as `call.argument<Number>("conversationId")?.toLong()`.
- Every call from `MessagingBridgeNative.invoke` also carries `scope`.
- `loadConversations`, `loadMoreConversations`, `loadMessages`, `loadMoreMessages`, `searchMessages`, `searchRecipients`, `loadOutbox` and `loadMoreOutbox` must return `{"items": [...], "hasMore": true|false}`. Anything else raises `MESSAGING_INVALID_RESPONSE`.

## Errors
Throw `NgomaException(code, message)`:

| Code | When |
|---|---|
| `NOT_FOUND` | The record does not exist |
| `FORBIDDEN` | The user is not allowed (for messages: not the author) |
| `VALIDATION_FAILED` | Invalid input, such as empty text |

## Author-only rule
Before editing or deleting a message, compare `message.creator_?.lid()` with the current user id.

## Threading
`BaseHandler` runs `handle()` on the main thread. This is acceptable only for small data sets. `IdIndex` is not thread-safe, so do not call it from several threads.

## Channel results
Return `null`, not `Unit`, for methods without a result.

## Adding a new module
1. Create `bridge/XxxRepo.kt` for CRUD and rules. Use `MessagingRepo.kt` as the example.
2. Give each listed model an index: `private val index = IdIndex { id -> Xxx.tms.iget(id) }`. Call `index.add` after `create()` and `index.remove` after `idelete()`.
3. Create `bridge/XxxHandler.kt`:

```kotlin
class XxxHandler : BaseHandler("com.ngoma/xxx") {
    override fun handle(method: String, args: Map<String, Any?>): Any? = when (method) {
        "loadXxx" -> XxxRepo.all().map { mapOf("id" to it.lid()) }
        else -> throw NgomaException("NOT_IMPLEMENTED")
    }
}
```

4. Register it in `MainActivity.configureFlutterEngine`: `XxxHandler().register(messenger)`.
5. Take the channel name, method names and map keys from the Dart bridge of the module. Do not guess them.

## Model review (F1-15)
Points for the team to decide. No model has been changed.
- `Media.createdAt` is a `TextField`; the other models with a date use `TimeField`.
- `Media.fileSize` is a `TextField`; a size is a number.
- `Post` has its own `FileField`, and `Media` also links files to a post. Chosen: `Media` (see "Posts module"). `Post.file` is not used.
- `Media.post` has no list on the `Post` side.
- `Message.messaging` points to a `Conversation`; the name `conversation` would be clearer.
- `Message`, `Comment` and `Post` have `deletedAt`. Decide between soft delete and `idelete()` (messaging uses `idelete()`). Posts use `idelete()`, comments use soft delete (see "Posts module").
- `Conversation` has no creator or owner. Solved with `ConversationMember.role` (see "Conversation state" below), without changing `Conversation`.
- `User.passwordHash` must never be sent to Flutter.
- Both sides of a relation are declared (for example `Message.creator` and `User.messages`). Whether TModeler keeps them in sync is not tested.
- `Note` is only an example model.

## Never commit
- `TmSmokeTest.kt`
- The `TmSmokeTest.run()` line in `NGomaApplication.kt`

## Conversation state (`ConversationMember`)

Model `models/ConversationMember.kt`: one row per (conversation, user). Mute, archive, pin, block and read state belong to one person, not to the conversation (when Alice archives a conversation, Bob still sees it).

Fields: `role` (`owner` or `member`), `muted`, `archived`, `pinned`, `blocked`, `markedUnread`, `lastReadMessageId`, `conversation`, `user`.

Rules (in `MessagingRepo`):
- `member(c, userLid)` finds the row or creates it, so conversations made before this model also work.
- Only a participant can change their own state (`FORBIDDEN` otherwise).
- Unread = messages from the other people whose id is bigger than `lastReadMessageId`. Message ids grow with time, so no date comparison is needed.
- The badge (`getUnreadCount`) counts every conversation except the archived ones. A conversation marked unread with no new message counts as 1.
- When one participant blocks a conversation, nobody can send in it (`FORBIDDEN`). Only the person who blocked sees it as blocked and can unblock it.
- The person who creates a group conversation (`createConversation`) is its `owner`: only the owner can rename or delete it. A private conversation has no owner.
- Reports are checked (`spam`, `harassment`, `fraud`, `inappropriate`, `other`) but not stored: there is no Report model.

Channel methods: `setMuted`, `setArchived`, `setPinned`, `setBlocked` (arguments `conversationId`, `value`), `markConversationRead`, `markConversationUnread`, `getUnreadCount`, `reportConversation`, `searchMessages`. The list (`loadConversations`) follows `archived` and `unreadOnly`, and shows pinned conversations first.

`BoolField` tested on the emulator: values are saved and read back after a restart.

## Replies and reactions (`MessageReply`, `MessageReaction`)

`Message` has no field for "answers that message" or for reactions, and TModeler cannot add a column to a table that already exists on the phones. So there are two new tables:
- `models/MessageReply.kt`: `message` (the reply) and `repliedTo` (the quoted message).
- `models/MessageReaction.kt`: `message`, `user` and `reactionKey`. One row per user and per message.

Rules (in `bridge/ReplyRepo.kt`):
- A reply quotes a message of the same conversation (`NOT_FOUND` otherwise). This is checked before the message is sent, so a wrong quote leaves nothing behind.
- One reaction per user and per message: reacting again replaces it, `key` null removes it. Tapping my own reaction sends null (done by Dart).
- A key is a name from `ReplyRepo.REACTION_KEYS` (`like`, `heart`, `laugh`, `wow`, `sad`, `fire`) or one emoji (`VALIDATION_FAILED` otherwise). The screen lets the user type any emoji.
- Only a participant can react, and nobody can react in a blocked conversation (`FORBIDDEN`).
- Deleting a message deletes its reactions and its own reply link. A reply that quoted it stays and shows "Message supprimé".

Channel: `sendMessage` takes `replyToId`, new method `reactToMessage` (`conversationId`, `messageId`, `key`). Each message sent to Dart has `replyToId`, `replyTo` (`id`, `senderLabel`, `preview`) and `reactions` (`key`, `count`, `isMine`). Features `reply` and `react` are on.

Deleted account: the conversation stays and its title is "Compte supprimé" (`MessagingRepo.DELETED_ACCOUNT`). Relations are read with `.get()?.`, so messages of a deleted user do not break the list.

## Account module (login and session)

Channel: `com.ngoma/account`. Events: `com.ngoma/account/events` (the handler emits `"session"` when the session changes).

Files (in `bridge/`):
- `AccountHandler.kt`: channel wiring. Methods: `restoreSession`, `getSessionSnapshot`, `login`, `logout`, `register`, `requestOtp`, `updateProfile`.
- `UserRepo.kt`: all User rules (get, all, search, findByIdentifier, checkPassword, register, updateProfile, displayName).
- `Session.userLid`: the logged-in user. `MessagingRepo.currentUserLid()` reads it and falls back to a temporary "me" user when nobody is logged in.

Rules:
- Login finds the user by e-mail or username (case-insensitive).
- Passwords are stored as salted PBKDF2 (SHA-256) in `passwordHash`: `pbkdf2$<iterations>$<salt>$<hash>`. Needs Android 8+. An older unsalted hash is replaced at the first login. A user with an empty `passwordHash` cannot log in.
- Errors use `NgomaException` codes: `ACCOUNT_INVALID_CREDENTIALS`, `ACCOUNT_EMAIL_TAKEN`, `VALIDATION_FAILED`, `FORBIDDEN`.
- Every account call returns the whole session snapshot: `status`, `user`, `destination`, `access`.
- `phone`, `city`, `address`, `dob` and `gender` are empty because the User model has no such fields.
- The OTP code is not checked (test only).
- The phone number sent by the sign-up form is dropped for the same reason (it is not saved).

Switch: the native account bridge is used only with `--dart-define=NGOMA_NATIVE_ACCOUNT=true`. The default is still the mock, so other modules are not affected.

Known limits:
- The Profile and People screens use `usersBridgeProvider` (`UsersBridge` in `social_bridge.dart`), which is still a mock. Profile update and delete account from those screens do not reach Kotlin yet.
- Not done: account delete, services, KYC, addresses.

## Posts module (`VideoBridge`, publications, likes, comments)

Channel: `com.ngoma/posts`. No event channel: Dart loads everything again after each change.

Files:
- `bridge/PostRepo.kt`: all rules for Post, Like, Comment, CommentLike and Media.
- `bridge/PostHandler.kt`: methods `loadAll`, `publish`, `editPost`, `removePost`, `toggleLike`, `addComment`, `editComment`, `removeComment`, `toggleCommentLike`.
- `models/CommentLike.kt`: new model. `Like` only points to a Post, and TModeler cannot add a column to a table that already exists on the phones.
- `lib/core/platform/social/social_bridge_native.dart`: `VideoBridgeNative`.

Rules:
- Only the author can edit or delete a post or a comment (`FORBIDDEN`).
- A post needs a caption or a media (`VALIDATION_FAILED`).
- The photo or video stays on the phone. `Media.mediaUrl` keeps its path, `Media.mediaType` is `image` or `video` (from the file extension).
- Deleting a post deletes its likes, comments, comment likes and media (`idelete()`).
- Deleting a comment is a soft delete: the text is erased and `deletedAt` is set, so its replies keep their place.
- A reply to a reply is attached to the first comment (the screen shows one level).
- A like is a toggle: one like per user and per post or comment.
- "Edited" means `updatedAt` is set. `TimeField.get()` returns `null` when the date is empty (the `_` property throws).
- The `_` property is `get()!!`: it throws a `NullPointerException` when the field is empty, also for a relation (`ModelField`). A first-level comment has no `parentComment`, so relations are read with `.get()?.` (for example `c.parentComment.get()?.lid()`), never `c.parentComment_?.lid()`.

Why a cache in Dart: `VideoBridge` reads are synchronous (`feed()` returns a list), but a channel answers later. `VideoBridgeNative` keeps a copy, returns it at once, and calls `notifyListeners()` after each reload. `publish()` must return the post at once: it is shown with a temporary negative id until Kotlin has saved it.

## Users module (Dart side)

Kotlin side: `UsersHandler` on `com.ngoma/users` (PR #16 and #17), methods `me`, `users`, `user`, `updateMyProfile`, `deleteAccount`. Never sends `passwordHash`.

Dart side: `UsersBridgeNative` in `social_bridge_native.dart`. It keeps a copy of `me` and `users`, like `VideoBridgeNative`.
- `updateMyProfile` changes the copy at once, sends the change to Kotlin, then loads again.
- `deleteAccount` waits for Kotlin. Kotlin then closes the session (`AccountHandler.clearSession`).
- Not logged in: `me` answers `FORBIDDEN`, and the bridge keeps an empty user (id `-1`).

Switches (the mock is still the default):

```
flutter run --dart-define=NGOMA_NATIVE_ACCOUNT=true --dart-define=NGOMA_NATIVE_USERS=true --dart-define=NGOMA_NATIVE_POSTS=true
```

The native bridges are made again when the logged-in user changes.
