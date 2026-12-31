## Nightly regression 53043115339 — 2026-12-31 21:45:59 UTC

- Source SHA tested: 3b64591834c0485659f0d80793ecac9d0774183bbb93c9c2ac6c020b8e5fc39f; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 57005 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 1338 ms.
- Live data/source checks (weather, time, currency and contacts): FAIL, 5240 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: FAIL, 24130 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: none.
- Live-data failure detail: [FAIL] Погода — Москва: прогноз: HTTPError: HTTP Error 429: Too Many Requests [FAIL] Погода — Находка: прогноз: HTTPError: HTTP Error 429: Too Many Requests [FAIL] Погода — с. Владимиро-Александровское: прогноз: HTTPError: HTTP Error 429: Too Many Requests [FAIL] Погода — Владивосток: прогноз: HTTPError: HTTP Error 429: Too Many Requests .
- Gemma failure detail: FATAL HARNESS ERROR: HTTPError: HTTP Error 429: Too Many Requests .
- Gemma model setup detail: model_bytes=2588147712 model_sha256=181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/53043115339; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

