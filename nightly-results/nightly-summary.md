## Nightly regression 51985932425 — 2026-12-26 17:58:36 UTC

- Source SHA tested: ff9d0d4a5d7e1ce0391f7cbc79c48d4f01332efb30bbc3ccbbb57dff68c3a63a; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 121351 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 1302 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 5330 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: none.
- Gemma model setup detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/51985932425; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

