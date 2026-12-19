# Redemption API

The JVM service exposes a small text protocol. It records redemption decisions; it does not move funds or provide a fiat payout.

## Configuration

`Main.kt` reads:

| Variable | Default | Purpose |
| --- | --- | --- |
| `HOST` | `127.0.0.1` | Listener address. Keep the development service on loopback. |
| `PORT` | `8080` | Listener port. |
| `DATA_DIR` | `build/coins-redemptions` | Registry and service-key directory. |
| `COINS_REDEMPTION_URL` | `http://$HOST:$PORT/v1/redemptions` | Exact endpoint expected in token bundles. |
| `COINS_DONOR_KEYS` | empty | Semicolon-separated donor public keys allowed to issue redeemable tokens. |

Copy a donor's public key from Android **Settings → Copy Donor Public Key** and provision it with `COINS_DONOR_KEYS`. The donor ID is derived from that key; an unprovisioned donor is rejected even if its token signature is otherwise valid.

`DATA_DIR` contains `redemptions.db` and `server-key.txt`. Back up both and restrict access to them. The latter contains the service private key. A production deployment should replace local key storage with appropriate key management and should run behind HTTPS.

## Endpoints

### `GET /health`

Returns `200 OK` with `OK` when the HTTP service is running.

### `GET /v1/server-key`

Returns `200 OK` with the Base64 X.509 service public key as text. The Android client fetches this before redemption, pins it on first use for that endpoint, and rejects a changed key on later requests.

### `POST /v1/redemptions`

Content type: `text/plain; charset=utf-8`.

The body is a canonical `RedemptionRequest` produced by `TokenCodec.encodeRedemptionRequest`. Its fields are:

- `version` (`1`);
- `bundle`: the complete signed token and custody chain;
- `redeemerId` and `redeemerPublicKey`: the current holder;
- `requestedAt`: Unix epoch milliseconds;
- `nonce`: a random request nonce;
- `signature`: the current holder's P-256 ECDSA signature over the bundle hash, holder identity, timestamp, and nonce.

The service requires the bundle's `donorEndpoint` to equal `COINS_REDEMPTION_URL`, verifies the donor and all custody signatures, checks that the requester is the final custody holder, and accepts request timestamps within five minutes of the service clock. It then performs the registry check-and-mark operation.

Responses:

| Status | Meaning |
| --- | --- |
| `200` | First successful redemption. Body is a canonical signed `RedemptionReceipt`. |
| `409` | This token ID was already redeemed. Body is the original receipt; no second redemption is created. |
| `400` | Malformed canonical request. |
| `405` | Wrong HTTP method. |
| `413` | Request body exceeds 1 MiB. |
| `422` | Signature, donor, endpoint, holder, custody, or time validation failed. |
| `500` | Registry or other server failure. |

A receipt contains `tokenId`, `redeemerId`, `redeemedAt`, a random `receiptId`, `serverPublicKey`, and `signature`. The app checks the token/holder binding, verifies the signature, and requires the receipt key to equal the pinned service key before storing the receipt and marking the local coin destroyed.

A `409` is not a successful new redemption for the requesting phone. If another copy was already redeemed, the requesting phone must not mark its local copy as successfully redeemed.

## Local smoke check

With the service running on its default loopback listener:

```bash
curl --fail http://127.0.0.1:8080/health
curl --fail http://127.0.0.1:8080/v1/server-key
```

Do not use the development listener as a public service. Physical phones need an HTTPS endpoint controlled by the donor/service operator. Non-loopback token endpoints are required to use HTTPS by the core verifier. Android's network security config permits cleartext only for `localhost`, `127.0.0.1`, and `::1`; it does not opt the app into general cleartext traffic.

## Deferred scenarios

There is no donor withdrawal endpoint, volunteer-donor redistribution, wallet synchronization, payment-provider callback, or multi-node registry replication in this prototype. Those require separate designs and must not be inferred from the presence of the redemption receipt.
