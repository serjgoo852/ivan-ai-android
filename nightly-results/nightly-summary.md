## Nightly regression 52430611350 — 2026-12-29 02:08:49 UTC

- Source SHA tested: 7b554ac7234f12a1e0d824f194b08ea7caf96d04f239c37a3482a0566d7c36f9; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): FAIL, 36295 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 457 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 5726 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: > Task :app:compileDebugKotlin FAILED FAILURE: Build failed with an exception. BUILD FAILED in 35s .
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: none.
- Gemma model setup detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/52430611350; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

