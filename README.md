# Coins

Coins is a prototype for giving people virtual €1 tokens without requiring a bank account or a data connection for ordinary transfers. A donor issues signed tokens on an Android phone, holders pass them to other nearby phones over Bluetooth, and the current holder explicitly redeems a token online when conversion is needed.

This repository currently implements the token, custody, Bluetooth, wallet-policy, and redemption-registry prototype. It does **not** implement a payment provider, fiat payout, donor withdrawal/redistribution, or a distributed ledger.

## Roles and flow

### Donor

1. Register a redemption URL in the app. Open **Settings** to copy the donor holder ID and public key.
2. Provision that public key in the redemption service's `COINS_DONOR_KEYS` setting. The service rejects tokens from unprovisioned donors.
3. Issue up to 50 current active tokens on the phone. Each token has an immutable random UUID, a signed donor identity and redemption endpoint, and a geographical zone. The default zone radius is 25,000 metres.
4. Give tokens to another phone over Bluetooth. Sending reduces the sender's current holding; it does not destroy the token or redeem it.

The 50-token rule applies to current active holdings on each phone, not to the lifetime number of tokens a donor has issued. Issuance and receipt use Room transactions so concurrent local operations cannot exceed the limit unnoticed.

### Holder / receiver

1. Open **Receive Coins** and start the receiver. The app uses pairing-free insecure RFCOMM; it does not ask the user to pair the phones in the app.
2. The sender scans for and selects the receiver. Both phones perform a fresh signed challenge/response handshake. The first key seen for a holder is trusted on first use (TOFU); a different key for that holder is rejected later.
3. The sender selects tokens. Each token receives a new signed, hash-linked custody record addressed to the receiver's holder key.
4. The receiver verifies the issuer signature, every custody signature, the hash chain, the current holder, its own GPS position, the duplicate/extension rules, and the 50-token limit. It commits the token to Room **before** sending the ACK.
5. After the ACK, the sender marks its local copy as sent. Batch items are sent sequentially. The connection is then closed; there is no background wallet synchronisation.

A token can return to a previous holder only when the incoming bundle strictly extends the locally stored custody chain. An identical redelivery is idempotent. Conflicting forks and tokens already redeemed locally are rejected.

### Online redemption

Redemption is an explicit user action, not a synchronization process. The current holder signs a redemption request containing the complete token bundle, a timestamp, and a random nonce. The app sends it to the signed `donorEndpoint` over HTTPS (HTTP is accepted only for loopback development).

The JVM service checks the donor directory, token and custody signatures, current holder, request signature, endpoint, and request time. A synchronized file-backed registry atomically checks and marks the token ID. The first redemption returns a signed receipt; later attempts receive a conflict. The app verifies the receipt against the service key pinned on first use and only then marks its local token redeemed.

The receipt is proof of registry acceptance. Connecting it to a bank, mobile-money provider, or cash payout is a separate integration that is not included here.

## Important limits

- **Offline acceptance is provisional.** Bluetooth cannot prove that no copy of a token exists on another phone. Global offline single-redemption is not provided. The online registry provides single-redemption only for the service instance and its persisted registry.
- **TOFU is not first-use authentication.** An attacker present during the first exchange can substitute a key. Verify holder fingerprints out of band for higher-value or sensitive use.
- **Bluetooth payloads are not encrypted by an application session layer.** The fresh signatures provide integrity and holder authentication, but the insecure RFCOMM transport must not be described as providing confidential, authenticated pairing. Add an encrypted session protocol before production use.
- **Phone checks are not physical proof.** Modified phones can bypass GPS, local limits, and custody rules. The service can verify signed claims, not a phone's actual location or offline behavior.
- **An ACK timeout has an uncertain outcome.** The receiver may have committed just before the connection failed. Check the receiver/wallet before retrying; do not assume a timeout means no transfer occurred.
- **The registry is single-process.** It is a synchronized, file-backed check-and-mark store, not a multi-node consensus system. Protect and back up its data directory. The service private key is stored locally in that directory; use a KMS/HSM and a hardened deployment for production.
- **Withdrawal and redistribution to volunteer donors are deferred.** No donor withdrawal or network redistribution flow is implemented.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the token/custody and Bluetooth formats and [docs/REDEMPTION_API.md](docs/REDEMPTION_API.md) for the HTTP API and service operation.

## Build and test

Use JDK 17 and an Android SDK with the platform requested by `app/build.gradle`.

```bash
./gradlew :core:test :server:test :app:testDebugUnitTest --no-daemon
```

The core and server modules are Kotlin/JVM modules. The Android app depends on `:core`; Room schema version 2 adds the canonical token bundle and redemption receipt columns. Legacy rows with an empty bundle must be reissued before they can be transferred or redeemed.

Run the redemption service locally with:

```bash
HOST=127.0.0.1 \
PORT=8080 \
DATA_DIR=build/coins-redemptions \
COINS_REDEMPTION_URL=http://127.0.0.1:8080/v1/redemptions \
COINS_DONOR_KEYS='<donor-public-key>' \
./gradlew :server:run --no-daemon
```

Multiple donor public keys are separated by semicolons. `GET /health` and `GET /v1/server-key` are available on the same listener. The default listener is loopback-only; do not expose the development service publicly. Physical phones need a donor-controlled HTTPS redemption endpoint reachable from those phones, not the phone's own loopback address.

## Verification status

JVM and Android local unit tests cover canonical codec round trips, signature/tamper rejection, TOFU key changes, geographical and 50-token policy, duplicate/persistent redemption, HTTP conflict behavior, service-key restart persistence, Bluetooth message round trips, and signed bundle serialization. Two-phone hardware behavior and a real payment payout still require device/integration testing.
