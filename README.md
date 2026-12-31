# moi-cafebazaar-billing

### 0.5.0 · Server-bound orders

Use `(cafebazaar-billing/purchase-for serial payload)` with a fresh, unpredictable order reference issued by your backend after a user selects the displayed offer. Use 16–128 ASCII letters, digits, hyphens or underscores. Keep personal information and secrets out of the reference. The adapter checks the returned payload for new checkouts. The ordinary `purchase` command still creates its own random identifier.

The `owned` event carries the store token on checkout and restore. Verify it on your server and match the returned `developerPayload` to the stored order, account, app and product before granting access. Treat unexplained receipts as pending review. Use a unique receipt ledger to make retries safe. Existing calls to `purchase` and `refresh` need no changes when upgrading from 0.4.0.

One-time Café Bazaar purchases, localized prices and inventory restoration with Poolakey.

**0.5.0** for moi 2.3.0 · [API reference](#public-api) · [Registry](https://moi-meta.github.io/moi-registry/?package=moi-cafebazaar-billing@0.5.0) · [For moi 2.0–2.2](https://github.com/moi-meta/moi-cafebazaar-billing/tree/v0.3.0) · [For moi 1.1](https://github.com/moi-meta/moi-cafebazaar-billing/tree/v0.2.0)

Add a non-consumable Café Bazaar purchase to a [moi](https://github.com/moi-meta/moi) Android app. This independent plugin uses [Poolakey 2.3.0](https://github.com/cafebazaar/Poolakey/releases/tag/2.3.0) for inventory, prices and checkout. Version 0.5.0 supports moi 2.3.0, Android API 26 or higher, arm64-v8a and x86_64.

## Install

1. Copy the [example](example/) into a clean directory. Set the application ID and product ID to those registered in Bazaar. Set `MOI_PUBLIC_BAZAAR_PUBLIC_KEY` to the app’s base64 RSA public key from Pishkhan’s in-app billing page. Only public values belong in the APK.
2. Approve only the exact Maven group `com.github.cafebazaar.Poolakey` at `https://jitpack.io` in the project’s `androidRepositories`, as shown in [moi.json](example/moi.json).
3. From the example directory, install the signed registry release.

```sh
moi add moi-cafebazaar-billing@0.5.0 --flavor bazaar --registry https://moi-meta.github.io/moi-registry/registry-sdk2.json
moi check . --target arm64-v8a --flavor bazaar
moi build . --target arm64-v8a --flavor bazaar --release --write-lock
# Review the resolved compile and runtime graphs and hashes.
moi build . --target arm64-v8a --flavor bazaar --release --offline
```

Repeat the build steps with `x86_64` for an emulator. Commit the pins and locks. [Sign the APK](https://github.com/moi-meta/moi/blob/v2.3.0/docs/distribution.md) before installation. Use a separate flavor per store.

## Use a session

```scheme
(import moi-cafebazaar-billing:billing)

(billing/session :store product public-key request page)
```

Pass a stable UI element as `page`. The [native service](https://github.com/moi-meta/moi/blob/v2.3.0/docs/native-views.md) attaches to that element, with no extra layout, input or accessibility node. Keep the owner mounted for the entire session. Removing it closes the provider. Use a fresh key when changing the product or public key. One session supports a single non-consumable product. Subscriptions and consumables are outside this API.

**Migrating from 0.3.0.** Wrap the existing screen with `billing/session` and remove the old stack child. Change the reducer pattern from `(native-view key kind data width height)` to `(native-service key kind data)`. Billing no longer receives size events. Existing commands and store payloads are unchanged. This release requires moi 2.3.0 or newer in the 2.x series.

The first mount and each resume query inventory. The first render never replays a restored command. Put `(billing/refresh 1)` into model state to restore purchases manually. Once the buyer sees a price and chooses to pay, pass `(billing/purchase 2)`. Increase the positive integer across both operations and wait for each result. The [example reducer](example/main.moi) displays status and never displays tokens.

Handle `(native-service key kind data)` events in the app. Kinds and data are strings.

| Kind | Data | Handling |
| --- | --- | --- |
| `unowned` | Product ID | Inventory had no verified purchase for this product. Wait for the offer. |
| `available` | Localized price | Show the exact price and enable checkout. |
| `owned` | Purchase token | Reconcile the purchase, including a restored purchase. |
| `cancelled` | Product ID | The user closed checkout. Inventory refreshes. |
| `error` | Reason code | Offer retry. Keep the last confirmed state on connection failure. |

Poolakey verifies signatures using its enabled local security check. The adapter checks package name, SKU, purchased state and a nonempty token. A fresh checkout also requires a matching random payload. A platform fragment routes both AndroidX result contracts through the existing SDL activity. It drops stale results on disposal. A 30-second timeout bounds pending operations while the app is active. Time spent in the external checkout is excluded.

Use server verification for durable entitlements and revocations. Events can repeat or be lost. Reconcile inventory on return, keep unknown ownership separate from confirmed absence and never log tokens. The plugin stores no entitlement and never consumes a purchase. Test real transactions, interrupted checkout and restore with a registered app and test account before distribution.

## Dependencies and permissions

The MIT license covers the adapter. Poolakey is an [Apache-2.0 dependency](https://github.com/cafebazaar/Poolakey/tree/2.3.0) resolved by Gradle with AndroidX and Kotlin. The plugin ZIP contains source and metadata. Poolakey’s [manifest](https://github.com/cafebazaar/Poolakey/blob/2.3.0/poolakey/src/main/AndroidManifest.xml) adds `com.farsitel.bazaar.permission.PAY_THROUGH_BAZAAR`, package visibility for Bazaar and Bazaar TV, and its exported billing receiver. Inspect the merged manifest and review the store’s data policies. Advertising is a separate package.

## Tests

Run `scheme --libdirs "src;../moi/scheme" --script tests/check.ss` with Chez on Windows. Use a colon between directories on Unix. Append paths to the Android lock files to check both classpaths. Run the sample without Bazaar installed to check failure, restore and resume behavior.

[Probe.java](tests/Probe.java) exercises receipt matching and both result contracts without a store account. In a disposable copy, place it next to `Checkout.java`, add its path to both target source arrays and replace the provider class with `org.moi.cafebazaarbilling.Probe`. Publish that copy to a temporary directory, add its local ZIP to a fresh example and build as above. Cancel the two Android file pickers with Back. The screen should read `PASS-probe`. The probe does not read files or submit payments. Never distribute a probe build.

## Public API

See the [registry reference](https://moi-meta.github.io/moi-registry/?package=moi-cafebazaar-billing@0.5.0) for parameters, return values and examples. For local help use `moi api list moi-cafebazaar-billing`.

### `moi-cafebazaar-billing`

`(import moi-cafebazaar-billing:cafebazaar-billing)`

| Call | Purpose |
| --- | --- |
| `(cafebazaar-billing/purchase-for serial payload)` | Request checkout with the server-issued order reference after showing the offer. Use a new serial and reference for every attempt. |
| `(cafebazaar-billing/purchase serial)` | Request checkout in response to a user action after showing the available price. Advance the request serial. |
| `(cafebazaar-billing/refresh serial)` | Query ownership and localized price. Increase the positive serial across all requests to this session. |
| `(cafebazaar-billing/session key product public-key action owner)` | Attach billing for one non-consumable product to a stable owner. Change the key when switching products or public keys. |
