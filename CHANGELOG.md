# Changelog

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [0.1.0]

First preview, for the Stellar testnet only. Android 8.0 or newer.

- Android app: creates an account that needs an Ed25519 and an ML-DSA-65
  signature, shows each payment before signing it, and can try a payment with
  only one signature.
- `signer`: Kotlin library that adds ML-DSA signatures to Soroban authorization
  entries.
- Laptop demo: `./gradlew -q :demo:run`.

Uninstalling the app loses the keys. There is no recovery yet.
