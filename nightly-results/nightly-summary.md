## Nightly regression 50066666230 — 2026-12-17 13:44:15 UTC

- Source SHA tested: 11be954b4fafd8e4a7215acc4a102456e6cda582ae79130fbe239b90014c66b5; branch: main; trigger: push.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 53101 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): FAIL, 1287 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 5775 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: FAIL, 15615 ms. Scheduled at 20:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: FAIL: test_production_system_prompt_contains_reliability_guardrails (test_gemma_evaluation_rules.SafetyRubricTests.test_production_system_prompt_contains_reliability_guardrails) FAILED (failures=1) .
- Live-data failure detail: none.
- Gemma failure detail: none.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50066666230; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

