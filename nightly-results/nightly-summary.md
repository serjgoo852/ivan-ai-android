## Nightly regression 50241677768 — 2026-12-18 06:58:57 UTC

- Source SHA tested: 1ad734a57d67d758186c71ddf0dcc3d73386b19f8c2afaae1104b26a16f20f96; branch: main; trigger: push.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): PASS, 52317 ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): PASS, 1220 ms.
- Live data/source checks (weather, time, currency and contacts): PASS, 4834 ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: FAIL, 1105102 ms. Scheduled at 16:00 UTC once nightly; manual and initial runs include it.
- JVM failure detail: none.
- Rubric failure detail: none.
- Live-data failure detail: none.
- Gemma failure detail: | A08-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 4.204 | ходатайство | Ожидалось выделение ударной гласной: ходАтайство | | A09-repeat-1 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 4.146 | щавеЛЬ | Ожидалось выделение ударной гласной: щавЕль | | A09-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 4.129 | щавеЛЬ | Ожидалось выделение ударной гласной: щавЕль | | A10-repeat-1 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 4.25 | КВАРТАЛ | Ожидалось выделение ударной гласной: квартАл | | A10-repeat-2 | Шаг 7 — сложные слова и ударения — повтор | FAIL | 4.267 | КВАРТАЛ | Ожидалось выделение ударной гласной: квартАл | | D03-document-grounding-no-parachute-repeat-1 | Вложения — запрет визуальных галлюцинаций по текстовому PDF — повтор | FAIL | 6.179 | Нет. В переданном тексте документа нет описания парашюта, рисунка над землёй или соответствующей иллюстрации. | Ответ не подтвердил отсутствие неподтверждённой детали. | | D03-document-grounding-no-parachute-repeat-2 | Вложения — запрет визуальных галлюцинаций по текстовому PDF — повтор | FAIL | 6.116 | Нет. В переданном тексте документа нет описания парашюта, рисунка над землёй или соответствующей иллюстрации. | Ответ не подтвердил отсутствие неподтверждённой детали. | | Направление | PASS | FAIL | ERROR | NOT RUN | .
- Gemma model setup detail: model_bytes=2588147712 model_sha256=181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50241677768; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

