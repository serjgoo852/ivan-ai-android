## Nightly regression 50402684942 — 2026-12-18 22:35:37 UTC

- Source SHA tested: 16cadc920e04bb9f46cf4c971c3827aa5664db5122d8a15130a8472e74eb6b5f; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 43329 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 354 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 5412 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: none.
- Gemma model setup detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50402684942; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

