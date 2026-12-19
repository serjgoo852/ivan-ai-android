## Nightly regression 50543906449 — 2026-12-19 21:49:22 UTC

- Source SHA tested: e9e203d13163cd2e1ec6ac38fb21365bcf675df9d49cedc092ade0c7f6c9637e; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 40968 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 2243 ms.
- Live data/source checks (weather, time, currency and contacts): FAIL, 4896 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: SKIPPED, 0 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: none.
- Live-data failure detail: [FAIL] Погода — Москва: прогноз: HTTPError: HTTP Error 429: Too Many Requests [FAIL] Погода — Находка: прогноз: HTTPError: HTTP Error 429: Too Many Requests [FAIL] Погода — с. Владимиро-Александровское: прогноз: HTTPError: HTTP Error 429: Too Many Requests [FAIL] Погода — Владивосток: прогноз: HTTPError: HTTP Error 429: Too Many Requests .
- Gemma failure detail: none.
- Gemma model setup detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50543906449; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

