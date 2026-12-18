## Nightly regression 50216546712 — 2026-12-18 03:38:48 UTC

- Source SHA tested: bc92891c83610258fa53203d8732628d8cb7c82ac79811afe789420151091b00; branch: main; trigger: push.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 52656 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): FAIL, 410 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 4922 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: FAIL, 945145 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: FAIL: test_document_date_absence_rejects_generic_template_answer (test_gemma_evaluation_rules.SafetyRubricTests.test_document_date_absence_rejects_generic_template_answer) FAILED (failures=1) .
- Live-data failure detail: none.
- Gemma failure detail: | A07-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 3.594 | средСТВЫ | Ожидалось выделение ударной гласной: срЕдства | | A08-repeat-1 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 3.539 | ходатайство | Ожидалось выделение ударной гласной: ходАтайство | | A08-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 3.54 | ходатайство | Ожидалось выделение ударной гласной: ходАтайство | | A09-repeat-1 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 3.54 | щавеЛЬ | Ожидалось выделение ударной гласной: щавЕль | | A09-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 3.527 | щавеЛЬ | Ожидалось выделение ударной гласной: щавЕль | | A10-repeat-1 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 3.64 | квАРТАЛ | Ожидалось выделение ударной гласной: квартАл | | A10-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 3.646 | квАРТАЛ | Ожидалось выделение ударной гласной: квартАл | | Направление | PASS | FAIL | ERROR | NOT RUN | .
- Gemma model setup detail: model_bytes=2588147712 model_sha256=181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50216546712; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

