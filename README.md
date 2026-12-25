# DoubleSeal

A Stellar account that pays only when two signatures agree: **Ed25519**, which
Stellar uses today, and **ML-DSA-65** (FIPS 204), which is built to resist
quantum computers. The keys live on an Android phone, and the phone shows what
it is about to sign.

- `app`: an Android wallet for the Stellar testnet.
- `signer`: a Kotlin library that adds ML-DSA signatures to Soroban
  authorization entries, for wallets that use the
  [Stellar KMP SDK](https://github.com/Soneso/kmp-stellar-sdk).

![Approving a payment, a payment with one signature being refused, and a payment with both signatures sent](docs/app.png)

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
  https://stellar.expert/explorer/testnet/tx/5992ab5ccbb8689b36d0b3797d452cfcf29fddf546399ecd0c4278433aedb09a
  fee 0.0284911 XLM, transaction size 6988 bytes
  balance 4 XLM: only the payment with both signatures went through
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

It needs Android 8.0 or newer.

## How it works

1. The phone makes two seeds and stores them encrypted under an Android Keystore
   key.
2. The account is an [OpenZeppelin smart account](https://github.com/OpenZeppelin/stellar-contracts)
   with one rule that lists both keys. A rule without a policy needs every
   signer.
3. To pay, the app asks the network which authorization the payment needs. It
   reads amount and destination back from that data and shows them. Anything that
   is not one plain XLM transfer out of the account is refused.
4. After approval both keys sign the same digest. ML-DSA signing uses
   [pq-mobile](https://github.com/armaxlab/pq-mobile).
5. The account contract checks both signatures on chain. The ML-DSA check uses
   the host functions that protocol 30 added
   ([CAP-87](https://github.com/stellar/stellar-protocol/blob/master/core/cap-0087.md)).

The account address follows from the two public keys, so the app stores nothing
but the seeds.

Android 17 has ML-DSA in its Keystore on devices with recent secure hardware.
`MlDsaSigner` is an interface so that such a key can take the place of pq-mobile;
that is not implemented yet.

## What it protects against

| If this happens | The coins are |
|---|---|
| Ed25519 is broken, by a quantum computer or otherwise | safe: ML-DSA is still needed |
| ML-DSA or its implementation turns out to be weak | safe: Ed25519 is still needed |
| Someone uses the phone while it is unlocked | **not safe**: both keys are on it |
| The phone is lost or the app is uninstalled | **lost**: there is no recovery yet |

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
| Account made by the run above | `CAXILSYC6MSNY4M2EKQNZQA6Y7W6JDMKGPUJRUSMNFADPWYDU5FSV6JH` |
| Account made by the app on a phone | `CC5BLVRJDWRO5EERMDAHOAEPVGEVIWPOBZ6JVJBMGQ6ADNFNLSKJDHYE` |

Payments approved on that phone (Android 13, arm64):
[2.5 XLM](https://stellar.expert/explorer/testnet/tx/ca12769705de2df8a4f1f21fcd363b800c61afcb15fc8d52ab6fd87fec4edaf0),
fee 0.0284 XLM, and
[7.5 XLM](https://stellar.expert/explorer/testnet/tx/dc45e23987e588c6f3f038c8949fa0aab3df06d69b47f1b3921b5de45782eccf),
fee 0.0024 XLM. The first payment of an account costs more than later ones.

We did not write these contracts. pq-mobile is our own library, published before
this project started.

## License

[MIT](LICENSE-MIT) or [Apache 2.0](LICENSE-APACHE), at your option.
