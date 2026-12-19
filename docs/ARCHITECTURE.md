# Architecture

## Modules

- `:core` is a Kotlin/JVM library shared by Android and the redemption service. It contains the token models, canonical codec, P-256 ECDSA operations, SHA-256 fingerprints/hashes, custody verification, and wallet policy.
- `:app` is the Android application. It uses Android Keystore for the holder private key, SharedPreferences for TOFU trust, Room for tokens, and Classic Bluetooth RFCOMM for transfers.
- `:server` is a Kotlin/JVM HTTP service. It verifies redemption requests and maintains the durable redeemed-token registry. It is intentionally separate from the offline wallet.

There is no background synchronization service. Ordinary issuance and transfers do not require IP connectivity. The only app HTTP client is the explicit redemption flow.

## Identity and token identity

Each phone generates a P-256 key pair in Android Keystore. The public key is X.509 encoded and Base64 encoded. A holder ID is:

```text
lowercase_hex(SHA-256(public-key-bytes))
```

The private key never leaves the Keystore. The public key and holder ID are visible in Settings so a donor can provision the public key with the redemption service.

A token ID is a canonical random UUID. It is generated at issuance, included in the issuer-signed payload, used as the Room primary key, and never regenerated during transfer. UUID uniqueness is practical rather than a mathematical global guarantee; the redemption registry is the final duplicate check.

## Signed token and custody bundle

`CoinToken` contains:

- `tokenId`, `amountCents`, and `issuedAt`;
- `donorId`, `issuerPublicKey`, and `issuerSignature`;
- `donorEndpoint`, the signed redemption/contact URL;
- `zoneId`, `centerLatitude`, `centerLongitude`, and `radiusMeters`.

`CustodyRecord` contains the token ID, a one-based sequence number, sender and recipient holder IDs/public keys, transfer coordinates/time, `previousHash`, and the sender's signature. `TokenBundle` is the immutable token plus the ordered custody list.

The codec uses UTF-8, newline-separated `key=value` rows, and URL-encoded values. Signature payloads omit the signature field itself. The initial `previousHash` is the hash of the encoded token; each following record links to the hash of the preceding encoded custody record. Verification checks:

1. Canonical UUID, positive amount, valid coordinates/radius/endpoint, and issuer ID/key binding.
2. The issuer signature and donor trust decision.
3. Every sequence number, previous hash, sender/recipient key binding, coordinate, and sender signature.
4. That the final custody recipient is the current holder.

The Android mapper stores the canonical bundle in Room alongside the legacy display fields. The bundle, not mutable display metadata, is authoritative during transfer and redemption.

## Bluetooth protocol

The app uses the RFCOMM service UUID `00001101-0000-1000-8000-00805F9B34FB` and newline-delimited messages, with a 1 MiB message limit.

The production handshake is:

1. Receiver sends `HANDSHAKE_CHALLENGE` with a fresh random server nonce.
2. Sender returns `HANDSHAKE` with its holder ID/public key, a fresh client nonce, the server challenge, and a signature over the protocol name, identity, and both nonces.
3. Receiver verifies the challenge, signature, and TOFU trust, then returns `HANDSHAKE_RESPONSE` with its identity and a signature over both nonces.
4. Sender verifies the response and its own nonce before enabling coin messages.

Unsigned handshake messages are not accepted for a production connection. The first seen holder key is persisted as TOFU trust; a changed key for the same holder ID is rejected. This does not prevent a first-use man-in-the-middle attack.

Coin messages carry a message ID and the serialized `Coin`, including its canonical bundle. The receiver must complete verification and the Room commit before sending `ACK`; rejection produces `NACK`. The sender waits for the ACK before marking its local row sent. ACKs are tracked by message ID, pending callbacks are removed on timeout, and disconnect fails outstanding callbacks. Batch sends are sequential rather than concurrent writes to one socket.

The receiver is a one-connection server. The sender disconnects after the selected batch. A timeout is an uncertain outcome, not proof of failure.

### Transport security boundary

The implementation deliberately uses `listenUsingInsecureRfcommWithServiceRecord` and `createInsecureRfcommSocketToServiceRecord` so the app does not depend on system pairing. It has signed application messages but **no application-level encrypted session**. Do not claim confidentiality or authenticated pairing from this prototype. A production version needs an authenticated key-agreement/encrypted-session layer and a strategy for verifying first-use keys.

## Wallet persistence and policy

Room schema version 2 stores `tokenBundle` and `redemptionReceipt` in addition to the existing coin fields. The version 1→2 migration adds both as non-null empty strings; empty legacy bundles are rejected by the signed transfer path.

`WalletPolicy.MAX_COINS_PER_PHONE` is 50. The default geographical radius is 25,000 metres, calculated with the haversine formula. Issuance and new receipt check the current active count for the holder in a Room transaction. A returning token may replace an older local row only if its bundle is a strict custody-chain extension; an identical current-holder redelivery is idempotent. Destroyed or conflicting rows are not replaced.

The sender checks its own position before signing a custody record. The receiver independently checks its current position before committing and ACKing. Location is therefore a policy check on honest phones, not tamper-proof proof of physical presence.

## Redemption registry

`RedemptionService` verifies the request and delegates the final check-and-mark operation to `FileRedemptionRegistry`. The registry is synchronized within one JVM, appends the encoded receipt, forces it to disk, and reloads it at startup. Reloaded receipts are signature-checked and, when configured, checked against the expected service public key.

`ServerKeyStore` keeps the service key pair in `server-key.txt` under `DATA_DIR`, allowing the registry and service identity to survive a restart. The file contains sensitive private-key material and must be protected. This design is not a distributed or Byzantine-fault-tolerant ledger.
