# maganghub_core

Native Rust evaluator for the MagangHub Companion contract.

- Reads one JSON object from stdin; writes one JSON result to stdout.
- Exports JNI `Java_dev_kalane_maganghub_RustCore_evaluate` for the Android host.
- Performs no network access, authentication, logging, persistence, secret handling, or PII forwarding.
- Invalid trust-boundary input returns `unknown` with notifications disabled.

```sh
cargo test --all-targets
cargo run --bin maganghub-core < input.json
cargo build --release --lib
```
