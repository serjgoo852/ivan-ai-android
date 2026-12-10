# ⚡ БЛОК БЫСТРОГО СТАРТА

- **Проект:** Ivan AI Android — https://github.com/serjgoo852/ivan-ai-android
- **Кодовый HEAD:** `d4a237b77b015a1148f84737bf233ad7648a4d6b5a5f76a535e1b78462f8ceaf` — микрофон: startup feedback + STT diagnostics.
- **Изменены только:** `VoiceController.kt` и визуальное состояние микрофона/аватара в `OverlayController.kt`.
- **Состояния:** IDLE → STARTING (сразу при тапе) → LISTENING (только onReadyForSpeech) → STOPPING/IDLE.
- **Диагностика:** MIC_TAP, sessionId, этап, onError code, режим/provider candidate, EXTRA_PREFER_OFFLINE, watchdog.
- **Actions #103:** SUCCESS; APK artifact `16388030650`; https://github.com/serjgoo852/ivan-ai-android/actions/runs/48513675552
- **Huawei Nova 12s:** ручная проверка нового APK ещё не выполнена; CI ≠ runtime.
- **Ранее:** IME #73 / artifact `16376890966`; STT #78 / `16379116637`; подсветка #89 / `16383860635`.
- **Очередь:** установить APK #103 и проверить клик, индикацию, stop/retry, ошибки/timeout и реальное распознавание.
- **Защищено:** submitUserText(), persistChatMessages(), TTS/озвучка, автоотправка STT, Manifest/permissions, MainActivity, OverlayForegroundService и прочие несвязанные функции.
- **Не менять backend/offline-флаг без Huawei runtime-диагностики.**
- **Правило:** одна согласованная область на коммит; read-back GitHub и Actions; CI не выдавать за тест телефона; скриншоты не запрашивать.

## Назначение и архитектура

Ivan AI — Android-помощник с плавающей боковой панелью поверх приложений. Сейчас реализован демонстрационный чат и оболочка; подключение локальной языковой модели, полноценного интернет-поиска и расширенных мультимодальных функций — будущая работа, не считать готовыми.

Основные компоненты:
- MainActivity.kt — экран запуска, запрос разрешения overlay и разрешения микрофона.
- OverlayForegroundService.kt — foreground service, который держит плавающую панель.
- OverlayController.kt — WindowManager, открытие/сворачивание панели, чат, кнопки, позиция плавающего handle, сохранение истории и состояние аватара.
- VoiceController.kt — Android SpeechRecognizer и TextToSpeech.
- CharacterAvatarView.kt — рисуемый Canvas-аватар и базовая анимация.
- ChatAdapter.kt + item_chat_*.xml — сообщения чата.
- view_overlay_panel.xml — основная разметка панели.

## Порядок продолжения

1. Сначала решить IME/клавиатуру; отдельное разрешение на изменения OverlayController.kt обязательно.
2. Изменять только минимально необходимый участок, не трогать отправку текста и сохранение истории.
3. Проверить полный путь: открыть панель → фокус поля → клавиатура → поле и нижние кнопки видимы → закрыть клавиатуру → панель возвращается в корректное положение.
4. После изменения — commit в main, дождаться GitHub Actions, проверить artifact.
5. Только после проверки клавиатуры возвращаться к согласованным визуальным этапам аватара/чата.


## 2026-12-10 — STT error feedback и watchdog

Пользователь разрешил изменить только `VoiceController.kt` для диагностики ошибок STT и сброса зависшего прослушивания.

- onError показывает локализованную причину, числовой код и описание режима/обнаруженной системной службы (если пакет доступен).
- Ошибки синхронного запуска/остановки показывают тип и текст исключения.
- Отдельный listener на сессию с session ID игнорирует запоздавшие callback.
- Watchdog: 15 секунд на запуск, 90 секунд на сессию, 15 секунд после окончания речи или stop. По тайм-ауту recognizer уничтожается, состояние очищается, аватар получает onListeningChanged(false).
- Изменён только VoiceController.kt из кода. OverlayController.kt, MainActivity.kt, OverlayForegroundService.kt, Manifest/permissions, submitUserText(), persistChatMessages(), TTS и автоотправка не затрагивались.
- CI не заменяет ручную проверку STT на Huawei Nova 12s и фактическую проверку ru-RU provider.


## 2026-12-10 — уточнение STT-индикатора и повторного нажатия

- По сообщению пользователя, прежний APK зажигал кольцо аватара, но не распознавал речь и не выключал индикатор; теперь кольцо не появляется.
- До изменения onListeningChanged(true) вызывался до startListening(): кольцо могло включиться до готовности службы. При отсутствии terminal callback оно сохранялось до watchdog; первый tap лишь вызывал stopListening и ждал callback/timeout.
- Если индикатор сейчас не появляется, возможны ранний отказ проверки permission/availability или быстрый callback ошибки. Отсутствие кольца само по себе не доказывает отсутствие click; runtime-причина без логов Huawei неизвестна.
- Теперь кольцо включается только после onReadyForSpeech(). Первый повторный tap вызывает stopListening, немедленно гасит индикатор и ждёт результат ограниченное время; второй tap при отсутствии завершения завершает старую сессию и запускает новую.
- Поздние callback старой сессии отсекаются session ID. Существующие тайм-ауты и вывод ошибок сохранены.
- Из исходников приложения изменён только VoiceController.kt; остальные контроллеры, Manifest/permissions, submitUserText(), persistChatMessages(), TTS и автоотправка не менялись.
- Проверка на Huawei ещё не выполнена; CI подтверждает только сборку.


## 2026-12-10 — визуальный индикатор кнопки микрофона

- Пользователь отдельно разрешил изменить только визуальную реакцию `microphoneButton` в `OverlayController.kt`; вся остальная логика контроллера остаётся защищённой.
- Состояние `microphoneListening` обновляется callback `VoiceController.onListeningChanged`. Для активного состояния исходный бирюзовый drawable сохраняется как нижний слой, поверх добавляются полупрозрачная подсветка и белая рамка 3dp. Для inactive исходный drawable восстанавливается.
- Ссылка на кнопку очищается при закрытии панели; актуальный флаг состояния применяется при повторном создании панели.
- Изменён только `OverlayController.kt`; `VoiceController.kt`, `view_overlay_panel.xml`, Manifest, отправка/сохранение чата, TTS и автоотправка не затронуты.
- Коммит кода: `0b5d165d6983a9d077d07d0ffdd0863a8fb1aaf6f30936e4dcc7388bcd82d004`. CI и ручной Huawei тест фиксируются отдельно.


## Срез сборок и очереди — 2026-12-10

- IME geometry: `22ce01a`, Actions #73 SUCCESS, artifact `16376890966`.
- STT listener diagnostics, watchdog and reset: `f078b21` (documentation result `a6cb99e`), Actions #78 SUCCESS, artifact `16379116637`.
- Microphone button highlight: `0b5d165`, Actions #89 SUCCESS, artifact `16383860635`.
- Documentation-only Actions #94 (`3f472ab`) and #96 (`cfaf5dc`) both SUCCESS.
- Runtime verification on Huawei Nova 12s remains pending for keyboard geometry, STT behavior and microphone-button highlight.
- Separate future tasks: investigate speech output without RHVoice; design a new 2D avatar and app icon. Do not start these as part of the current verification step.


## 2026-12-10 — исправление отклика микрофона и диагностика STT

- По прямому ТЗ изменены только `VoiceController.kt` и визуальная часть кнопки/аватара в `OverlayController.kt`.
- Commit: `d4a237b77b015a1148f84737bf233ad7648a4d6b5a5f76a535e1b78462f8ceaf`; Actions #103 SUCCESS; artifact `16388030650`.
- STARTING показывается сразу при входе в toggleListening; LISTENING — только после onReadyForSpeech; STOPPING и IDLE сбрасывают визуальное состояние корректно.
- Добавлены sessionId-логи, этапы, MIC_TAP, onError code, provider/mode details, offline flag и watchdog diagnostics.
- Существующий backend selection и EXTRA_PREFER_OFFLINE=true оставлены без изменений; фактический provider на Huawei пока не установлен.
- Diff: только два разрешённых исходника. Защищённые методы, TTS, автоотправка, Manifest/permissions, Activity/Service, XML и CharacterAvatarView не менялись.
- Huawei Nova 12s runtime test pending; CI SUCCESS доказывает только сборку.
