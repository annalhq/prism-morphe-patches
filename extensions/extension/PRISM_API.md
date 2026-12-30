# Prism capture API

This contract was checked against Prism `main` at `505d8501c232f1c556cb21438247be58f74377be`. The Android integration supports pairing, an authenticated connection check, and capture from the inline **Save to Prism** action. [Prism source](https://github.com/annalhq/prism/tree/505d8501c232f1c556cb21438247be58f74377be)

## From X to the library

The browser extension finds the post's status link, drops its query and fragment, and opens a social capture form with a blank title. The user supplies a title before sending. The extension queues the complete command in browser storage under the paired connection ID. It reuses the operation ID and payload when retrying network or server failures, retries on an alarm about 30 seconds later, and reports terminal 4xx responses to the tab. A queue acknowledgement precedes the server result. [Post link extraction](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/extensions/shared/src/twitter/layout.ts) · [Capture form](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/extensions/shared/src/capture-form.ts) · [Extension outbox](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/extensions/shared/src/background.ts)

Send `POST /api/v1/extension/bookmarks` with `Authorization: Bearer <extension token>` and `Content-Type: application/json`. The body limit is 1 MiB. The following JSON is a minimal social capture.

```json
{
  "protocolVersion": 1,
  "operationId": "b07f8208-23c2-480f-aba5-09cbbbdbb604",
  "command": {
    "type": "extension.bookmark.create",
    "id": "4e80024d-393b-4899-8c45-c6b88c9945e3",
    "kind": "social",
    "title": "A title for the post",
    "url": "https://x.com/example/status/20",
    "tagIds": []
  }
}
```

`operationId` and `command.id` are distinct UUIDs. `title` is required and limited to 500 characters. The inline action supplies `Post by @handle on X` and `https://x.com/{handle}/status/{id}` when the author handle is available. Its fallback is `Post on X` and `https://x.com/i/status/{id}`. It sends an empty `tagIds` array. [Bookmark route](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/routes/api/v1/extension/bookmarks/%2Bserver.ts) · [Command validation](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/lib/domain/validation.ts)

| HTTP | Result | Body |
| --- | --- | --- |
| `200` | `accepted` | `protocolVersion`, `operationId`, `status`, and a `frame` containing `protocolVersion`, `operationId`, decimal-string `seq`, and `changes` |
| `200` | `already_exists` | `protocolVersion`, `operationId`, `status`, and the existing `bookmark` projection |
| `409` | `rejected` | `protocolVersion`, `operationId`, `status`, and `error` with `code`, `message`, and optional `id`, `existingId`, or `currentRevision` |
| Route error | HTTP status such as `400`, `401`, `403`, `413`, or `415` | Prism errors provide `code`, `message`, and `requestId`. A gateway can return a body in a different format. |

After authenticating the owner, Prism validates the command, locks the vault, and executes the write in a transaction. It stores the entity, bookmark, and any associated changes, then stores a receipt under the operation ID. Replaying the same payload returns that receipt. Reusing the operation ID with another payload yields `operation_id_reused`. Duplicate detection compares normalized URLs for active bookmarks. Different permalink forms for the same numeric post ID can therefore produce separate bookmarks. A duplicate extension save that includes a description or a highlight can append to the existing bookmark and return `accepted`. The basic Android request omits those fields and surfaces duplicates as `already_exists`. [Command transaction](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/lib/server/vault/commands.ts) · [Operation receipts](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/lib/server/vault/receipts.ts) · [URL normalization](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/lib/domain/urls.ts)

The command also accepts `newTags` entries with a UUID and name, a `person` reference with an existing ID, a description of up to 10,000 characters, and a selected-text `highlight` with optional surrounding context. Prism applies the selected tags, adds a manual person association when supplied, and automatically adds the `tweets` tag for a recognized post URL. Space assignment and Markdown notes are separate from this capture command. The server fetches post text, media, and author details separately when an authenticated reader requests `GET /api/v1/tweets/{id}` for a rich preview. [Command schema](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/lib/domain/contracts.ts) · [Automatic tweet tagging](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/lib/server/vault/tweets.ts) · [Tweet preview route](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/routes/api/v1/tweets/%5Bid%5D/%2Bserver.ts)

## Pairing and credentials

The owner generates a one-time code in Account with a 5-, 15-, or 60-minute lifetime. The browser reads the origin embedded in the code and sends `POST /api/v1/extension/pair` with JSON containing the code and optional `name` and `browser`. The server returns `token` and `connectionId`, then rejects repeated or expired redemption with HTTP `410`. The current browser field supports Chrome and Firefox and defaults to Firefox. The optional connection name provides a display label for an Android pairing. The existing endpoints support basic Android capture. [Pairing route](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/routes/api/v1/extension/pair/%2Bserver.ts) · [Token lifecycle](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/lib/server/extension-auth.ts)

Prism issues a token with catalog-read and bookmark-create scopes and no scheduled expiry. The owner can revoke the connection from Account, which invalidates the token on the server. An invalid, expired, or revoked token returns HTTP `401`. `GET /api/v1/extension/catalog` is an authenticated read for testing the connection. Browser disconnect removes its local credentials. [Account connections](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/routes/api/v1/account/extensions/%2Bserver.ts) · [Catalog route](https://github.com/annalhq/prism/blob/505d8501c232f1c556cb21438247be58f74377be/frontend/src/routes/api/v1/extension/catalog/%2Bserver.ts)

On Android, `PrismConnectionClient.pairingOrigin` previews the instance URL from a `prism1.<encoded origin>.<secret>` code without making a request. `pair` sends the code to that instance with the display name **Prism for NewX**. `testConnection` sends a bearer-authenticated `GET` to the same instance, validates the catalog response, and discards the catalog data.

`PrismConnectionStore` saves the instance origin, connection ID, and token as one authenticated ciphertext using a dedicated Android Keystore AES-GCM key. It writes the encrypted record atomically in NewX's credential-protected no-backup directory. `load` returns the local pairing or `null` when none is saved. A missing key or damaged record fails the read. `clear` removes the local key and record. Account revocation in Prism invalidates the server token. Pairing and local reset are available under **Piko Settings → Prism → Connection**. [Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [Android Auto Backup](https://developer.android.com/identity/data/autobackup)

Both clients use dedicated OkHttp instances with cookies, authentication fallback, and redirects disabled. They use the platform's TLS validation and accept an HTTPS origin or the loopback HTTP origin allowed by Prism pairing, subject to Android's cleartext policy. The inline action reads the connection and sends the request on a background thread. Repeated taps on the same post share a single in-flight save. NewX shows a saved confirmation after Prism confirms the operation. A retry starts a new operation and relies on Prism’s normalized-URL duplicate detection if the earlier save already reached the server.

Run the mock tests with `./gradlew :extensions:extension:testDebugUnitTest`.
