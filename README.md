# DoubleSeal

A Stellar account that pays only when two signatures agree: **Ed25519**, which
Stellar uses today, and **ML-DSA-65** (FIPS 204), which is built to resist
quantum computers. The keys live on an Android phone, and the phone shows what
it is about to sign. 24 words bring the account back on another phone.

- `app`: an Android wallet for the Stellar testnet.
- `signer`: a Kotlin library that adds ML-DSA signatures to Soroban
  authorization entries, for wallets that use the
  [Stellar KMP SDK](https://github.com/Soneso/kmp-stellar-sdk).

![Approving a payment, a payment with one signature being refused, and a payment with both signatures sent](docs/app.png)

[Watch the demo](docs/demo.mp4): 59 seconds, no sound, recorded on a phone.

**Testnet only.** See [what it protects against](#what-it-protects-against).

This is independent software, not affiliated with, sponsored or endorsed by the
Stellar Development Foundation.

## How to run

You need JDK 17 or 21 and an internet connection. No Android SDK, Rust or wallet
is required.

```sh
./gradlew -q :demo:run
```

On Windows: `gradlew.bat -q :demo:run`.

The demo makes new keys, creates an account on testnet, and tries to pay out of
it. It takes about a minute after the first build, and ends like this:

```text
Paying 1 XLM without the right signatures
  refused: Ed25519 signature only
  refused: ML-DSA signature only
  refused: ML-DSA signature with one bit changed
  refused: ML-DSA signature by another key
Paying 1 XLM with both signatures
  https://stellar.expert/explorer/testnet/tx/6524873d39bbff05e40f641362dc6a1d5f2df245019472495314a8d9c9f873e3
  fee 0.0284914 XLM, transaction size 6988 bytes
Restoring the account from its 24 words, as on a new phone, and paying 1 XLM
  https://stellar.expert/explorer/testnet/tx/356a523b2cb967ba3249ff6917fdf92d7a554f29a149305f1730f5724e2652ac
  fee 0.0024262 XLM, transaction size 6988 bytes
Balance 3 XLM: only the payments with both signatures went through
```

Tests: `./gradlew :signer:test :wallet:test`. With a phone connected,
`./gradlew :app:connectedDebugAndroidTest` repeats the demo with keys made on the
phone.

### The app

Install the APK from the
[latest release](https://github.com/armaxlab/doubleseal/releases/latest). It is
built and signed by [a workflow](.github/workflows/release.yml) in this
repository, which you can check with
`gh attestation verify doubleseal-0.1.0.apk -R armaxlab/doubleseal`.

Or build it with the Android SDK (platform 36):

```sh
./gradlew :app:assembleRelease
```

It needs Android 9 or newer.

## How it works

1. The phone makes 24 recovery words and derives both keys from them. It stores
   the words encrypted under an Android Keystore key. If the phone has a screen
   lock, that key works only for 15 seconds after you confirm it.
2. The account is an [OpenZeppelin smart account](https://github.com/OpenZeppelin/stellar-contracts)
   with one rule that lists both keys. A rule without a policy needs every
   signer.
3. To pay, the app asks the network which authorization the payment needs. It
   reads amount and destination back from that data and shows them. Anything that
   is not one plain XLM transfer out of the account is refused.
4. After you approve and confirm the screen lock, both keys sign the same digest.
   ML-DSA signing uses [pq-mobile](https://github.com/armaxlab/pq-mobile).
5. The account contract checks both signatures on chain. The ML-DSA check uses
   the host functions that protocol 30 added
   ([CAP-87](https://github.com/stellar/stellar-protocol/blob/master/core/cap-0087.md)).

The account address follows from the two public keys, so the 24 words are all it
takes to find and use the account again. The Ed25519 key is the one that other
Stellar wallets derive from the same words
([SEP-5](https://github.com/stellar/stellar-protocol/blob/master/ecosystem/sep-0005.md)).
There is no such standard for ML-DSA yet. DoubleSeal takes the ML-DSA seed from
HKDF-SHA-256 over the BIP-39 seed, with a salt of 32 zero bytes and
`doubleseal/ml-dsa-65/v1` as info.

Android 17 has ML-DSA in its Keystore on devices with recent secure hardware.
`MlDsaSigner` is an interface so that such a key can take the place of pq-mobile;
that is not implemented yet.

## What it protects against

| If this happens | The coins are |
|---|---|
| Ed25519 is broken, by a quantum computer or otherwise | safe: ML-DSA is still needed |
| ML-DSA or its implementation turns out to be weak | safe: Ed25519 is still needed |
| Someone picks up the phone while it is unlocked | safe if it has a screen lock: paying asks for it again |
| The phone is lost or the app is uninstalled | safe: the 24 words restore the account |
| Someone reads the 24 words | **not safe**: both keys come from them |
| Malware takes control of the phone | **not safe**: both keys are on it |

The fee payer is an ordinary Ed25519 account. Breaking its key exposes the few
XLM kept for fees, not the account balance.

The code has unit tests and runs on testnet; it has not had an outside review.

## Using the library

`signer` works with any ML-DSA implementation through one interface:

```kotlin
val signed = MlDsaAuth.signSmartAccountEntry(
    entry = entry,                    // from a simulated transaction
    signer = signer,                  // your MlDsaSigner
    verifier = "C…",                  // the ML-DSA verifier contract
    format = VerifierFormat.MANATEE,  // what that verifier expects
    expirationLedger = expirationLedger,
    contextRuleIds = listOf(0u),
    network = Network.TESTNET,
)
```

Verifiers on Stellar do not share a format yet: they differ in the FIPS 204
context string and in how the public key is attached. `VerifierFormat` covers the
two we found, `MANATEE` and `NIDO`. Only `MANATEE` has been tested on testnet;
`NIDO` has unit tests for its byte layout. `signAccountEntry` signs for
`ml_dsa_account` from
[soroban-examples](https://github.com/stellar/soroban-examples), and
`./gradlew -q :demo:run --args=ml-dsa-account` runs it.

## On testnet

| Contract | Address or Wasm hash |
|---|---|
| Account code, OpenZeppelin stellar-accounts 0.8.0 example | `c514d35ea67eaea9bfc1fb3327854c0c06111bc1ddebd4fe217c504c1004b9e1` |
| Ed25519 verifier | `CAW2Z46INPO5VIJEILMYSSEOLBVJIIII5GOE3TN5EUURSRM2FJCF7AJ6` |
| ML-DSA verifier, by Manatee Wallet | `CANJ3PIMAOBUEIJRQN7FZ2MHUISKQH7PDXHU4L5HLRMK6HSUSFTB6J43` |
| Account made by the run above | `CAT55OORW7YB3EN7YCRLLVTWKJYIEAA34M5SISTEJE7ECEIY3BTNIHTK` |
| Account made by the app on a phone | `CD6PPKN33JJMTL4I7F5UT7LWJC6AJLWMP6DKGHUKLWI2WED36HIV7Y4F` |

Payments approved on that phone (Android 13, arm64):
[2.5 XLM](https://stellar.expert/explorer/testnet/tx/4af10d7d317fb388bf95ce75a09f3d4c3c318d789fd6f025dd5f6e7081e12502),
fee 0.0285 XLM, and, after wiping the app and restoring the account from its 24
words,
[7.5 XLM](https://stellar.expert/explorer/testnet/tx/1f189998087c9cf63f98107f0e125f7dd73f1cf874607a36e59539bccd41d98b),
fee 0.0024 XLM. The first payment of an account costs more than later ones.

We did not write these contracts. pq-mobile is our own library, published before
this project started.

## License

[MIT](LICENSE-MIT) or [Apache 2.0](LICENSE-APACHE), at your option.
