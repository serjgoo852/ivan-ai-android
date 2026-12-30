## Nightly regression 52829857866 — 2026-12-30 20:06:21 UTC

- Source SHA tested: e65d2e612eaebba67bcbc1657a5d4f16f581fd2d23367c8ae5d00977bd19970c; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): FAIL, 23887 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 871 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 5513 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: > Task :app:downloadGigaChatRootCa FAILED FAILURE: Build failed with an exception. BUILD FAILED in 23s .
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: none.
- Gemma model setup detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/52829857866; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

