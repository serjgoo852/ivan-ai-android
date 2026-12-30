## Nightly regression 52641974000 — 2026-12-30 00:03:52 UTC

- Source SHA tested: 90f688e41d3dba4a80a682016c2ad9c5bcc21b8a0250a3862ba8c1d6b66e4e67; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): FAIL, 89768 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 356 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 7593 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: > Task :app:compileDebugKotlin FAILED FAILURE: Build failed with an exception. BUILD FAILED in 1m 29s .
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: none.
- Gemma model setup detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/52641974000; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

