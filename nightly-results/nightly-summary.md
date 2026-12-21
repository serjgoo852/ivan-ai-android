## Nightly regression 50918686933 — 2026-12-21 22:52:33 UTC

- Source SHA tested: 6041296ace8f2e772da77a1b3657736268d04f9b5894ca7b4437d266dda3b134; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 44708 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): FAIL, 488 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 4264 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: FAIL, 27840 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: FAIL: test_user_visible_model_strings_do_not_expose_internal_engine_name (test_gemma_evaluation_rules.SafetyRubricTests.test_user_visible_model_strings_do_not_expose_internal_engine_name) (path='app/src/main/res/values/strings.xml') FAIL: test_user_visible_model_strings_do_not_expose_internal_engine_name (test_gemma_evaluation_rules.SafetyRubricTests.test_user_visible_model_strings_do_not_expose_internal_engine_name) (path='app/src/main/res/values-en/strings.xml') FAILED (failures=2) .
- Live-data failure detail: none.
- Gemma failure detail: FATAL HARNESS ERROR: HTTPError: HTTP Error 500: Server Error .
- Gemma model setup detail: model_bytes=2588147712 model_sha256=181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50918686933; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

