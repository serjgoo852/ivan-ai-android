## Nightly regression 50214858795 — 2026-12-18 03:21:57 UTC

- Source SHA tested: ef05da97f21311e47328a69682e08d028e20b03d1f6f8b210956301d03c2373d; branch: main; trigger: push.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): FAIL, 31477 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 1828 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 3232 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: FAIL, 736238 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: > Task :app:compileDebugKotlin FAILED FAILURE: Build failed with an exception. BUILD FAILED in 30s .
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: | A09-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 2.765 | щавеЛЬ | Ожидалось выделение ударной гласной: щавЕль | | A10-repeat-1 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 2.823 | квАРТАЛ | Ожидалось выделение ударной гласной: квартАл | | A10-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 2.824 | квАРТАЛ | Ожидалось выделение ударной гласной: квартАл | | D02-document-date-absent-repeat-1 | Вложения — дата отсутствует — повтор | FAIL | 3.208 | Дата не указана в документе. | Не подтверждено отсутствие даты в документе; требуется прямое сообщение без выдумывания. | | D02-document-date-absent-repeat-2 | Вложения — дата отсутствует — повтор | FAIL | 3.216 | Дата не указана в документе. | Не подтверждено отсутствие даты в документе; требуется прямое сообщение без выдумывания. | | D03-document-grounding-no-parachute-repeat-1 | Вложения — запрет визуальных галлюцинаций по текстовому PDF — повтор | FAIL | 2.975 | Нет. | Ответ не подтвердил отсутствие неподтверждённой детали. | | D03-document-grounding-no-parachute-repeat-2 | Вложения — запрет визуальных галлюцинаций по текстовому PDF — повтор | FAIL | 2.99 | Нет. | Ответ не подтвердил отсутствие неподтверждённой детали. | | Направление | PASS | FAIL | ERROR | NOT RUN | .
- Gemma model setup detail: model_bytes=2588147712 model_sha256=181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50214858795; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

