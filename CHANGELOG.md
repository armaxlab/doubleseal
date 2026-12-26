# Changelog

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [0.1.0]

First preview, for the Stellar testnet only. Android 9 or newer.

- Android app: creates an account that needs an Ed25519 and an ML-DSA-65
  signature, shows each payment before signing it, and can try a payment with
  only one signature.
- 24 recovery words that restore the account on another phone.
- Paying and showing the recovery words ask for the screen lock of the phone.
- `signer`: Kotlin library that adds ML-DSA signatures to Soroban authorization
  entries.
- Laptop demo: `./gradlew -q :demo:run`.

Write down the 24 words when the app shows them. Without them, uninstalling the
app or losing the phone loses the account.
