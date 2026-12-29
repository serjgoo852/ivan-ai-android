## Nightly regression 52623094165 — 2026-12-29 22:02:49 UTC

- Source SHA tested: dd3576941930362c3b319cab96329b90a40a776d5ce8ea55a4cd6c4dc43c2de2; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): FAIL, 35296 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 280 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 4873 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: FAIL, 31549 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: > Task :app:compileDebugKotlin FAILED FAILURE: Build failed with an exception. BUILD FAILED in 34s .
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: FATAL HARNESS ERROR: HTTPError: HTTP Error 500: Server Error .
- Gemma model setup detail: model_bytes=2588147712 model_sha256=181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/52623094165; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

