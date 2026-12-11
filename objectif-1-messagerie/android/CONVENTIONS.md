# TModeler bridge conventions (F1-16)

Draft. Items marked **(to verify)** have not been confirmed on a device yet.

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

## Never commit
- `TmSmokeTest.kt`
- The `TmSmokeTest.run()` line in `NGomaApplication.kt`
