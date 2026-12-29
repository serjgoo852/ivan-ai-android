## Nightly regression 52609063189 — 2026-12-29 20:40:27 UTC

- Source SHA tested: e328c617fa6dc1abb534b936ba6adb7c2019c097c7a629376e9fa2d1400100b0; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): FAIL, 64819 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 1021 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 4431 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: > Task :app:compileDebugKotlin FAILED FAILURE: Build failed with an exception. BUILD FAILED in 1m 4s .
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: none.
- Gemma model setup detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/52609063189; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

