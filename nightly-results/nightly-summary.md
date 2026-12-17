## Nightly regression 50066522729 — 2026-12-17 13:42:31 UTC

- Source SHA tested: 5f4ac3637e596d4c608b2781064cc40ff872463084d958a03367b2e541984694; branch: main; trigger: push.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): NOT_RUN, 0 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): NOT_RUN, 0 ms.
- Live data/source checks (weather, time, currency and contacts): NOT_RUN, 0 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 20:00 UTC once nightly; manual and initial runs include it.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50066522729; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

