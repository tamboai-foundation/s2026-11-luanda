# Integration tests (F1-16)

Work in progress. Written from what was checked on one phone (Samsung SM-A055F). Not a full test plan.

Run with the native bridges:

```
flutter run --dart-define=NGOMA_NATIVE_MESSAGING=true --dart-define=NGOMA_NATIVE_ACCOUNT=true
```

## Passed

| Area | What was checked | How |
|---|---|---|
| Messages | Send a message, edit it, delete it for everyone | Phone |
| Messages | Only the author sees edit and delete on a message | Phone |
| Messages | Messages are still there after closing and reopening the app | Phone |
| Conversation | Create, update, delete (the messages are deleted too) | Kotlin test, log |
| Relations | `participants` add and remove, kept after a restart | Kotlin test, log |
| Conversation | Start a direct conversation with a user. Opening it again opens the same one | Phone and log |
| Conversation | A direct conversation shows the other user's name | Phone and log |
| Conversation | The list shows only the logged-in user's own conversations (alice and carol) | Phone |
| Account | Login with a user, logout | Phone |
| Account | A wrong login is rejected | Phone |
| Account | The session stays after closing and reopening the app | Phone |
| Account | Register, then login again with the same e-mail and password | Phone |
| Account | Login with an old account after the password hash change, a wrong password is rejected | Phone |
| Account | Password is a salted hash, an old hash is upgraded at login, an empty hash cannot log in | Kotlin test, log |
| Account | Profile update is saved in the database (name still changed after a restart) | Kotlin test, log |
| Conversation | Unread badge, mark read, mark unread, "Unread" filter | Emulator |
| Conversation | Pin (goes to the top), mute, archive (moves to Archived), unarchive | Emulator |
| Conversation | Search in a conversation, report a conversation | Emulator |
| Conversation | Block: nobody can send, the one who blocked can unblock | Emulator |
| Conversation | States are per user: archived, pinned and blocked for alice, not for bob | Emulator and database |
| Conversation | States are still there after a restart (`BoolField` read back) | Emulator and database |
| Posts | Publish a text post and a photo post, edit the caption ("edited"), delete a post with its comments | Emulator |
| Posts | Like and unlike a post, like a comment | Emulator |
| Posts | Comment, reply, edit and delete a comment (shown as deleted) | Emulator |
| Posts | Another user sees the posts but has no edit or delete buttons on them | Emulator |
| Posts | Everything is still there after a restart | Emulator |
| Users | Profile and post author names show the logged-in user | Emulator |
| Users | Profile update kept after a restart, account delete goes back to login, the deleted user's posts do not break the feed | Emulator and database |
| Replies | Reply to a message: the quote shows above it, tapping it scrolls to the message, still there after a restart | Emulator and database |
| Replies | The quoted message is deleted: the reply stays and its quote shows "Message supprimé" | Emulator |
| Reactions | React with an emoji, tap my reaction to remove it, choose another one to replace it | Emulator and database |

## Failed

| Area | What happened | Reason |
|---|---|---|
| Profile | The name changed on the Profile screen goes back to the old one after a restart | The Profile screen uses `usersBridgeProvider` (still a mock). Nothing reaches Kotlin |

## Not tested or not built

- Account delete (the button uses the mock Users bridge)
- Whether the sign-up code (OTP) is checked
- Sign-up phone number: the app sends it, but it is not saved (the User model has no phone field)
- Services, KYC, addresses
- People screen search, profile update and account delete from the app (Kotlin side: `UsersHandler`, PR #16 and #17)
- Groups, delete for me
- Forward a message
- Conversation title "Compte supprimé" after the other person deletes their account (code done, not tested on the emulator)
- Starting a new conversation by a user who is not logged in
- Other phones and Android versions
