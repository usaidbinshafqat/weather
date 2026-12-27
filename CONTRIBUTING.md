# Contributing to Weather

Contributions are welcome! All changes to `main` go through pull requests.

## Workflow

1. Fork the repository and create a feature or fix branch from `main`.
2. Keep changes pure Android SDK (`android.*`, Java 17) with zero external Gradle/Maven dependencies so both `./build-apk.sh` and AOSP Soong builds stay self-contained.
3. Verify your build locally before opening a pull request:
   ```bash
   ./build-apk.sh
   ```
4. Open a pull request against `main` with a clear summary of what changed and why.
5. Make sure the **Build Standalone APK (`build`)** CI check passes and wait for maintainer review.

## License

By contributing, you agree that your contributions will be licensed under the Apache License 2.0 (see [LICENSE](LICENSE)).
