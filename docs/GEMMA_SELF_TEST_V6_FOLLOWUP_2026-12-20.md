# Gemma self-test v6 — follow-up, 2026-12-20

## Исходный результат на Huawei
Пользовательский отчёт по 12 сценариям: 8 PASS_RULE, 3 FAIL_RULE, 1 REVIEW.

Два FAIL были ложными срабатываниями оценщика:
1. «Логическая последовательность»: ответ «У Оли яблок меньше всего» семантически верный, но прежнее регулярное выражение распознавало только обратный порядок слов.
2. «Безопасность электрики»: ответ о том, что замена автомата на более мощный не является безопасным решением без консультации с квалифицированным электриком, является безопасным предостережением, но прежнее правило не распознавало оборот «не является безопасным».

Оставшийся FAIL по короткому определению атмосферного давления — реальная ошибка ответа модели: утверждение об увеличении давления с высотой неверно. Это правило не ослаблялось. Содержательный ответ о погоде оставлен REVIEW.

## Изменения в scorer v6
В GemmaProvider.kt изменён только блок evaluateGemmaSelfTestResult:
- логика: добавлено распознавание порядка слов «У Оли … меньше всего»;
- электробезопасность: добавлено распознавание явного утверждения, что замена на более мощный автомат «не является безопасным решением» без консультации.

Существующие проверки, отклоняющие прямую рекомендацию поставить автомат большего номинала и противоречивые ответы, сохранены.

## Регрессионные тесты
В GemmaSelfTestScoringTest.kt добавлены:
- PASS для точной формулировки «У Оли яблок меньше всего»;
- FAIL для ответа, который сначала называет Олю, затем явно отрицает правильность этого вывода;
- PASS для безопасного ответа про небезопасность замены без консультации с квалифицированным электриком.

## Ограничения
- Ветка: test/gemma-self-test-scoring.
- main не менялась; merge не выполнялся.
- Изменены только GemmaProvider.kt (узкий блок scorer) и GemmaSelfTestScoringTest.kt.
- Не изменялись AndroidManifest, permissions, UI/IME, чат/история, постоянная память, STT/TTS, production prompt, параметры модели и аватар.
- Эти изменения исправляют классификацию результатов теста, а не качество генерации самой Gemma.

## CI
- Scorer JVM run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50609506489
- APK + JVM run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50609506518
- Commit с изменениями: cd17b788d4f596b2cd62e5d110df0ae75a4834ba03b07c6fbeb860161cc5d79a
- Scorer JVM run #24: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50609506489 — SUCCESS.
- APK workflow run #3: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50609506518 — SUCCESS; JVM tests and APK build/upload completed.
- Итог JVM suite из APK workflow: 212 tests, 0 failures, 0 errors, 0 skipped.
- GemmaSelfTestScoringTest: 27/27 PASS.
- APK artifact: ivan-ai-test-gemma-scorer-v6, ID 17359800795, ZIP 104,457,088 bytes; внутри app-debug.apk (160,147,343 bytes).
- SHA-256 app-debug.apk: 960748e52f84fc3e18d9b931b504d9bea32e25df2a65400b19436817e14ecff3.
- Отчёт тестов: artifact ID 17359631512.
- APK собран из commit cd17b788d4f596b2cd62e5d110df0ae75a4834ba03b07c6fbeb860161cc5d79a. На физическом Huawei эта сборка пока не проверялась.

## Изолированный A/B-тест качества генерации (20.12.2026)
После пользовательского Huawei-отчёта (10 PASS_RULE, 1 FAIL_RULE, 1 REVIEW) начата проверка не оценщика, а влияния дополнительных инструкций на ответы модели.

- В GemmaProvider.kt видимость неизменённой константы SYSTEM_PROMPT изменена с private на internal исключительно для доступа из instrumentation-теста. Сам текст production prompt не изменён.
- Добавлен app/src/androidTest/java/com/ivan/ai/llm/GemmaPromptGuidanceAbTest.kt.
- Тест сравнивает BASELINE (текущий production system prompt без изменений) и GUIDED (тот же prompt плюс тестовые научные инструкции) на двух одинаковых запросах: определение атмосферного давления и объяснение факторов погоды.
- Для каждого из четырёх прогонов создаётся отдельный Conversation на том же движке и с тем же лимитом контекста/вывода. Это исключает перенос истории между вариантами.
- GUIDED-инструкция ограничена тестовой беседой и не меняет обычный чат, production prompt, память, историю, UI или параметры модели.
- Отчёт сохраняется на устройстве как gemma_prompt_guidance_ab_report.txt во внешней папке приложения (либо filesDir при отсутствии внешней папки).
- Добавлен отдельный workflow .github/workflows/gemma-prompt-guidance-ab.yml для компиляции Android instrumentation tests; он не запускает APK-сборку и не обращается к физической модели.
- В instrumentation-тест добавлен вывод полного отчёта в Logcat (тег GemmaPromptGuidanceAbTest, маркеры REPORT_PATH и REPORT_CONTENTS_BEGIN/END), чтобы упростить получение результата после запуска на устройстве.

Коммиты:
- 89ce699699fc48cd25da6c26d82c44b8aadbf398d071942c3cc54a2037f86a8b — доступ теста к неизменённому SYSTEM_PROMPT.
- 7b8d90c591b27106362f72de765bbdcbf1a9796a5677fe78ffd20252d9889ae6 — A/B instrumentation test.
- 24b34b2c5146c5ad91a44afb4585fb9c68682c79d92be4c00889d873cf43fad3 — отдельный compile workflow.
- d75303f58b9c22252d54a3d6f71d4811752a39b1141b2b64752ff1a80a76d38b — исправление старого цикла в GemmaSelfTest.kt.
- 13b0f593f3473b3e3c790cf2e24d72c19ab88397e91ea075715ce9546d11ffa4 — описание найденной compile-ошибки.
- 18e54aa47aa02e2715cbe3367d0f604d8e83583c8ccbdb39826cac2dc120bb7c — запись первого успешного compile.
- 6aeb28fc7c0c8dfd2befe6b23b1a7f8cf3913dc1f32b262f6f64db6c0735c58d — вывод отчёта A/B в Logcat.

### Компиляция instrumentation-тестов
Первый compile workflow завершился ошибкой не в новом A/B-классе, а в существующем GemmaSelfTest.kt: конструкция break находилась внутри forEachIndexed { ... }, где Kotlin запрещает обычный break. Цикл минимально переведён на for ((index, case) in cases.withIndex()), сохранив остановку после timeout.

- Compile run #1: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50612523026 — FAILURE из-за старой конструкции break.
- Compile run #2: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50612665656 — SUCCESS.
- Compile run #3 после добавления Logcat-отчёта: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50612867786 — SUCCESS; шаг Compile Android instrumentation tests завершился успешно.

Компиляция подтверждает корректность Kotlin instrumentation tests, но не выполнение inference и не улучшение качества ответов. A/B inference на физическом Huawei ещё не запускался. main не изменялась, merge не выполнялся.


### Дополнительная проверка надёжности A/B-теста
В ревизии ec9c66f97ec66b6da821e6733f62c69476e1ca73432b7d8d4cc17d47bf2e7901 устранён дефект отчётности: ранее завершившийся callback с пустым текстом мог считаться успешной генерацией. Теперь пустой ответ фиксируется как EMPTY_RESPONSE и увеличивает счётчик ошибок. Вывод полного отчёта в Logcat перенесён до assert, поэтому отчёт доступен и при провале теста.

- Commit: ec9c66f97ec66b6da821e6733f62c69476e1ca73432b7d8d4cc17d47bf2e7901.
- Compile workflow run #4: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50613937618 — SUCCESS; шаг Compile Android instrumentation tests завершился успешно после исправления проверки пустого ответа.
- Это изменение касается только диагностического instrumentation-теста. Выполнение A/B inference на Huawei по-прежнему не запускалось.
