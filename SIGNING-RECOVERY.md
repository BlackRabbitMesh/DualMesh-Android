# HUB TEST signing recovery assessment

Assessment date: 2026-11-29 UTC. No private key material or credential value is reproduced here.

## What was checked

- All `Publish DualMesh HUB TEST` workflow runs. The three successful runs were `46313771986`, `46315438950` and `46317863253`.
- The job logs of those successful runs. Each used an empty `SIGNING_STORE` secret and decrypted an encrypted handoff on the runner with an ephemeral certificate. None of them used a stored signing secret directly.
- The GitHub Actions artifacts of all four handoff runs, including the failed run `46317074137`. Every artifact contains only `dualmesh-test-handoff.pem`, the public certificate. No artifact contains `handoff.key` or `signer.p12`.
- The encrypted handoffs in `.github/signing-handoff/`. Each `.cms` recipient matches one of those published runner certificates by issuer and serial number, but the matching `handoff.key` files existed only on the ephemeral runners.
- The repository and all Git history for signing files. Only `.github/signing-handoff/*.cms` encrypted blobs have ever been committed; no PKCS#12, JKS or private key file was committed.
- The successful job logs for private-key material. They show the `openssl req` and `openssl cms -decrypt` commands but never print the private key, the decrypted PKCS#12, or the password.
- Repository Actions secrets: the list is empty. Organization-level secrets are not available through this repository's API.
- Local filesystem locations available on this workstation: no HUB TEST PKCS#12 or keystore was found.

## Conclusion

The original TEST signing key cannot be recovered from the current repository, published APK, workflow logs or CI artifacts. The workflow deliberately kept the handoff private key only on the ephemeral runner and uploaded only its public certificate. The committed `.cms` files are encrypted to runner keys that were never published. An APK's certificate can be verified but its private key cannot be extracted.

No replacement key was generated, no production signing configuration was changed, and no private key or credential was exposed.

## Recovery options

1. **Restore the original `signer.p12` from an operator backup** (password manager, encrypted external drive, or the machine that originally supplied the handoffs). Verify its signer digest against `95bc82be944720f06b1f8970f6fb1ae49a7806808b122f2ce402b0425fb919f2` before use.
2. **Configure repository Actions secrets** `DUALMESH_TEST_SIGNING_STORE` (base64 PKCS#12) and `DUALMESH_TEST_SIGNING_PASSWORD`. This is the cleanest path when the key is available. Re-run the publish workflow afterwards.
3. **Use the existing encrypted handoff procedure** for a new runner: download `dualmesh-test-handoff.pem` from that run's artifact, encrypt the original `signer.p12` with `openssl cms -encrypt -binary -outform DER -aes256`, commit only the resulting `.cms` to `.github/signing-handoff/` on `dualmesh-hub-development`, and push. The workflow decrypts it with the runner's private key and fails closed if the digest does not match.
4. **Pause signed APK publishing** until the original key is recovered or the operator explicitly accepts a key rotation. A rotated key is not an acceptable silent substitute because it would break in-place upgrades of the installed TEST app.

Only option 1, 2 or 3 can produce a TEST APK that upgrades the existing installation without uninstalling. Option 4 is the current state.
