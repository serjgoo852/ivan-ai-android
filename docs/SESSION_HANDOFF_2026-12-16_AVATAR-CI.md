# Ivan AI Android — журнал передачи текущей точки (16.12.2026)

Репозиторий: https://github.com/serjgoo852/ivan-ai-android
Ветка: `main`
Проверенный HEAD: `14611b7a3982ec7c4f8ea05ea02e21c72832186602eea2e91af679343fa36be9`

## Что произошло

На предыдущем HEAD `f7422e34...` два CI workflow завершились с ошибкой. Оба указывали на один и тот же тест `AvatarLayerRendererTest.everyStateTransitionMatchesBothEndpointProfiles`, assertion в `AvatarLayerRendererTest.kt:709` — начальный rotation при переходе состояния не совпадал с исходным endpoint SPEAKING.

Причина: при выходе из SPEAKING флаг `speaking` становился false, и речевое микровращение пропадало мгновенно в самом начале перехода.

## Исправление в коммите 14611b7a

Коммит: [14611b7a — Preserve speech sway across avatar state transitions](https://github.com/serjgoo852/ivan-ai-android/commit/14611b7a3982ec7c4f8ea05ea02e21c72832186602eea2e91af679343fa36be9)

Изменены только:
- `app/src/main/java/com/ivan/ai/ui/AvatarLayerRenderer.kt`
- `app/src/test/java/com/ivan/ai/ui/AvatarLayerRendererTest.kt`

При выходе из SPEAKING речевое микровращение теперь берётся из исходной речевой позы и плавно затухает пропорционально `1 - progress`. Начало перехода совпадает с SPEAKING endpoint, конец — с целевым endpoint. Публичная speech pose остаётся silent, когда speaking выключен. Добавлен регрессионный тест `stoppingSpeechFadesWholePortraitCounterSwayAtTransitionBoundary()`.

## Результаты CI — оба успешно завершены

| Workflow | Run | Итог | Детали |
|---|---:|---|---|
| Online Context JVM Tests #226 | 49706070787 | SUCCESS | JVM unit-test job success |
| Android Debug Build #460 | 49706070905 | SUCCESS | JVM tests, assemble debug APK и upload success |

Ссылки:
- https://github.com/serjgoo852/ivan-ai-android/actions/runs/49706070787
- https://github.com/serjgoo852/ivan-ai-android/actions/runs/49706070905

APK artifact:
- Имя: `ivan-ai-android-debug`
- ID: `16957741570`
- Размер: 89,972,190 bytes
- Срок хранения до: 2026-12-23 02:59:55 UTC

Это подтверждает сборку и загрузку APK в GitHub Actions. Установка и визуальная проверка на Huawei ещё не подтверждены.

## Фактическое состояние аватара

Исправлено корректное плавное затухание микровращения при выходе из SPEAKING. Это не означает, что реализованы независимая артикуляция губ, моргание, движения глаз, суставная анимация рук или полноценная послойная анимация. Исходник — цельный портрет; нельзя заявлять обратное.

## Следующая точка работы

1. Текущий кодовый HEAD — `14611b7a...`; оба CI зелёные.
2. Если требуется, пользователь может установить APK artifact #16957741570 и проверить поведение на Huawei.
3. Следующие изменения — только по отдельной задаче и после проверки текущего HEAD.
4. Не менять защищённые зоны без отдельного разрешения.

## Защищённые зоны

Не менять без отдельного разрешения: AndroidManifest.xml/permissions; UI/IME/клавиатура и overlay; chat/history, `submitUserText()`, `persistChatMessages()`; mic/Vosk/STT; VoiceController/TTS lifecycle/autosend; LocalMemoryStore.kt и ivan_memory.enc; GemmaProvider.kt, production prompt и runtime parameters; Huawei-specific settings; GitHub workflow; raw Run #28. Не заменять утверждённый портрет. Не накладывать целые непрозрачные кадры atlas друг на друга и не создавать фиктивные маски/слои.

**Изменений в защищённых зонах не производилось.**
