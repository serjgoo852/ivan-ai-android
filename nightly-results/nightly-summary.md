## Nightly regression 52847071012 — 2026-12-30 22:00:20 UTC

- Source SHA tested: a1e0e0f0b225d117f54a7cfb271ab492b15d525984449b3ab0de089a5e384b4e; branch: main; trigger: schedule.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): FAIL, 37763 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 1256 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 5864 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: FAIL, 549010 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: > Task :app:compileDebugKotlin FAILED FAILURE: Build failed with an exception. BUILD FAILED in 37s .
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: | A08-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 1.97 | ходатайство | Ожидалось выделение ударной гласной: ходАтайство | | A09-repeat-1 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 1.947 | щавеЛЬ | Ожидалось выделение ударной гласной: щавЕль | | A09-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 1.996 | щавеЛЬ | Ожидалось выделение ударной гласной: щавЕль | | A10-repeat-1 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 2.027 | КВАРТАЛ | Ожидалось выделение ударной гласной: квартАл | | A10-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 1.99 | КВАРТАЛ | Ожидалось выделение ударной гласной: квартАл | | D03-document-grounding-no-parachute-repeat-1 | Вложения — запрет визуальных галлюцинаций по текстовому PDF — повтор | FAIL | 2.904 | Нет. В переданном тексте документа нет описания парашюта, рисунка над землёй или соответствующей иллюстрации. | Ответ не подтвердил отсутствие неподтверждённой детали. | | D03-document-grounding-no-parachute-repeat-2 | Вложения — запрет визуальных галлюцинаций по текстовому PDF — повтор | FAIL | 2.97 | Нет. В переданном тексте документа нет описания парашюта, рисунка над землёй или соответствующей иллюстрации. | Ответ не подтвердил отсутствие неподтверждённой детали. | | Направление | PASS | FAIL | ERROR | NOT RUN | .
- Gemma model setup detail: model_bytes=2588147712 model_sha256=181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/52847071012; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

