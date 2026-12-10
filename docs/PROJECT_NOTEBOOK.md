# ⚡ БЛОК БЫСТРОГО СТАРТА

- **Проект:** Ivan AI Android; https://github.com/serjgoo852/ivan-ai-android
- **Код main:** f77dde6 — IME coordinate fix в OverlayController.kt.
- **Actions #67:** SUCCESS; run https://github.com/serjgoo852/ivan-ai-android/actions/runs/48491718145.
- **APK #67:** artifact 16375167572; 4,677,689 bytes; SHA-256 03ea57458b731acc1e3c8175a283a143b606704a029654986830fa046f969bca; expires 2026-12-17.
- **Важно:** commit #67 (072eb10) документационный; код приложения не менялся относительно f77dde6.
- **Ручной тест APK #67 на Huawei:** FAIL — положение панели и прежний нижний зазор не изменились; «МИКРОФОН» не работает.
- **IME:** текущий callback onEnd + rootWindowInsets не дал фактической коррекции на Huawei; точный runtime-сбой неизвестен.
- **Зазор:** PANEL_MARGIN_DP=8dp заложен в расчёт; это небольшой намеренный отступ, не объяснение отсутствия сдвига панели.
- **Микрофон:** microphoneButton → VoiceController.toggleListening(); Android SpeechRecognizer, RECORD_AUDIO/isRecognitionAvailable, on-device при доступности, иначе системный.
- **STT:** ru-RU; EXTRA_PREFER_OFFLINE не гарантирует offline. Toast/аватар предусмотрены, отдельного индикатора кнопки нет.
- **Huawei без GMS:** вероятна проблема системного STT backend; точная runtime-причина не установлена. Яндекс диктовка использует отдельный путь; RHVoice — TTS.
- **Защищено:** VoiceController, MainActivity, OverlayForegroundService, OverlayController, Manifest/permissions, submitUserText, persistChatMessages, TTS, автоотправка.
- **Разрешение:** любые правки защищённой зоны — только после отдельного прямого разрешения.
- **Дальше:** сначала согласовать отдельные точечные разрешения на STT и IME; до этого код не менять.
- **Правило:** разделять CI SUCCESS и ручной тест; не просить скриншоты.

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
