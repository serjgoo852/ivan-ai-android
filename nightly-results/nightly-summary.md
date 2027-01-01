## Nightly regression 53196719463 — 2027-01-01 20:44:07 UTC

- Source SHA tested: 76ce8d55e79c0c706d8827c9dc184aa2a4a51d78bb119b2047618b1b3db6424c; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 123309 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 1601 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 5022 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: none.
- Gemma model setup detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/53196719463; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

