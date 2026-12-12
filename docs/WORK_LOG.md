## 2026-12-10 — Huawei STT timeout: диагностика Toast (кодовый commit 33e4cfd)

1. Получен ручной результат Huawei Nova 12s: Toast о timeout «служба не подтвердила запуск», sessionId=5; статус вернулся к «Ожидаю», подсветка снята. Это подтверждает срабатывание watchdog и UI reset, но не причину отказа службы.
2. Перечитан VoiceController.kt из main. При API 31 on-device recognizer выбирается только при isOnDeviceRecognitionAvailable(context)==true; иначе создаётся обычный system recognizer. isRecognitionAvailable() проверяет наличие доступной службы, а не успешную готовность backend.
3. Intent задаёт ru-RU, LANGUAGE_PREFERENCE ru-RU, EXTRA_PREFER_OFFLINE=true. Offline extra является предпочтением; поддержка локальной модели для ru-RU не гарантируется.
4. resolvedServiceCandidate и recognitionServices получаются через PackageManager и являются кандидатами/списком видимых служб, а не подтверждением фактически выбранного backend.
5. Исходная Toast строка передавала всю длинную диагностическую строку (stage, sessionId, errorCode, provider mode, onDeviceAvailable, offline flag, service candidate и список сервисов); Android Toast визуально обрезал её. Полная строка записывалась в Logcat под IvanAI.STT.
6. Точечная правка только VoiceController.kt: полный STT_TIMEOUT diagnostic сохраняется в Logcat; пользовательский Toast теперь компактный — sessionId, watchdog stage, mode, offline=true, resolvedServiceCandidate. Для разных watchdog причин stage определяется из фактической причины, не захардкожен только под startup.
7. Кодовый commit: 33e4cfd3b4c2709228f64b7a593611cf10ee422442881544d33c7df8d14ba8aa. GitHub read-back blob: 12f5168fc3e388e9389fbb5e0c4eb60a028e051385be7cbfa589a2518594a37f; commit diff содержит только VoiceController.kt.
8. Actions #106 запущен для этого commit; conclusion и APK artifact на момент записи ещё не получены. Не считать сборку подтверждённой до SUCCESS.
9. Huawei уже подтвердил startup timeout, но не установлен фактический provider и не доказана связь timeout с EXTRA_PREFER_OFFLINE. Следующий тест — установить APK только после #106 SUCCESS и сообщить короткий Toast (mode/service) плюс изменилось ли поведение. Защищённые функции и файлы не затронуты.

# WORK_LOG — Ivan AI Android

## 2026-12-10 — исправление микрофона и диагностика STT (Actions #103)

1. Перед изменениями проверены актуальный `main` HEAD `8a425e46731627734855d2601d915ed08525a9a296d664fca210fa6a63834c12`, пять проектных журналов и исходники VoiceController.kt, OverlayController.kt, CharacterAvatarView.kt, view_overlay_panel.xml. Также сверены MainActivity.kt, OverlayForegroundService.kt и AndroidManifest.xml.
2. Подтверждено по исходнику: `microphoneButton.setOnClickListener` вызывает `voiceController.toggleListening()`, но runtime-прохождение клика на Huawei до исправления не было доказано. До правки визуальное состояние менялось только callback onReadyForSpeech().
3. По прямому ТЗ внесены изменения только в VoiceController.kt и визуальное состояние микрофона/аватара в OverlayController.kt.
4. VoiceController получил состояния IDLE/STARTING/LISTENING/STOPPING. Вход в toggleListening() логируется как `MIC_TAP` до permission/availability checks. Запуск и callback-этапы фиксируются с sessionId; поздние callback старых сессий отсекаются.
5. Диагностика включает этап, числовой SpeechRecognizer error code для onError, исключение при наличии, on-device/system mode, доступность on-device, EXTRA_PREFER_OFFLINE=true, resolvedServiceCandidate и видимые RecognitionService package candidates. Кандидат службы не выдаётся за подтверждённый runtime backend.
6. STARTING даёт мгновенную янтарную подсветку кнопки и временное состояние THINKING аватара; LISTENING включается только после onReadyForSpeech() и сохраняет бирюзовую подсветку с белой рамкой 3dp. STOPPING/IDLE/error/timeout сбрасывают индикацию.
7. Сохранены ru-RU, EXTRA_PREFER_OFFLINE=true, выбор on-device/system, действующая схема stop/retry и обработка распознанного текста. Не менялись submitUserText(), persistChatMessages(), TTS/озвучка, автоотправка STT, AndroidManifest.xml/permissions, MainActivity.kt, OverlayForegroundService.kt, CharacterAvatarView.kt и XML.
8. Commit `d4a237b77b015a1148f84737bf233ad7648a4d6b5a5f76a535e1b78462f8ceaf`; GitHub read-back подтвердил оба исходника и diff ровно из двух файлов.
9. Actions #103 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48513675552. APK artifact `ivan-ai-android-debug`, ID `16388030650`.
10. Ручная проверка Huawei Nova 12s ещё не выполнена. Не заявлять, что STT исправлен, пока пользователь не проверит клик, STARTING/LISTENING, stop/retry, error/timeout/reset и фактическое распознавание.


## Срез проекта на 2026-12-10 — актуализирован перед передачей чата

Репозиторий: https://github.com/serjgoo852/ivan-ai-android  
Ветка: `main`; текущий HEAD перед этой записью: `cfaf5dc75fd42cfd1e9dbf2eb21f569938995ec9429e90eac6c6555d578ba0bd`. Последний кодовый commit: `0b5d165d6983a9d077d07d0ffdd0863a8fb1aaf6f30936e4dcc7388bcd82d004`.  
IME: `22ce01a`, Actions #73 SUCCESS, artifact `16376890966`. STT: `f078b21` / документационный `a6cb99e`, Actions #78 SUCCESS, artifact `16379116637`. Подсветка кнопки: `0b5d165`, Actions #89 SUCCESS, artifact `16383860635`. Документационные Actions #94 и #96 — SUCCESS.  
Все три runtime-направления требуют ручного подтверждения на Huawei Nova 12s; CI подтверждает только сборку.

## Предыстория Android

- 2026-11-24 был создан отдельный private-репозиторий serjgoo852/ivan-golos-android для Android-голоса; целевое устройство — Huawei nova 12s, сборка планировалась облачно, без ноутбука.
- В ранних CI-сборках того отдельного проекта возникали несовместимости Java/Kotlin и две ошибки кода; исправления были внесены, третья сборка запускалась (run 45323010383). Не смешивать этот старый репозиторий с текущим ivan-ai-android.
- На телефоне установлен RHVoice, голос Mikhail ранее выбирался для TTS. RHVoice — синтезатор речи (TTS), он не является автоматически службой распознавания речи (STT).

## Текущий репозиторий: основание и CI

### 2026-12-10 — создание приложения и основы интерфейса

- Инициализирован текущий репозиторий ivan-ai-android; ранние коммиты добавили Gradle-конфигурацию, Manifest, MainActivity, foreground overlay service, avatar/chat classes, drawable и layout ресурсы.
- Текущая конфигурация подтверждена чтением app/build.gradle.kts: namespace/applicationId com.ivan.ai; compileSdk 34; minSdk 26; targetSdk 34; versionName 0.1.0; Java/Kotlin target 17; ViewBinding включён. AGP 8.5.2, Kotlin 2.0.10; CI использует Gradle 8.7 и Java 17.
- Первые Actions-запуски массово падали на checkout. Логи показывали fatal: couldn't find remote ref <commit SHA>: workflow пытался checkout commit SHA как branch/ref.
- Workflow был исправлен на checkout main; для SHA-256 формата Git репозитория добавлена настройка git config --global init.defaultObjectFormat sha256 (commit ca533256). Это устранило раннюю проблему checkout.
- Для повторяемой подписи debug APK настроена постоянная подпись через GitHub Secrets: ANDROID_DEBUG_KEYSTORE_BASE64, ANDROID_DEBUG_KEYSTORE_PASSWORD, ANDROID_DEBUG_KEY_ALIAS. Workflow валидирует keystore и alias до сборки. Были промежуточные итерации конфигурации секрета/ключа и удалён временный workflow генерации ключа; актуальный workflow — .github/workflows/android-debug.yml.
- В одном из неуспешных запусков после добавления голоса компилятор сообщил о повторном импорте ContextCompat в MainActivity.kt. Исправлено коммитом 8b98c2bd (удалён дублирующий import). После этого CI стал зелёным для voice baseline.

### Ключевые коммиты текущего репозитория (в порядке работы)

- 89c53c4 — Initial commit.
- 2601123 и последующие коммиты начальной серии — Gradle build configuration.
- 85aeb4c — Android Manifest, entry point и overlay service.
- 8ecff40 — avatar, chat adapter, overlay window controller.
- dbad69b — overlay backgrounds и main activity layout.
- c522a04 — chat item и floating overlay layouts.
- 9fda280 — app theme и локализованные UI resources.
- 17b2b9d — разрешение overlay-панели получать ввод с клавиатуры; в текущем коде окно использует фокусируемый WindowManager.LayoutParams.
- ca53325 — Git SHA-256 checkout compatibility.
- 0d35aa9 — draggable overlay handle и animated avatar UI; 4 состояния аватара, перемещение и snap handle к краю, сохранение положения.
- 73494d0, 1d7cac3, f728103, 7fdd9fc, 62a34ab, d5f0bf9 — последовательные изменения постоянной debug-подписи и workflow checkout; после промежуточных ошибок получен стабильный CI.
- 5506dcc — улучшена отправка сообщений и сохранение истории.
- 8ddded0 — первичная реализация Android SpeechRecognizer и TextToSpeech.
- 8b98c2b — исправлен повторный import ContextCompat; voice baseline build зелёный.
- d116a51 — яркая цветовая палитра и обновление overlay layouts (этап цветового редизайна).
- a72388b — кнопка звука расширена с 42dp до 68dp после жалобы на сжатую надпись.
- 1dad822 — кнопка звука дополнительно расширена до 82dp и 48dp по высоте; добавлены явное центрирование, одна строка, ellipsize=none и уменьшенный внутренний padding.

## Голосовой функционал (кодовая реализация)

- VoiceController создаёт TextToSpeech, устанавливает Locale ru-RU и использует системный TTS-движок; если RHVoice выбран в системных настройках как preferred engine, Android может направлять озвучивание через него.
- STT использует Android SpeechRecognizer: сначала проверяет разрешение RECORD_AUDIO и SpeechRecognizer.isRecognitionAvailable(context); на API 31+ выбирает on-device recognizer, если SpeechRecognizer.isOnDeviceRecognitionAvailable вернул true, иначе стандартный системный recognizer.
- Intent распознавания: ru-RU, free-form, EXTRA_PREFER_OFFLINE=true (это предпочтение, а не гарантия офлайн-режима), partial results выключены, один результат.
- Успешный результат передаётся в callback отправки текста. В OverlayController кнопка microphoneButton вызывает voiceController.toggleListening().
- Ошибки распознавания переводятся в Toast: permission, service unavailable, audio, network, no match, busy, timeout и другие.
- Важно: наличие RHVoice подтверждает только TTS-часть, не наличие STT-провайдера. На Huawei без GMS системная служба распознавания может отсутствовать/быть недоступна.
- Пользователь сообщил: на Huawei нажатие «МИКРОФОН» не даёт видимого действия/распознавания. Кодовый путь и listener существуют, но причина на устройстве не установлена. Нельзя объявлять микрофон исправленным только на основании успешной сборки. В VoiceController.kt сейчас нет диагностического Logcat-маршрута; Toast-обратная связь зависит от того, дошёл ли вызов до соответствующей ветки.

## UI редизайн и ручная проверка

Пользователь утвердил светлый, яркий, насыщенный, но не перегруженный стиль: синие/бирюзовые/изумрудные акценты; без тёмной темы и серой монотонности. Аватар должен быть крупнее и выразительнее, с мягким цветным фоном/свечением и состояниями ожидания/слушания/размышления/речи. Чат должен быть читаемым, с различимыми сообщениями пользователя и Ивана. Кнопки не должны переносить или обрезать подписи.

Согласованное разделение работы:
1. Этап 1 — цвета, drawables, layouts; сборка.
2. Этап 2 — улучшение аватара; отдельная сборка.
3. Этап 3 — визуальное оформление чата; отдельная сборка.
Не переходить к следующему этапу до успешной сборки предыдущего. Базовый avatar class и анимация уже существуют в коде; это не означает, что весь согласованный визуальный этап аватара/чата завершён.

Ручная проверка пользователем после build #38:
- Цветовой вид принят: «выглядит хорошо».
- «СВЕРНУТЬ» работает.
- «ИНТЕРНЕТ» реагирует, показывает «интернет оффлайн».
- Кнопка звука выглядит сжатой («ЗВУК V…»/многоточие), хотя обработчик переключения звука существует.
- «МИКРОФОН» не даёт видимого результата.
- Позже пользователь отдельно сообщил, что после нажатия поля ввода клавиатура Яндекс открывается, но перекрывает нижнюю часть панели: сообщения, поле ввода, «МИКРОФОН», «ОТПРАВИТЬ».

## Последние сборки

- **#38** — run 48468290252, commit d116a511, SUCCESS. Artifact ivan-ai-android-debug, 4,675,887 bytes.
- **#39** — run 48472202627, commit a72388bb, SUCCESS. Artifact 4,675,897 bytes.
- **#40** — run 48473112066, commit 1dad822d, SUCCESS. Artifact 4,675,980 bytes; SHA-256 bbc1116febd65b86a86430af1f952a733261d2a03e0cc221fef44e104eebcf45; artifact ID 16366577136; expires 2026-12-17.
- #40 завершил все шаги: checkout, Java 17, Gradle 8.7, persistent signing validation, assembleDebug, upload artifact.
- #40 Actions: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48473112066

## Текущая задача — IME / клавиатура (анализ, без кода)

Пользователь сообщил, что на Huawei Nova 12s (Android 12 / EMUI 14.2, Яндекс-клавиатура) поле ввода получает фокус и клавиатура появляется, но overlay не поднимается; нижняя часть панели и кнопки перекрываются.

Проверено в текущем OverlayController.kt:
- панель создаётся через WindowManager.LayoutParams с TYPE_APPLICATION_OVERLAY;
- флаги окна: FLAG_LAYOUT_IN_SCREEN (окно не помечено FLAG_NOT_FOCUSABLE);
- высота и ширина панели заданы фиксированными dp-значениями с ограничением по экрану;
- начальный Y вычисляется как центрирование панели по экрану;
- задан softInputMode = SOFT_INPUT_ADJUST_RESIZE.
В view_overlay_panel.xml корень — вертикальный LinearLayout match_parent; нижняя строка содержит EditText, microphoneButton и sendButton.

Предварительный вывод: SOFT_INPUT_ADJUST_RESIZE уже задан, но для TYPE_APPLICATION_OVERLAY на конкретной EMUI он не привёл к нужному перемещению/уменьшению окна. В разметке нет отдельного механизма, который перемещает WindowManager overlay при появлении IME. Надёжная адресная обработка, вероятно, потребует изменения параметров окна и/или отслеживания IME в OverlayController.kt. Изменение только XML не подтверждено как достаточное.

**Запрет до согласия:** пока пользователь не дал отдельное прямое разрешение, не менять OverlayController.kt ради IME. Также не менять VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml; не менять методы submitUserText() и persistChatMessages(). На текущем срезе по задаче клавиатуры никаких изменений кода не внесено.

## Что не считать подтверждённым

- CI green = проект собрался и APK загрузился; это не доказывает работу на Huawei.
- Звук: #40 содержит исправленную разметку, но пользователь ещё не подтвердил на телефоне, что надпись больше не обрезается.
- Микрофон: кодовая цепочка есть, но STT-провайдер и реакция на физическом устройстве не подтверждены.
- Клавиатура: проблема подтверждена пользователем; исправления ещё нет.
- Реальная AI-модель и полноценные ответы пока не подключены к текущему демонстрационному UI.


## 2026-12-10 — IME-обработка панели и сборка #45

- Владимир прямо разрешил точечно изменить только IME/window handling в `app/src/main/java/com/ivan/ai/ui/OverlayController.kt`.
- До правки повторно прочитаны текущие `OverlayController.kt`, `view_overlay_panel.xml` и журналы. Установлено: overlay использовал `TYPE_APPLICATION_OVERLAY`, фиксированную высоту 560dp, начальное центрирование и `SOFT_INPUT_ADJUST_RESIZE`; на Huawei это не предотвращало перекрытие нижней части панели Яндекс-клавиатурой.
- Commit [aed3c09](https://github.com/serjgoo852/ivan-ai-android/commit/aed3c099ef16e1e9a05bce453662b6c730c20d4e9a0f2ef56e6f1fa75eec2e63): добавлен `OnApplyWindowInsetsListener` для API 30+; при видимой IME вычисляются нижний inset клавиатуры и верхний inset status bar, окно панели переносится вверх и уменьшается по доступной высоте; при скрытии IME восстанавливаются исходные Y и высота.
- Изменён только `OverlayController.kt`. Не менялись `VoiceController.kt`, `MainActivity.kt`, `OverlayForegroundService.kt`, `AndroidManifest.xml`, XML-разметка, `submitUserText()`, `persistChatMessages()`, автоотправка речи и TTS.
- GitHub read-back проверен; diff содержит только импорты Build/WindowInsets, IME listener в `showPanel()` и константу минимальной высоты панели 240dp.
- GitHub Actions #45: SUCCESS; run https://github.com/serjgoo852/ivan-ai-android/actions/runs/48476572115. Build и upload APK завершены успешно.
- Artifact `ivan-ai-android-debug`: 4,676,364 байта; ID `16369190719`; SHA-256 `bde058de0b0aabe10874ac2b69e5abd66f0f3c0663b8143e3a85be50eabc6165`; срок хранения до 2026-12-17.
- **Ручная проверка на Huawei ещё не выполнена.** Требуется проверить: панель и нижняя строка остаются над клавиатурой; после закрытия клавиатуры исходные координаты/размер восстанавливаются. CI не является подтверждением поведения на телефоне.


## 2026-12-10 — повторная коррекция IME после ручной проверки #47

- Ручной результат Владимира на Huawei Nova 12s (Android 12/API 31, EMUI 14.2, Яндекс-клавиатура, RHVoice «Михаил»): сообщения над клавиатурой больше не скрываются; отправка «привет» приводит к текстовому и голосовому demo-ответу Ивана. Однако вводимый текст/поле ввода и кнопки «МИКРОФОН» и «ОТПРАВИТЬ» остаются под клавиатурой.
- Повторно проверены OverlayController.kt и view_overlay_panel.xml. XML: вертикальный LinearLayout; RecyclerView занимает остаток высоты через layout_weight=1; строка с EditText, microphoneButton и sendButton — последний элемент. Структура уже предусматривает закрепление строки ввода внизу; XML не менялся.
- Причина в оконной геометрии: предыдущий обработчик сочетал SOFT_INPUT_ADJUST_RESIZE с ручным изменением высоты и Y; панель позиционировалась от верхней границы, а не привязывалась нижним краем к IME.
- Commit [32f3343](https://github.com/serjgoo852/ivan-ai-android/commit/32f3343ea17b727943b960206b5cceb5acdadaf813eef36d1fe4bf2788ed24a4): изменён только OverlayController.kt. Для API 30+ выбран SOFT_INPUT_ADJUST_NOTHING, чтобы избежать дополнительного автоматического resize при ручной обработке Insets; нижний inset берётся как максимум IME/navigation bars; высота ограничивается фактически доступным пространством; нижний край панели позиционируется непосредственно над верхней границей IME. При скрытии IME возвращаются исходные panelY и panelHeight.
- Удалена искусственная минимальная высота 240dp: она могла превышать доступную область и уводить нижний край за клавиатуру при малой высоте.
- Не изменялись view_overlay_panel.xml, VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml/permissions, submitUserText(), persistChatMessages(), автоотправка распознанной речи и TTS.
- GitHub read-back проверен; commit diff содержит только IME/window handling и удаление константы минимальной высоты.
- GitHub Actions #48: SUCCESS — https://github.com/serjgoo852/ivan-ai-android/actions/runs/48478396940. Все шаги завершены успешно, включая Build debug APK и Upload debug APK.
- Artifact: ivan-ai-android-debug, 4,676,565 bytes; ID 16368979337; SHA-256 3662df3c6eb79cf2b860e67efbf9da4a33ec40d7f570184c43a607bf619b0449; expires 2026-12-17.
- Статус: CI и artifact подтверждены; физическая проверка #48 на Huawei ещё ожидается. Проверить видимость вводимого текста/поля/двух кнопок и восстановление исходного положения панели после закрытия клавиатуры.


## 2026-12-10 — устранение дрожания IME и видимости строки ввода

- Ручной результат Владимира после установки сборки #49 на Huawei Nova 12s (Android 12/API 31, EMUI 14.2, без GMS, Яндекс-клавиатура): при открытии клавиатуры интерфейс начинает сильно дрожать; поле ввода и кнопки «МИКРОФОН»/«ОТПРАВИТЬ» остаются скрытыми; после закрытия IME панель возвращается в исходное состояние.
- Уточнение по нумерации: #49 была документационной сборкой, содержала тот же код приложения, что #48. Ручной результат относится к коду IME из #48.
- Повторно проверены OverlayController.kt и view_overlay_panel.xml. XML — вертикальный LinearLayout: header, RecyclerView с layout_weight=1, последняя строка EditText + microphoneButton + sendButton. Сама структура корректна для закрепления строки ввода внизу; XML не менялся.
- Причина дрожания в коде: updateViewLayout() вызывался непосредственно внутри OnApplyWindowInsetsListener. Изменение геометрии окна могло вызывать повторный dispatch Insets и повторный перерасчёт. Дополнительная проблема — использование screenHeight из displayMetrics вместе с inset значением, относящимся к оконной геометрии.
- Commit [872ea31](https://github.com/serjgoo852/ivan-ai-android/commit/872ea3118fccf4ae59ffa25d874a6038730317f197a007c18f861f7da0e6e0e9): изменён только OverlayController.kt.
  - Добавлены локальные флаги imeAdjustmentApplied и imeAdjustmentPending.
  - Изменение WindowManager отложено через panelRoot.post, после текущего dispatch Insets.
  - Перемещение/изменение высоты происходит один раз на переходе IME hidden→visible; повторные callbacks при открытой клавиатуре игнорируются.
  - Положение верхней границы IME рассчитывается от стабильных windowManager.maximumWindowMetrics.bounds, а не displayMetrics.heightPixels.
  - При переходе IME visible→hidden исходные panelY и panelHeight восстанавливаются однократно.
  - Флаг applied выставляется до updateViewLayout, чтобы повторный callback не запускал второй resize.
- Не менялись view_overlay_panel.xml, VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml/permissions, submitUserText(), persistChatMessages(), автоотправка речи и TTS.
- GitHub read-back и diff проверены: один изменённый файл приложения — OverlayController.kt.
- GitHub Actions #50 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48484507899. Шаги Build debug APK и Upload debug APK завершились успешно.
- Artifact ivan-ai-android-debug: 4,677,797 bytes; ID 16371038485; SHA-256 6291ef21c080bf66f4184fe9112eb88ff0f767607a3a7719bc05b4441e2e8f9c; expires 2026-12-17.
- Статус: код собран, artifact загружен; физическая проверка #50 на Huawei ожидается. Проверить отсутствие дрожания, видимость поля/вводимого текста/двух кнопок и возврат исходной геометрии после закрытия IME.


## 2026-12-10 — повторная коррекция IME после ручной проверки #50

- Владимир проверил APK #50 на Huawei Nova 12s: дрожание полностью исчезло; при открытой Яндекс-клавиатуре нижняя строка ввода, поле и кнопки «МИКРОФОН»/«ОТПРАВИТЬ» остались скрыты.
- Разбор diff #50 относительно #48 выявил две регрессии/ошибки: (1) #50 захватывал imeBottom из первого callback, который может быть промежуточным значением анимации клавиатуры; после установки imeAdjustmentApplied=true последующие финальные Insets игнорировались; (2) из расчёта удалён max(IME bottom, navigationBars bottom), присутствовавший в #48.
- Исправление в ветке fix/ime-animation-stable, кодовый commit [78390ca](https://github.com/serjgoo852/ivan-ai-android/commit/78390ca40b1dbb5afd6b08ec26e234e6ef6efe7b99c328d20a0cba696e1b3ac5): вместо захвата первого OnApplyWindowInsetsListener значения используется WindowInsetsAnimation.Callback.onEnd; затем через View.post читаются финальные rootWindowInsets. Нижний inset рассчитывается как max(IME, navigation bars); геометрия изменяется один раз после окончания анимации, а исходные Y/height восстанавливаются после hide-анимации.
- Изменён только app/src/main/java/com/ivan/ai/ui/OverlayController.kt. view_overlay_panel.xml не менялся; строка ввода уже является последним элементом вертикальной разметки.
- Защищённые файлы/функции не менялись: VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml/permissions, submitUserText(), persistChatMessages(), автоотправка речи и TTS.
- Read-back и commit diff проверены. Изменение пока находится в ветке fix/ime-animation-stable; сборка нового кода ещё не запускалась. После merge в main проверить Actions и APK artifact.
- Физическую проверку считать незавершённой до ручного теста нового APK на Huawei: отсутствие дрожания, полная видимость строки ввода и двух кнопок над IME, восстановление исходной геометрии после закрытия клавиатуры.


## 2026-12-10 — компиляционная ошибка #52 и точечная коррекция

- Actions #52 для PR #1 остановилась на :app:compileDebugKotlin. Точная ошибка: анонимный WindowInsetsAnimation.Callback не реализует обязательный abstract member onProgress.
- Ошибка вызвана неполной реализацией callback-контракта; до Gradle build setup, checkout, Java/Gradle и проверка signing secrets прошли.
- Создана ветка fix/ime-animation-callback-contract от актуального main. Commit [ad60574](https://github.com/serjgoo852/ivan-ai-android/commit/ad60574dda91511368f4ed80b82d5470c52a827a7d3a62f874581940ff5fa23c) добавляет override onProgress(insets, runningAnimations): WindowInsets = insets.
- Исправление не меняет расчёт IME, момент применения геометрии, логику возврата панели или любые защищённые функции.
- Следующий шаг: PR #2, Actions #53, проверить Build debug APK и Upload debug APK; до зелёной сборки APK не выдавать.


## 2026-12-10 — успешная сборка исправления IME

- PR #2 объединён в main; итоговый commit [da9f477](https://github.com/serjgoo852/ivan-ai-android/commit/da9f477ba272352915245ba74dedbde8d8c621e0c47e1486f0f3a13d2dbc6f2d).
- Actions #52 FAILURE была вызвана отсутствующим обязательным методом WindowInsetsAnimation.Callback.onProgress; commit #2 добавил passthrough onProgress(insets, runningAnimations) = insets.
- Actions #54 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48486377365. Build debug APK и Upload debug APK завершились успешно.
- Artifact ivan-ai-android-debug: 4,677,690 bytes; ID 16373052575; SHA-256 f1637894e97049e0a594f6258a71f711dcaf200fc1aa874f47d863b931ad259c; expires 2026-12-17.
- Физическая проверка нового APK #54 на Huawei Nova 12s ещё не выполнена. Проверить отсутствие дрожания, видимость поля/вводимого текста/обеих кнопок над IME и восстановление исходной геометрии после закрытия клавиатуры.


## 2026-12-10 — повторное исправление IME по результату ручной проверки APK #54

- Владимир проверил APK #54 на Huawei Nova 12s: «ЗВУК ВКЛ», шапка и верхние сообщения видны; клавиатура закрывает нижние сообщения и полностью перекрывает поле ввода, «МИКРОФОН» и «ОТПРАВИТЬ». Дрожания нет.
- Повторная проверка OverlayController.kt и view_overlay_panel.xml: разметка корректна — вертикальный контейнер, RecyclerView с layout_height=0dp и layout_weight=1, строка ввода последним дочерним элементом. Изменять XML не требуется.
- Найдена ошибка системы координат в старом расчёте: WindowInsets.getInsets(Type.ime()).bottom относится к текущему окну, но код вычитал его из maximumWindowMetrics.bounds.bottom (нижняя координата всего дисплея). Для плавающего окна это смешение координат завышает рассчитанный imeTop; в итоге targetHeight мог остаться равен исходному, а targetY — не измениться. Это объясняет отсутствие видимого подъёма/ужатия в #54.
- Новая реализация в ветке fix/ime-window-local-coordinates, commit [f7ceb90](https://github.com/serjgoo852/ivan-ai-android/commit/f7ceb90874afc1179ebf38957993615787f3f7e5c07afe20f2794430c8b4e97b): фильтруется только IME-анимация; после onEnd и View.post читаются финальные insets; экранный IME top = screenY окна + фактическая высота view − imeBottom. Верх панели сохраняется, высота окна сокращается до пространства над клавиатурой; если минимальная высота 160dp не помещается, панель сдвигается вверх. Нижняя строка остаётся последним элементом, RecyclerView автоматически сжимается благодаря weight=1. После hide восстанавливаются исходные panelY/panelHeight.
- Обновление WindowManager остаётся однократным на переход, latch выставляется до updateViewLayout; не используется повторный расчёт по каждому кадру.
- Изменён только OverlayController.kt в коде приложения. view_overlay_panel.xml проверен, но не изменён. VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml/permissions, submitUserText(), persistChatMessages(), TTS и автоотправка речи не затронуты.
- GitHub read-back/diff и Actions ожидаются после PR. Физическая проверка нового APK на Huawei обязательна; CI не доказывает результат на устройстве.


## 2026-12-10 — IME coordinate fix merged; Actions #58 SUCCESS

- PR #4 объединён в main. Итоговый кодовый commit [f77dde6](https://github.com/serjgoo852/ivan-ai-android/commit/f77dde61b4dfa5c25b8d553b74ecee664a5498f9d8db9b85c8d1a66840788e8a).
- GitHub Actions #58 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48489244918. Checkout, Java 17, Gradle 8.7, signing secrets validation, Build debug APK и Upload debug APK завершились успешно.
- Artifact ivan-ai-android-debug: 4,677,697 bytes; ID 16373382373; SHA-256 29f57705f974c942701f956f9e080ace03c5dd21ddc69892365eba8acba8ad32; expires 2026-12-17.
- Read-back main подтверждает формулу screenY(view) + view.height - imeBottom, IME-only animation filter, однократное обновление и возврат исходных Y/height. view_overlay_panel.xml не менялся.
- Следующий шаг: ручная проверка APK #58 на Huawei Nova 12s. Подтвердить видимость всех сообщений над клавиатурой, поля ввода и обеих кнопок, отсутствие дрожания и возврат панели после hide. CI success не является подтверждением поведения на телефоне.


## 2026-12-10 — диагностика кнопки «МИКРОФОН» на Huawei без GMS

- По GitHub main перечитаны: `OverlayController.kt`, `VoiceController.kt`, `MainActivity.kt`, `view_overlay_panel.xml`. Файлы/разрешения не изменялись.
- Привязка подтверждена: `microphoneButton.setOnClickListener { voiceController.toggleListening() }`.
- VoiceController использует Android `SpeechRecognizer`. До запуска проверяет `RECORD_AUDIO` и `SpeechRecognizer.isRecognitionAvailable(context)`. На API 31 создаёт `createOnDeviceSpeechRecognizer` только если `isOnDeviceRecognitionAvailable` вернул true; иначе вызывает `createSpeechRecognizer`.
- Intent просит распознавание `ru-RU`, free-form, `EXTRA_PREFER_OFFLINE=true`, без partial results. Offline extra — preference, а не гарантия локального STT.
- Ошибки должны показываться Toast; после подготовки recognizer вызывается `onListeningChanged(true)`, отображающий состояние LISTENING аватара. Отдельной визуальной реакции самой кнопки не предусмотрено.
- MainActivity запрашивает RECORD_AUDIO при запуске overlay. При отказе запуск сервиса всё равно продолжается; VoiceController не вызывает системный запрос повторно, а показывает Toast при нажатии.
- Разница с Яндекс-клавиатурой: её диктовка может использовать собственный STT/backend и не доказывает наличие или работоспособность системного Android SpeechRecognizer. RHVoice — только TTS.
- Вывод: wiring кнопки корректен; вероятная проблема — отсутствие/неработоспособность системного STT backend на устройстве без GMS либо отсутствие заметной индикации/невидимый Toast. Точная runtime-причина не установлена статическим анализом.
- Варианты без правки кода: проверить разрешение микрофона Ivan AI в настройках; установить/включить совместимый системный русский STT сервис, если доступен; временно диктовать через микрофон Яндекс-клавиатуры.
- Изменения VoiceController.kt требуют отдельного прямого разрешения пользователя. Никаких изменений кода приложения, Manifest, permissions, TTS, автоотправки, submitUserText или persistChatMessages не выполнено.


## 2026-12-10 — ручной тест APK #67: IME и микрофон не исправлены

- Пользователь переустановил и проверил APK из Actions #67 на Huawei Nova 12s (Android 12/API 31, EMUI 14.2, без GMS, Яндекс-клавиатура, RHVoice «Михаил»).
- Ручной результат: видимых изменений нет; положение overlay при открытой клавиатуре и нижний зазор/щель остались прежними. Кнопка «МИКРОФОН» по-прежнему не работает; диктовка работает только через микрофон Яндекс-клавиатуры.
- Проверен Actions run #67: SUCCESS, job Assemble Android debug APK — success. Run https://github.com/serjgoo852/ivan-ai-android/actions/runs/48491718145.
- Artifact ivan-ai-android-debug: ID 16375167572; 4,677,689 bytes; SHA-256 03ea57458b731acc1e3c8175a283a143b606704a029654986830fa046f969bca; expires 2026-12-17.
- Сборка #67 собрана с head commit 072eb10a7601c4aefcaad685b582992880a7941ddc712330264779990b66ebc1. Его diff — документационное изменение `docs/ERROR_PREVENTION_REGISTER.md`; код приложения не менялся. OverlayController остаётся на f77dde6. Поэтому #67 не содержала нового исполняемого исправления IME или STT.
- В OverlayController.kt кодовый путь IME ожидает onEnd именно IME-анимации, затем через post читает rootWindowInsets, isVisible(ime), ime bottom и пересчитывает координаты. Ручной тест доказывает, что данный путь не дал ожидаемого эффекта на Huawei. Статически нельзя установить, не пришёл ли callback, не стал ли IME visible в overlay insets, или расчёт дал прежнюю геометрию; runtime diagnostics отсутствуют.
- В расчёте есть PANEL_MARGIN_DP=8dp, то есть небольшой намеренный отступ от верхнего края IME. Он сам по себе не объясняет отсутствие сдвига/уменьшения панели и не должен объявляться исправлением зазора.
- Микрофон: wiring подтверждён ранее; VoiceController использует Android SpeechRecognizer. Пользовательский тест подтверждает, что фактический ввод через кнопку на Huawei не работает. Вероятная проблема — системный STT provider/backend или поддержка ru-RU на прошивке без GMS; точная ошибка не известна, поскольку callback error code/runtime log не получен. Яндекс-клавиатура имеет независимый STT путь; RHVoice — TTS.
- Никаких изменений приложения/защищённых файлов/разрешений в этой сессии не выполнено. Для следующей диагностики/исправления требуется отдельное прямое разрешение на VoiceController.kt и отдельное разрешение на OverlayController.kt (IME).

## 2026-12-10 — IME/window handling correction

**Authorization:** direct permission to diagnose and modify only IME/window handling in `OverlayController.kt`.

**Baseline:** main HEAD `caf106c97a1c887fee7999c9276d7b149926f40256f3ea93b014ec2ba47e848b`; Actions #72 SUCCESS. APK #67 manual Huawei test: panel position and lower gap unchanged.

**Static diagnosis:**
- The prior implementation waited only for `WindowInsetsAnimation.Callback.onEnd`.
- It then read `view.rootWindowInsets`, which may still reflect the previous IME visibility state.
- There was no `OnApplyWindowInsetsListener` fallback if animation dispatch was missing for the overlay/keyboard combination.
- The previous calculation used the live view bottom, which changes after resizing and is unsafe as a repeated reference.

**Change in this commit:**
- Added a shared, idempotent IME geometry routine.
- Added `OnApplyWindowInsetsListener` as a fallback and cached the latest insets during animation.
- On animation end, prefer cached final insets over potentially stale `rootWindowInsets`.
- Preserve a stable original screen-space bottom reference; reset it after IME hide.
- Update WindowManager layout only when target y/height differ, preventing a no-op update loop.
- Preserve the 8dp panel-to-IME margin and restore original panel geometry after IME hide.

**Scope check:** no edits to VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml/permissions, submitUserText(), persistChatMessages(), TTS, or speech auto-send.

**Verification status:** source change committed separately; GitHub read-back and Actions result recorded after commit. CI success does not establish Huawei runtime success; manual APK test is still required.

**Final CI result:** GitHub Actions #73 completed `SUCCESS` for commit `22ce01a963582d7dd815b79b313d2e25863505a9c69b1838feedc384d89cfce0`: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48494448011

**Artifact:** `ivan-ai-android-debug`; ID `16376890966`; 4,678,272 bytes; SHA-256 `7f83742f7d91ae169846a3a027adf3993611010fe8395601d686ca53420b96ca`; expires 2026-12-17.

**Device status:** not yet tested on Huawei. Do not mark the IME issue resolved until the user confirms panel movement, bottom margin, control visibility, and restoration after keyboard close.

## 2026-12-10 — статическая диагностика кнопки «МИКРОФОН» / SpeechRecognizer

**Объём:** только чтение `VoiceController.kt`, click wiring в `OverlayController.kt`, permission flow в `MainActivity.kt` и declarations в `AndroidManifest.xml`. Код приложения не изменялся.

**Факты по цепочке:**
1. `microphoneButton.setOnClickListener { voiceController.toggleListening() }` присутствует в `OverlayController.showPanel()`. Ошибки привязки кнопки в исходнике не обнаружено.
2. Manifest содержит `RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE` и package visibility query для `android.speech.RecognitionService`.
3. `MainActivity` запрашивает `RECORD_AUDIO` при запуске overlay. При отказе permission callback всё равно запускает overlay service; `VoiceController` не запрашивает разрешение повторно, а показывает Toast при нажатии.
4. `toggleListening()` проверяет permission, затем `SpeechRecognizer.isRecognitionAvailable(context)`. Эта проверка подтверждает наличие доступной recognition service, но не гарантирует, что backend запустится, что у него есть русская модель ru-RU или что он поддерживает офлайн.
5. На Android 12/API 31 локальный recognizer выбирается только при `isOnDeviceRecognitionAvailable(context)==true`; иначе создаётся обычный системный `createSpeechRecognizer(context)`. Явный пакет/компонент STT-провайдера не выбирается.
6. Intent запрашивает `ru-RU`, free-form, `EXTRA_PREFER_OFFLINE=true`, partial results выключены, один результат. `EXTRA_PREFER_OFFLINE` — предпочтение, не гарантия offline и не установка локальной модели.
7. Синхронные SecurityException/прочие Exception обрабатываются Toast. Асинхронный `RecognitionListener.onError()` завершает сессию и показывает Toast для audio/client/permissions/network/no-match/busy/timeout; остальные коды идут в общий Toast с числовым кодом. `onResults()` завершает сессию и передаёт распознанный текст в существующий callback либо показывает Toast.
8. При подготовке recognizer вызывается `onListeningChanged(true)` до `startListening()`; callback переводит аватар в LISTENING. `onReadyForSpeech()` повторяет это состояние. Сам текст/состояние кнопки не меняются, отдельной анимации/индикатора на кнопке нет.
9. `onBeginningOfSpeech`, `onRmsChanged`, `onEndOfSpeech`, partial results и events не дают пользовательского статуса. В коде нет тайм-аута, который очищал бы зависшую сессию при отсутствии terminal callback. Пока `recognizer != null`, следующее нажатие вызывает только `stopListening()`; оно не создаёт новую сессию.
10. Поэтому статически подтверждается корректная привязка и предусмотренные ветки Toast/avatar, но не подтверждается фактическая доставка callback на Huawei. Если provider не отвечает/не присылает terminal callback, видимая кнопка остаётся прежней, а внутреннее состояние может оставаться LISTENING. Если Toast не отображается, это требует runtime-проверки; из исходника нельзя установить, был ли Toast показан ОС.

**Что не следует заключать:** отсутствие GMS само по себе не доказывает отсутствие Android SpeechRecognizer. Яндекс-клавиатура может использовать отдельный STT provider/backend; её диктовка не подтверждает доступность системной RecognitionService. RHVoice «Михаил» относится к TTS и не обеспечивает STT.

**Безопасные варианты без изменения приложения:**
- Проверить разрешение микрофона именно для Ivan AI в настройках Android.
- Проверить наличие/активацию системной службы распознавания речи и поддержку русского языка/модели на устройстве, если такая служба доступна.
- Пока использовать микрофон Яндекс-клавиатуры как рабочий обходной путь.
- Для следующего отдельного изменения (только после прямого разрешения): добавить явный UI-индикатор кнопки, видимую причину/код ошибки, ограниченный watchdog для зависшей сессии и диагностику/выбор реально установленного STT provider. Не подменять STT через RHVoice.

**Вывод:** причина на конкретном Huawei без runtime-кода ошибки/provider package/logs не установлена. Наиболее конкретная уязвимость кода — отсутствие отдельной индикации кнопки и тайм-аута на случай отсутствия callback; также availability check не проверяет ru-RU backend. В рамках этой задачи `VoiceController.kt`, `MainActivity.kt`, `OverlayController.kt`, Manifest/permissions, service, TTS, автоотправка, `submitUserText()` и `persistChatMessages()` не изменялись.


## 2026-12-10 — реализация STT error feedback и watchdog

Разрешённая область: только `VoiceController.kt` и обновление документации.

- Для каждой попытки создаётся listener с уникальным session ID; запоздавшие callback старой сессии игнорируются.
- onError показывает локализованную причину, числовой код и режим распознавания. Пакет найденной PackageManager службы помечается как обнаруженная системная служба, не как гарантированно выбранный backend.
- Синхронные ошибки start/stop показывают тип исключения и доступное описание.
- Watchdog: 15 секунд на запуск, 90 секунд активная сессия, 15 секунд на результат после конца речи/stop.
- Timeout отменяет и уничтожает recognizer, очищает session ID и вызывает onListeningChanged(false), позволяя повторное нажатие.
- Intent extras ru-RU/offline preference/partial=false/max=1 и callback onRecognized сохранены.
- Из исходников приложения изменён только VoiceController.kt. OverlayController.kt, MainActivity.kt, OverlayForegroundService.kt, Manifest/permissions, submitUserText(), persistChatMessages(), TTS и автоотправка не затрагивались.
- CI и ручной тест Huawei учитываются раздельно.


## Actions #78 — STT diagnostics/watchdog build result

- Commit: `f078b21fbc5c0d783a4545fa0750f5f3f2eaa698ae91b10a1776a73273cc5678`.
- Workflow: SUCCESS — https://github.com/serjgoo852/ivan-ai-android/actions/runs/48498716747.
- Artifact: `ivan-ai-android-debug`, ID `16379116637`, 4,680,491 bytes.
- SHA-256: `7ba15d11c14a0be1746941d7f5c28977625a524bb8799c1af241e6447e7a15a8`.
- Expiry: 2026-12-17.
- Manual Huawei verification is pending; CI is not evidence that the device STT provider supports ru-RU.


## 2026-12-10 — STT indicator lifecycle and retry correction

- Re-read current main source before editing. The listening indicator was raised before startListening(), not after service readiness.
- This could show a ring even if the service never became ready; with no terminal callback it stayed on until the watchdog. A tap called stopListening but did not clear the ring immediately.
- Changed indicator activation to onReadyForSpeech(). First tap while a session is active requests stop, clears the ring immediately, and retains a bounded result wait. A second tap while stop is still pending cancels/destroys that session and starts a fresh one.
- stopRequestedSessionId prevents late ready/beginning callbacks from reactivating the indicator; session IDs continue to reject callbacks from replaced sessions.
- Existing start/session/stop watchdogs, error-code messages, ru-RU Intent, and onRecognized route remain.
- Only application source changed: VoiceController.kt. No changes to OverlayController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml/permissions, TTS, submitUserText(), persistChatMessages(), or speech auto-send.
- Huawei runtime behavior remains unverified pending installation and user test.


## 2026-12-10 — индикатор активности кнопки микрофона

- По актуальному коду `microphoneButton` создаётся и получает click listener в `OverlayController.showPanel()`; сам запуск/остановка STT остаётся в `VoiceController.toggleListening()`.
- В `OverlayController.kt` добавлено только визуальное связывание callback `onListeningChanged` с кнопкой: состояние сохраняется в `microphoneListening`; активный вид — исходный teal drawable + полупрозрачная подсветка + белая рамка 3dp; inactive — точное восстановление исходного drawable.
- При закрытии панели ссылки на View/drawable очищаются; при повторном создании панели актуальный флаг применяется к новой кнопке.
- Кодовый commit: `0b5d165d6983a9d077d07d0ffdd0863a8fb1aaf6f30936e4dcc7388bcd82d004`. Изменён только `OverlayController.kt`.
- Не менялись `VoiceController.kt`, `view_overlay_panel.xml`, `submitUserText()`, `persistChatMessages()`, TTS, автоотправка, Manifest/permissions и другие контроллеры.
- Статусы Actions и artifact добавляются после завершения CI. Ручная проверка на Huawei Nova 12s остаётся обязательной.


## Передача чата — сводный статус 2026-12-10

- `OverlayController.kt` IME/геометрия: commit `22ce01a`; Actions #73 SUCCESS; artifact `16376890966`.
- `VoiceController.kt` STT diagnostics/watchdogs/reset: code commit `f078b21`; docs result `a6cb99e`; Actions #78 SUCCESS; artifact `16379116637`.
- `OverlayController.kt` microphone-button highlight: code commit `0b5d165`; Actions #89 SUCCESS; artifact `16383860635`.
- Documentation-only runs #94 (`3f472ab`) and #96 (`cfaf5dc`) are both SUCCESS.
- Manual Huawei Nova 12s verification is still outstanding for keyboard/panel geometry, STT ready/error/timeout/retry behavior, and the button highlight. No runtime success is claimed.
- Next steps remain separate: user verifies the APK; investigate speech output without RHVoice; create/design the new 2D avatar and app icon. Do not combine these tasks.
- Protected scope remains unchanged: `submitUserText()`, `persistChatMessages()`, TTS, speech auto-send, `AndroidManifest.xml`/permissions, and all controllers except specifically authorized narrow edits. No further changes without explicit permission.


## 2026-12-10 — Huawei #106 Toast diagnostic ordering (code commit 007b585)

1. User tested APK #106 on Huawei Nova 12s at 19:42. Toast showed "STT timeout #1; stage=waiting_onReadyForSpeech; mode=..." with the rest clipped; avatar status returned to "Ожидаю" and microphone highlight cleared.
2. This confirms watchdog timeout while waiting for onReadyForSpeech(); it does not reveal runtime mode, service candidate or offline flag.
3. Static code review: API 31+ selects createOnDeviceSpeechRecognizer() only when isOnDeviceRecognitionAvailable(context) is true; otherwise createSpeechRecognizer(context) uses the default system recognizer. isRecognitionAvailable() only discovers a service and does not guarantee backend readiness.
4. describeProvider() uses PackageManager.resolveService(Intent(RecognitionService.SERVICE_INTERFACE), MATCH_DEFAULT_ONLY) and queryIntentServices(). These are default/candidate service resolution and visible service list, not proof of the backend actually serving a session. For on-device mode the generic resolveService candidate may not identify the on-device backend.
5. The missing onReadyForSpeech() may reflect service initialization, absent/unavailable ru-RU model/backend, vendor RecognitionService behavior or another provider failure. These remain hypotheses; Huawei runtime cause is not established. EXTRA_PREFER_OFFLINE=true remains a preference.
6. Minimal change only in VoiceController.kt: Toast now starts with STT#N, mode, svcCand, offline=1 and short stage; long candidate package is capped at 24 characters. Full STT_TIMEOUT diagnostic remains in Logcat IvanAI.STT.
7. Code commit 007b58564243337b304cb441edd8809672c50b01d1b2678ea8930f656e7ed98e; GitHub read-back blob 7ab8f0a8830e5f3bc7ea7ffa924681d95233580a8b0bf96549a408459a3db6e6. Diff changes only VoiceController.kt.
8. Actions #108 completed SUCCESS. New APK has not been tested on Huawei.
9. Protected functions/files, OverlayController.kt, TTS, speech auto-send and permissions were not changed.


10. Итог Actions #108: SUCCESS для code commit 007b585; APK artifact `16391386920` (ivan-ai-android-debug). Сборка подтверждена; ручная проверка этого APK на Huawei ещё не выполнена.


## 2026-12-10 — повторная сверка main и Actions #112

- Проверен `main`: HEAD `3f34fc84f974bd56e6803b1474520ae96023d2d92e1621856f8eb2a748688f63`.
- Actions #112 (`48518649032`) завершён SUCCESS для документационного commit. Compare от кодового commit `007b585` до текущего HEAD показывает изменения только в пяти документационных файлах: `GEMINI_MEMORY.md`, `docs/PROJECT_NOTEBOOK.md`, `docs/WORK_LOG.md`, `docs/CONVERSATION_LOG.md`, `docs/ERROR_PREVENTION_REGISTER.md`; исходники приложения не менялись.
- Actions #108 (`48518040281`) — SUCCESS для кодового commit `007b585`; APK artifact `16391386920` доступен, expires 2026-12-17. SHA-256 архива artifact: `61fe4a9c4a8cd8a9378d283de28413b2991b7e73ae8a5c236ce8e3cd2c7339d1` (digest ZIP artifact, не SHA-256 извлечённого APK).
- Новый APK #108 ещё не проверен пользователем на Huawei Nova 12s. Подтверждён только предыдущий runtime timeout до `onReadyForSpeech()`; значения `mode`, `svcCand`, `offline` с новой версии отсутствуют.
- Следующий шаг без изменений кода: установить APK из Actions #108 и сообщить полный текст нового Toast. До получения этих данных provider selection и STT Intent не менять.
- Защищённая зона и исходники приложения не затрагивались.


## 2026-12-10 — Huawei STT: ручной результат #108 и контролируемый offline-flag тест

- Пользовательский тест APK #108 (скриншот 20:04): Toast читается как `STT#1 mode=system svcCand=com.google.android.go... offline=...`; значит выбран system mode, найденный PackageManager service candidate начинается с `com.google.android.go`. Полные package name, offline и stage на экране не читаются.
- Предыдущий тест на Huawei подтвердил watchdog timeout до `onReadyForSpeech()`; кнопка и аватар корректно возвращаются в состояние ожидания. Причина отсутствия callback не установлена.
- Android Developers API reference уточняет: `EXTRA_PREFER_OFFLINE=true` просит использовать только offline engine; конкретная реализация может игнорировать флаг. Это делает offline-маршрут обоснованной гипотезой, но не доказывает, что Google candidate фактически обрабатывает запрос или что GMS-зависимость является причиной.
- Минимальная правка только `VoiceController.kt`: вынесен `preferOfflineRecognition=false`; значение передаётся в Intent и диагностику. Это контролируемая проверка разрешения online/offline маршрута при сохранении system recognizer и ru-RU. Toast переставлен: mode, offline, stage, затем короткое имя service candidate. Полный лог остаётся `IvanAI.STT`.
- Code commit `0f6d23ef633aefc46d655c025743427dcee6e40255f7360188ee70091b907849`; GitHub read-back blob `cef1b780be62394940e61c705ade1d6a57406dc914d89fb7de51a0ec3b95d85c`. Compare от предыдущего HEAD подтвердил изменение только `VoiceController.kt` (10 additions/10 deletions).
- Actions #115 (`48522239330`) для code commit `0f6d23e` запущен, статус на момент записи `in_progress`; APK ещё не готов/не подтверждён.
- Не менялись `OverlayController.kt`, `submitUserText()`, `persistChatMessages()`, TTS, автоотправка STT, Manifest/permissions и другие контроллеры.
- Следующий шаг: дождаться Actions #115 SUCCESS, скачать APK artifact, установить на Huawei Nova 12s и переписать Toast полностью. Если снова timeout — получить Logcat `IvanAI.STT` через ADB; не делать дальнейших предположительных переключений.


## 2026-12-10 — итог Actions #115

- Actions #115 (`48522239330`) завершён SUCCESS для code commit `0f6d23ef633aefc46d655c025743427dcee6e40255f7360188ee70091b907849`.
- APK artifact `16393490984` (`ivan-ai-android-debug`) доступен, expires 2026-12-17.
- CI подтверждает сборку debug APK. Работа STT на Huawei после изменения `EXTRA_PREFER_OFFLINE=false` ещё не проверена.
- Следующий шаг: установить именно APK #115, проверить запуск STT и переписать Toast целиком. Если watchdog timeout повторится — извлечь полный `IvanAI.STT` Logcat через ADB.


## 2026-12-10 — Huawei RecognitionService discovery review

- Reviewed current main `VoiceController.kt`: `describeProvider()` already calls `PackageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), PackageManager.MATCH_DEFAULT_ONLY)`, extracts distinct package names and adds them to `recognitionServices=...` in `providerDescription`.
- The same provider description is included in diagnostic logs. The startup path logs it with tag `IvanAI.STT` before `startListening()`; watchdog path also logs full diagnostics.
- Read-only check of current Manifest: the matching `<queries>` intent for `android.speech.RecognitionService` already exists. Manifest is protected and was not changed.
- Huawei user-provided observation: mode=system, offline=0, stage=ready (watchdog's short code for waiting for onReadyForSpeech), svc candidate starts `googlequicksear...`; the UI returns to «Ожидаю» after timeout.
- Exact list of services returned by PackageManager on the Huawei device has not been supplied. It is not possible to confirm an alternative recognizer from the current Toast or from GitHub source alone.
- No code change made. Explicit service selection is available in Android API, but must be gated on a real candidate from the device and validated RecognitionService component; automatic fallback to an unverified package is not safe.
- Existing diagnostic-only code commit: `a405b4acd4b3a01db0409faaa5051e68373dd6c7ef181ba589737b28c724c3e3`; Actions #118 SUCCESS; artifact `16394421904`. New APK manual Huawei test pending.


## 2026-12-10 — broaden RecognitionService inventory query

- Code review found `queryIntentServices()` was called with `PackageManager.MATCH_DEFAULT_ONLY`. Android documents that flag as limiting matches to filters supporting `Intent.CATEGORY_DEFAULT`; this could hide alternative RecognitionService components from the diagnostic inventory.
- Minimal change only in `VoiceController.kt`: query flags changed to `0` with an explanatory comment. `resolveService(..., MATCH_DEFAULT_ONLY)` remains unchanged, so Android's default recognizer selection is not altered. No fallback or service switch was added.
- Commit `e1c5d47b3baf32f896d2565e4b47235a0ed6ec58aea24589dc6e3b272c351c83`; GitHub read-back blob `c8329e1b2ce9739bd72eb57936ec53f13f4751b3b6a123b872aa831b14790096`. Compare from prior documentation HEAD confirms only VoiceController.kt changed (1 addition, 1 deletion).
- Actions #120 (`48525335168`) was running at the time of this entry; artifact not yet confirmed. Huawei test of this change pending.
- The full service list is logged under `IvanAI.STT` as `recognitionServices=...`; user must provide that Logcat line before any explicit service selection is considered.


## 2026-12-10 — Actions #120 build result

- Actions #120 completed SUCCESS for code commit `e1c5d47b3baf32f896d2565e4b47235a0ed6ec58aea24589dc6e3b272c351c83`.
- APK artifact `16394358031` (`ivan-ai-android-debug`) is available until 2026-12-17.
- CI confirms successful debug APK build. It does not confirm that Huawei returns additional RecognitionService candidates or that STT starts successfully.
- Manual Huawei test of APK #120 remains pending.


## 2026-12-10 — RecognitionService component inventory in Huawei Toast

- Пользователь подтвердил, что голосовой ввод микрофоном Яндекс Клавиатуры на Huawei Nova 12s работает; кнопка Ivan AI при этом получает системный candidate Google Quick Search Box и завершает ожидание с `STT#6 mode=system offline=0 stage=ready`.
- Это доказывает работоспособность голосового ввода в сценарии клавиатуры, но не доказывает, что Яндекс Keyboard публикует отдельный доступный приложению `RecognitionService` или что он поддерживает прямой запуск через `SpeechRecognizer`.
- В `VoiceController.kt` диагностический inventory теперь включает package/class компоненты (`package/ClassName`), а компактный Toast при watchdog timeout показывает до 96 символов списка. Полный список остаётся в `IvanAI.STT` в поле `recognitionServices=`.
- Фактический список с Huawei ещё не получен. Не добавлять автоматический выбор Яндекс/Huawei по названию пакета: сначала требуется увидеть конкретный компонент и подтвердить, что это подходящий RecognitionService. После этого отдельным минимальным шагом можно проверить `SpeechRecognizer.createSpeechRecognizer(context, componentName)`.
- Изменён только `VoiceController.kt`. `OverlayController.kt`, Manifest, permissions, submitUserText(), persistChatMessages(), TTS, автоотправка STT и остальные контроллеры не менялись.
- CI для этого изменения и ручная проверка Huawei — разные статусы; до установки APK на устройстве runtime-поведение не подтверждено.


## 2026-12-10 — Huawei Nova 12s контрольный STT-тест после переустановки

- Пользователь сообщил: приложение полностью удалено и установлено заново из новой сборки; автоматическая оптимизация батареи для приложения отключена, остальные настройки не менялись.
- После нажатия «МИКРОФОН» и ожидания 3–4 секунд снова появился тайм-аут/диагностика `STT#1 mode=system offline=0`; распознавание не стартовало. Переустановка и отключение батарейной оптимизации не изменили симптом.
- В сообщении пользователя не приведена полная строка Toast после `offline=0`, поэтому наличие/содержимое добавленного поля `services=` по этому тесту не подтверждено. Также пользователь не назвал номер Actions/artifact установленной сборки; не утверждать, что на устройстве точно был artifact #123.
- Actions #123 SUCCESS для commit `3e945c5bc963e439c2b40e489105be4f6dea6f3d0f4f25a75c489c6778da0dcf`; APK artifact `16398525544` (`ivan-ai-android-debug`), expires 2026-12-17. CI подтверждает сборку, не runtime Huawei.
- Реальный альтернативный RecognitionService пока не установлен: нет полного `recognitionServices=package/Class` из Toast/Logcat. Рабочий голосовой ввод Яндекс Клавиатуры не доказывает, что Яндекс предоставляет отдельный доступный приложению RecognitionService.
- Кодовую правку не делать: текущая инвентаризация уже вызывает `queryIntentServices(..., 0)`, а явный выбор альтернативы без подтверждённого componentName был бы угадыванием. Следующий диагностический факт — полный текст Toast, особенно часть `services=`, или строка `recognitionServices=` из `IvanAI.STT` Logcat. Не просить повторную переустановку и не менять батарейные тумблеры.
- В рамках этой записи исходники приложения не изменялись. Защищённые методы, TTS, автоотправка STT, Manifest/permissions и другие контроллеры не затрагивались.


## 2026-12-10 — фиксация назначения и дорожной карты без изменений кода

1. Уточнено назначение: приложение создаётся для личного использования и в подарок племяннику к Новому году.
2. Целевая функциональная схема: локальный базовый режим доступен постоянно, в том числе без ключа и после окончания его срока; расширенный режим по действующему ключу предоставляет интернет, загрузку файлов и работу по выбранному модулю. Эти функции зафиксированы как цель, а не как уже реализованный функционал.
3. Целевое устройство: Huawei Nova 12s, Android 12 / API 31, EMUI 14.2, без GMS.
4. Ручной STT-результат: кнопка «МИКРОФОН» выбирает mode=system, candidate googlequicksearch..., offline=0; при ожидании около 2–4 секунд / отсутствии onReadyForSpeech() распознавание не начинается, появляется диагностика и состояние сбрасывается в «Ожидаю». Голосовой ввод Яндекс Клавиатуры работает, но не доказывает доступность отдельного RecognitionService для Ivan AI.
5. Не подтверждены полный список services= / recognitionServices=, конкретный альтернативный RecognitionService и artifact ID, установленный во время ручного теста. Поэтому нельзя утверждать, что тест выполнен именно на artifact #123.
6. CI: Actions #123 SUCCESS для code commit 3e945c5bc963e439c2b40e489105be4f6dea6f3d0f4f25a75c489c6778da0dcf; artifact 16398525544. CI подтверждает компиляцию/упаковку, но не работу STT на Huawei.
7. Разрешённая зона микрофонных/аватарных правок: VoiceController.kt и визуальное состояние микрофона/аватара в OverlayController.kt. Защищённые методы/файлы, TTS, автоотправка STT, Manifest/permissions и прочие контроллеры без отдельного разрешения не трогать.
8. Очередность: сначала стабилизация базовой работы (STT и озвучка); затем этап А — отдельный генератор одноразовых ключей с журналом выдачи и защитой от повторной выдачи, загрузка файла ключа в приложение, сроки 1 месяц / 1 год / бессрочно, без привязки к телефону, однократная активация; после отсутствия/истечения ключа остаётся локальный режим, действующий ключ открывает расширенные функции. Далее этап Б — разработка и интеграция 2D-аватара.
9. Сегодняшняя сессия — документационная: исходники приложения не изменялись. Дорожная карта не означает, что генератор ключей, активация, интернет-функции, загрузка файлов или новый 2D-аватар уже реализованы.


## 2026-12-11 — закрепление ролей совместной разработки

1. По просьбе владельца закреплено постоянное распределение ролей: пользователь — владелец проекта, постановщик задач и лицо, принимающее решения; Gemini — постоянный координатор и аналитический напарник; GPT/ChatGPT — технический исполнитель разрешённых изменений и GitHub-проверок.
2. Полномочия разделены: Gemini помогает восстанавливать контекст, анализировать и формировать техническое направление; GPT выполняет разрешённую работу с кодом/репозиторием, проверяет read-back, сборки и CI и ведёт журналы; окончательное решение и разрешение на изменения остаются у владельца.
3. В `docs/PROJECT_NOTEBOOK.md` добавлен постоянный раздел ролей и порядок начала новой сессии GPT. Блок быстрого старта сохранён отдельно; существующая документация ниже не удалялась.
4. Изменения приложения, исходники, разрешения и Android-поведение не затрагивались. Это только документационное изменение.


## 2026-12-11 — постоянная и копируемая диагностика RecognitionService

1. Пользователь разрешил следующий узкий шаг: сделать полный список доступных RecognitionService (package/class) читаемым/копируемым в панели, чтобы он не терялся вместе с коротким Toast. Автоматическое переключение provider запрещено до получения фактического списка с Huawei.
2. Перед работой проверен Actions #135 для HEAD `72803ca`: SUCCESS. Исходный HEAD сверён.
3. Изменён `VoiceController.kt`: добавлен callback диагностического текста; после получения `describeProvider(onDevice)` полный `providerDescription` передаётся в UI, включая `recognitionServices=`; при watchdog timeout и диагностических ошибках текст обновляется повторно. Логика выбора распознавателя и параметры запуска не менялись.
4. Изменён только диагностический участок `OverlayController.kt`: добавлено постоянное текстовое поле панели и отдельная кнопка «Копировать диагностику». Кнопка копирует полный текст в clipboard; видимые четыре строки не ограничивают копируемое содержимое.
5. Не изменялись: `submitUserText()`, `persistChatMessages()`, TTS/озвучка, автоотправка STT, `AndroidManifest.xml`, permissions, XML-разметка и другие контроллеры. Автоматическое переключение RecognitionService не добавлялось.
6. GitHub read-back обоих исходников выполнен. Compare от исходного HEAD показал ровно два изменённых файла: VoiceController.kt и OverlayController.kt; иных файлов в кодовом diff нет.
7. Итоговый кодовый HEAD перед документированием: `40561a69ebf9b7537d6e8014140bcea5e49f18542b11d55640d5b7fa3cb781e8`. Actions #139 на этот HEAD запущен, но ещё выполнялся при записи; CI SUCCESS и artifact пока не подтверждены.
8. Не подтверждено на Huawei: фактический полный `recognitionServices=`, корректность отображения/копирования на устройстве и успешный запуск STT. Следующий шаг после успешного CI — пользователь открывает панель, запускает диагностику, нажимает «Копировать диагностику» и передаёт полный текст. Повторная установка без нового APK не нужна.


## 2026-12-11 — CI failure и исправление диагностического TextView

- Actions #139 (code commit `40561a6`) и #140 (documentation commit) завершились FAILURE на Kotlin compile: `OverlayController.kt:207:13 'val' cannot be reassigned`.
- Job log показал точную причину: присваивание `isTextSelectable = true`. В разрешённом участке заменено на `setTextIsSelectable(true)`; остальные строки и защищённые зоны не затронуты.
- Исправляющий code commit: `45d165beac8a0db45cde097f09c58c953ee0d7b3b38a682137ef7949c6204553`.
- Actions #141 запущен на исправленном commit и ещё выполнялся при записи. Итог CI/artifact pending.

## 2026-12-11 — итог Actions #141

Исправленный кодовый commit 45d165beac8a0db45cde097f09c58c953ee0d7b3b38a682137ef7949c6204553: Actions #141 SUCCESS.
APK artifact: 16470511783 (ivan-ai-android-debug), expires 2026-12-17.
CI подтверждает компиляцию и упаковку. Отображение/копирование полного списка и запуск STT на Huawei ещё не проверены.

## 2026-12-11 — попытка ручной проверки STT diagnostic panel (artifact 16470511783)

- Пользователь сообщил о ручной проверке APK artifact `16470511783` на Huawei Nova 12s (Android 12/API 31, EMUI 14.2, без GMS) и попытке передать полный текст через «Копировать диагностику».
- В полученном сообщении после заголовка полного текста диагностики содержимое отсутствует: ни строки `recognitionServices=`, ни `services=`, ни других диагностических полей не передано.
- Поэтому факт успешного отображения полного списка и копирования полного текста пока НЕ подтверждён; фактический список RecognitionService, packageName и className неизвестен. Нельзя утверждать, что список пуст или что альтернативных служб нет.
- Результат CI отдельно подтверждён: Actions #143 `SUCCESS`, commit/HEAD `2333a877f1a24847a1bd6456bcfef85ff7e64ba75e80965f22b735ac8c53cf3e`; workflow `Android Debug Build`. Это подтверждает сборку на данном commit, но не runtime STT на Huawei.
- Ручная проверка: пользователь инициировал тест на устройстве, но переданный диагностический payload пуст; отображение/копирование и STT runtime остаются неподтверждёнными.
- Следующий шаг без изменения кода: получить повторно именно скопированный текст диагностики целиком (или Logcat `IvanAI.STT`, строку `recognitionServices=`). Не просить скриншот, не повторять установку APK и не менять настройки батареи.
- До получения фактического компонента не переключать RecognitionService и не включать автоматический fallback. После получения списка проверить каждый кандидат по `packageName/className`; затем предложить отдельный контролируемый тест только в `VoiceController.kt`, не затрагивая защищённые методы, TTS, автоотправку, Manifest/permissions и другие контроллеры.

## 2026-12-11 — получен RecognitionService inventory с Huawei Nova 12s

- Пользователь передал полный текст диагностики после запуска STT: `Тайм-аут запуска/распознавания`; `mode=system`; `onDeviceAvailable=false`; `EXTRA_PREFER_OFFLINE=false`; `resolvedServiceCandidate=com.google.android.googlequicksearchbox`; `recognitionServices=com.google.android.googlequicksearchbox/GoogleRecognitionService, com.huawei.hiassistantoversea/FakeRecognitionService, ru.mail.search.electroscope/ElectroscopeRecognitionService`.
- На устройстве обнаружены три компонента: Google `GoogleRecognitionService`; Huawei `FakeRecognitionService`; Mail.ru `ElectroscopeRecognitionService`. Наличие в PackageManager inventory подтверждено пользовательской диагностикой, но само по себе не доказывает bind/start success, готовность backend или поддержку `ru-RU`.
- Google указан как resolvedServiceCandidate, однако запуск системного recognizer завершается timeout. Это не доказывает, что Google backend реально ответил или что компонент можно успешно вызвать напрямую.
- Huawei-компонент содержит `Fake` в имени класса; предварительно не считать его рабочим STT provider без проверки реализации/ответа. Mail.ru Electroscope — отдельный кандидат для контролируемой проверки, но доступность, разрешения службы и поддержка русского языка пока не подтверждены.
- Текущий `VoiceController.kt` на main использует `SpeechRecognizer.createSpeechRecognizer(context)` для system mode и передаёт `RecognizerIntent.EXTRA_PREFER_OFFLINE` из `preferOfflineRecognition`; в полученной диагностике значение false. Автоматический fallback и прямой выбор компонента не реализованы.
- Рекомендованный следующий этап до изменения кода: проверить package/service metadata и возможность bind для `ru.mail.search.electroscope/ElectroscopeRecognitionService` (exported, required permission `android.permission.BIND_RECOGNITION_SERVICE`, enabled state); затем, при положительной проверке и согласовании владельца, отдельный тест через `SpeechRecognizer.createSpeechRecognizer(context, ComponentName)` только в `VoiceController.kt`. Не переключать provider постоянно и не включать автоматический fallback.
- Защищённые зоны не менялись: `submitUserText()`, `persistChatMessages()`, TTS/озвучка, автоотправка STT, `AndroidManifest.xml`, permissions и другие контроллеры.
- CI: Actions #143 SUCCESS на HEAD `2333a877f1a24847a1bd6456bcfef85ff7e64ba75e80965f22b735ac8c53cf3e`; Actions #148 SUCCESS на документационном HEAD `d7ee08e7e7b9e9464ba3427093438384e976e8317bb44ecdb3ff3f6c244882f7`. CI подтверждает сборку, не работу служб на Huawei.
- Ручная проверка Huawei: получен полный diagnostic payload и список трёх служб; подтверждён STT timeout и значения mode/onDevice/offline/candidate. Ручной успешный запуск любой из трёх служб пока не подтверждён.

## 2026-12-11 — прямой выбор Electroscope RecognitionService (кодовый commit 0f6cb77)

- На Huawei Nova 12s пользовательская диагностика подтвердила inventory из трёх служб: Google com.google.android.googlequicksearchbox/GoogleRecognitionService, Huawei com.huawei.hiassistantoversea/FakeRecognitionService, Mail.ru ru.mail.search.electroscope/ElectroscopeRecognitionService. Текущая сессия завершалась timeout в system mode; onDeviceAvailable=false.
- По явному запросу владельца изменён только app/src/main/java/com/ivan/ai/ui/VoiceController.kt. Compare от предыдущего HEAD f86abc0 показывает ровно один изменённый файл; Manifest, permissions, другие контроллеры и защищённые методы не менялись.
- Добавлен точный поиск RecognitionService по package ru.mail.search.electroscope и class suffix ElectroscopeRecognitionService через PackageManager.queryIntentServices(). Перед вызовом проверяются наличие, enabled state приложения/службы и exported; ComponentName строится из фактических serviceInfo.packageName и serviceInfo.name.
- При найденном кандидате используется SpeechRecognizer.createSpeechRecognizer(context, componentName). Сохраняются ru-RU, текущий EXTRA_PREFER_OFFLINE=false и существующие тайминги.
- Ограниченный fallback: если Electroscope не найден/выключен/not exported — используется системный default; если explicit service не создаётся, не запускается, выдаёт операционную ошибку или не подтверждает старт watchdog — выполняется одна попытка system-default. Повторный fallback исключён. NO_MATCH/SPEECH_TIMEOUT не запускают fallback.
- В диагностику добавлены requestedService, selectedService, providerFallback/fallbackReason; Logcat получает фактические package/class, exported и permission.
- Ручная проверка Huawei до этого изменения подтвердила только inventory и timeout. Прямой вызов Electroscope, успешный bind, поддержку ru-RU и fallback ещё не проверяли.
- AndroidManifest.xml уже содержит queries для android.speech.RecognitionService; его не меняли.
- Предыдущие CI: Actions #143 SUCCESS на HEAD 2333a877; Actions #148 SUCCESS на документационном HEAD d7ee08e. Новый кодовый commit 0f6cb77 запустил новый Actions workflow; итог нового CI фиксируется после завершения.
- Следующий шаг после SUCCESS: установить новый artifact и проверить на Huawei прямой Electroscope; зафиксировать selected provider, onReadyForSpeech/onError, распознавание русского текста и fallback. CI не заменяет ручной runtime тест.

## 2026-12-11 — итог CI прямого Electroscope provider

- Actions #154 на кодовом commit 0f6cb77 завершился SUCCESS; job Assemble Android debug APK успешно выполнил Build debug APK и Upload debug APK.
- Artifact: ivan-ai-android-debug, ID 16471498006, expires 2026-12-18.
- Это подтверждает Kotlin/Android compile, сборку и упаковку APK для изменения VoiceController.kt. Не подтверждает runtime bind, готовность Electroscope, поддержку ru-RU или работу fallback на Huawei.
- Ручная проверка новой сборки на Huawei ещё не выполнена. До неё прямой Electroscope и поведение резервной службы остаются неподтверждёнными.
- Ветка main после записи пяти журналов должна быть перечитана; code commit остаётся 0f6cb77.


## 2026-12-11 — новая сессия: сверка GitHub и ожидание Huawei runtime

- Репозиторий: `serjgoo852/ivan-ai-android`, default branch `main`.
- HEAD на начало сессии: `b8974ea8a33a0a5b719a85a317f3d535ec2d107369d986405b9f7c2b4abf23cb`; сообщение: `Record successful Electroscope STT provider build`.
- Actions #159: `SUCCESS`, run ID `48681074530`, на указанном HEAD. Это CI документационного коммита, не новый кодовый билд и не проверка устройства.
- Последний code commit остаётся `0f6cb77e06a27120b7c4f1a6a6ab73339c26628d8e996e2d117efccd6285c146`; единственный изменённый кодовый файл — `VoiceController.kt`.
- Actions #154: `SUCCESS`; artifact `ivan-ai-android-debug`, ID `16471498006`, срок хранения до 2026-12-18.
- В сообщении владельца поле результата Huawei оставлено шаблоном, без результата. Установка/проверка artifact не подтверждены; прямой Electroscope, bind, `onReadyForSpeech()`, распознавание ru-RU и fallback остаются неподтверждёнными.
- В этой сессии код не менялся. Защищённые области не затрагивались; до результата с устройства не вносить новые правки и не запускать повторные тесты.
- Следующее действие: получить текстовый результат с телефона (диагностика/Logcat без скриншота), затем определить необходимость точечной правки только `VoiceController.kt`.
- В отчётах раздельно указывать: подтверждено CI; проверено вручную на Huawei; остаётся неизвестным.


## 2026-12-11 — диагностика errorCode=9 после ручного теста artifact 16471498006 и точечное исправление

- Ручной тест владельца на Huawei Nova 12s (Android 12/API 31, EMUI 14.2, без GMS), APK artifact `16471498006` / Actions #154: STT завершился `RecognitionListener.onError`, `errorCode=9` (`ERROR_INSUFFICIENT_PERMISSIONS`).
- Фактическая диагностика: `requestedService=ru.mail.search.electroscope/ElectroscopeRecognitionService`; `selectedService=ru.mail.search.electroscope/.defaultassistant.presentation.ElectroscopeRecognitionService`; в inventory также присутствуют Google и Huawei Fake. `onDeviceAvailable=false`, `EXTRA_PREFER_OFFLINE=false`.
- Выбор компонента Electroscope и доставка callback `onError` подтверждены пользовательским логом. Успешный `onReadyForSpeech()` и распознавание речи не подтверждены. Сам лог не содержит значения разрешения `RECORD_AUDIO`, поэтому по нему одному нельзя установить, кто именно отклонил доступ.
- По разрешению владельца изменён только `app/src/main/java/com/ivan/ai/ui/VoiceController.kt`: результат `ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)` сохраняется как `recordAudioGranted=true/false` и включается в диагностическую строку до запуска STT; при false запуск прекращается без fallback.
- В `RecognizerIntent` добавлен `RecognizerIntent.EXTRA_CALLING_PACKAGE=context.packageName`.
- Для `ERROR_INSUFFICIENT_PERMISSIONS` добавлена отдельная ветка без fallback: при `recordAudioGranted=false` фиксируется `appPermissionDenied=true`; при `recordAudioGranted=true` и явном Electroscope — `providerPermissionDenied=true; serviceError=9`. Это диагностическая классификация ответа службы, а не доказательство конкретной внутренней причины отказа.
- Read-back `VoiceController.kt` выполнен: blob SHA `b356fcb44df7383d0abe4a6230f134a9b3b523dd3911e14e9baa74d75033a69d`; commit изменения кода `a2d46801dd8b47d0f7f989b351f8ef4448f7f1723d72f21cbf1e708a7b61e375`. Commit diff содержит ровно один файл — `VoiceController.kt`.
- Защищённые зоны не менялись: `submitUserText()`, `persistChatMessages()`, TTS/озвучка, автоотправка STT, `AndroidManifest.xml`, permissions и другие контроллеры.
- Actions #163 (run ID `48685540612`) на code commit `a2d4680` запущен; на момент обновления журналов статус `in_progress`, Gradle setup выполняется. Итог сборки и artifact пока не подтверждены.
- Остаётся проверить после успешной сборки на Huawei: значение `recordAudioGranted`; если false — системное разрешение приложения; если true и появляется `providerPermissionDenied=true; serviceError=9` — отказ/ограничение Electroscope. Также проверить, исчезла ли ошибка и появляется ли `onReadyForSpeech()`/распознанный текст. CI не подтверждает runtime работу телефона.


## 2026-12-11 — итог Actions #163: новая тестовая APK собрана

- Actions #163, run ID `48685540612`, на code commit `a2d46801dd8b47d0f7f989b351f8ef4448f7f1723d72f21cbf1e708a7b61e375` завершился `SUCCESS`. Все шаги job `Assemble Android debug APK`, включая `Build debug APK` и `Upload debug APK`, завершились успешно.
- Новый artifact: `ivan-ai-android-debug`, ID `16474680077`, размер 4,691,560 bytes, не истёк; срок хранения до `2026-12-18T00:54:30Z`.
- CI подтверждает компиляцию, сборку и упаковку. Он не подтверждает поведение STT на Huawei.
- Следующий ручной тест должен быть выполнен именно на новой APK artifact `16474680077`, а не на предыдущей сборке `16471498006`. Проверить строку `recordAudioGranted` и классификацию `appPermissionDenied` либо `providerPermissionDenied; serviceError=9`; отдельно отметить, появился ли `onReadyForSpeech()` и распознанный текст.


## 2026-12-11 — Huawei STT errorCode=9: блокировка Electroscope и граница локального ASR

- Получен ручной результат владельца с Huawei Nova 12s для artifact `16474680077` / Actions #163: `recordAudioGranted=true`; выбран `ru.mail.search.electroscope/.defaultassistant.presentation.ElectroscopeRecognitionService`; callback `RecognitionListener.onError(errorCode=9)`; `providerPermissionDenied=true; serviceError=9`; `onDeviceAvailable=false`. Успешный `onReadyForSpeech()` и распознанный текст не подтверждены.
- Актуальный HEAD перед изменением: `e344d88557aec0d934b737302e1a31d5a1e72a7ff8cc98252071214c937a5632`.
- Владелец разрешил менять только `app/src/main/java/com/ivan/ai/ui/VoiceController.kt`; защищённые методы, TTS, автоотправка STT, Manifest, permissions и другие контроллеры не трогать.
- Реализована process-lifetime защита: после явного `ERROR_INSUFFICIENT_PERMISSIONS(9)` устанавливается `electroscopeRejectedForProcess=true`; до перезапуска процесса повторный вызов Electroscope блокируется. Если on-device recognizer недоступен, последующие нажатия завершаются диагностикой, не создавая system-default/Electroscope recognizer.
- Диагностика прямо сообщает `localAsrEngine=not-bundled` и `directAudioCapture=not-connected-to-asr`. В репозитории отсутствуют ASR runtime/dependency и модель (в Gradle только AndroidX/Material; в дереве нет Vosk/Whisper/Sherpa/model assets). Прямой AudioRecord/PCM-захват без ASR не превращает аудио в текст; такой бесполезный псевдо-STT не добавлялся.
- Полноценный локальный/прямой STT в этой задаче не реализован: он требует отдельного ASR runtime и модели, а добавление зависимости/модели выходит за разрешённый единственный файл. Не выдавать защиту от повторного вызова за готовое распознавание. Для завершения офлайн-пути требуется отдельное решение владельца о расширении файлового scope и выборе движка/модели.
- Code commit: `220e28239b3f2c8f3aa1a1271c6babf410ff0a7cbb350e20169f2fd2dfef3f63`; GitHub read-back blob `da2704078596aaa0a9e0ac2ec82a6592290e6024a1ca65c52a253decdb24126f`. Compare с предыдущим HEAD подтверждает ровно один изменённый файл: `VoiceController.kt` (+17/-2).
- Actions #166 / run `48687255518` завершился `SUCCESS`; Build debug APK и Upload debug APK успешны. Artifact `ivan-ai-android-debug`, ID `16474693483`, 4,692,076 bytes, не истёк, expires `2026-12-18T01:06:29Z`.
- CI подтверждает компиляцию/сборку/упаковку, но не STT runtime. Новая APK artifact `16474693483` ещё не проверена вручную на Huawei. Ручной тест предыдущей сборки `16474680077` подтверждает только отказ Electroscope и выданный RECORD_AUDIO.


## 2026-12-11 — автономный offline STT на Vosk для Huawei без GMS

- Владелец расширил scope: разрешены Gradle, VoiceController.kt и поставка офлайн-модели; защищённые методы, TTS, автоотправка STT, Manifest/permissions и остальные контроллеры остаются закрытыми. OverlayController.kt не менялся.
- Перед работой проверены Actions #167 (run 48687663402, SUCCESS, документационный HEAD 7468c594...) и перечитаны все пять обязательных журналов.
- Выбран Vosk Android `0.3.75` + JNA `5.18.1`; модель `vosk-model-small-ru-0.22` (Apache-2.0), официальная Android-мобильная русская модель. Архив 46,236,750 bytes; SHA-256 `961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4`. Официальная таблица указывает небольшой модели примерно 300 MB runtime memory; опубликованные WER: 22.71 audiobook, 31.97 YouTube, 29.89 SOVA devices, 11.79 Golos crowd. Это ориентиры набора тестов, не гарантия точности на Huawei.
- Gradle task `downloadVoskRussianModel` скачивает архив во время сборки, проверяет точный размер и SHA-256, добавляет ZIP в generated APK assets; телефон не скачивает модель и не требует интернета для STT после установки. APK включает архив. Первое нажатие микрофона распаковывает его в private filesDir, затем Vosk загружает модель.
- VoiceController.kt использует Vosk `SpeechService`, который сам открывает микрофон через Android AudioRecord/VOICE_RECOGNITION, mono PCM16, 16 kHz. Streaming результаты агрегируются; финальный текст передаётся существующему callback `onRecognized`. Android SpeechRecognizer, GMS, Electroscope и клавиатура не участвуют.
- Добавлены фоновые подготовка модели/остановка AudioRecord, watchdog, диагностика загрузки/распаковки/инициализации/захвата/финального результата и освобождение SpeechService, Recognizer и Model. Модель переиспользуется между сессиями и освобождается при destroy. TTS init/setSpeechEnabled/speak восстановлены побайтно в прежнем виде; TTS shutdown строки сохранены.
- Кодовый commit `aeaa95b386329424aed80fe6568ef93ca2edaec75f4dd1fac386912e10652535`; финальный VoiceController blob после восстановления исходного TTS-блока указан в read-back документационного commit. В базовом compare до документирования менялись только `app/build.gradle.kts` и `VoiceController.kt`; `AndroidManifest.xml`, OverlayController.kt, MainActivity, разрешения и protected callbacks не менялись.
- История CI: Actions #168 failed — Gradle Kotlin DSL запрещал `const val` в script; исправлено на `val`. Actions #169 failed — лишнее экранирование backslash в Kotlin char literal; исправлено на `replace('\\\\', '/')`. Actions #170 SUCCESS (run 48688938860) — первая рабочая сборка с Vosk. Actions #171 SUCCESS (run 48688966243) на кодовом HEAD `aeaa95b386329424aed80fe6568ef93ca2edaec75f4dd1fac386912e10652535`: Gradle скачал модель и подтвердил SHA-256; `compileDebugKotlin`, `assembleDebug` и Upload artifact прошли.
- Последний подтверждённый artifact: ID `16474458808`, размер 64,433,869 bytes, expires `2026-12-18T01:19:02Z`. APK около 64.4 MB, включает модель и Vosk/JNA native libraries. В логах предупреждение strip для `libjnidispatch.so` и `libvosk.so`: библиотеки упакованы без strip, это не ошибка сборки.
- CI подтверждает компиляцию, загрузку модели в build pipeline, проверку checksum и упаковку APK. Он не подтверждает работу микрофона/реальное распознавание на телефоне. Ручной тест новой APK на Huawei Nova 12s ещё не выполнен; runtime/offline speech-to-text остаётся неподтверждённым до устройства.
- Известные ограничения: небольшая модель экономит размер, но имеет более высокий WER, чем большая серверная русская модель; ориентир runtime memory около 300 MB. При первом запуске нужна свободная память/место для распаковки. Интернет во время распознавания не нужен.


## 2026-12-11 — финальная упаковка лицензии и Actions #172

- В `app/src/main/assets/VOSK_MODEL_LICENSE.txt` добавлен текст Apache License 2.0 для распространяемых Vosk Android/русской модели; файл включён в APK assets. Добавлен `docs/ASR_MODEL.md` с моделью, checksum, способом доставки, памятью, точностью и ручным тест-планом.
- В `VoiceController.kt` блок TTS (`init`, `setSpeechEnabled`, `speak`) восстановлен побайтно в исходный вид относительно baseline 7468c594...; проверка read-back подтвердила полное совпадение блока. TTS shutdown строки сохранены.
- GitHub compare для защищённых файлов: `app/src/main/AndroidManifest.xml` blob SHA `531b17eef768e2044e27f248e57393e5cda83289924cd99874a48a8561f50240` совпадает с baseline; `OverlayController.kt` blob SHA `9d53d4e63dc7dcc81cf85a9e15618749cb2e01dae12193dbe96f155e4ecc4371` совпадает с baseline. `submitUserText()`, `persistChatMessages()`, разрешения и auto-send callback не изменялись.
- Actions #172 / run `48689343088` на документационном HEAD `5712e15671e407e2d596401973968d94fc85402ed3c724d5ac36907219d9fa81` завершился `SUCCESS`: model SHA verification, Kotlin compilation, APK assembly и artifact upload успешны.
- Финальный APK artifact #172: ID `16475942270`, размер 64,438,658 bytes, expires `2026-12-18T01:21:48Z`. Сборка содержит локальную русскую модель и Apache license asset.
- Ручная проверка STT на Huawei Nova 12s всё ещё не выполнена. CI не подтверждает реальную работу микрофона/точность распознавания; требуется установка artifact #172 и ручная проверка.


## 2026-12-11 — успешный ручной тест локального Vosk STT на Huawei Nova 12s

- Владелец подтвердил успешный ручной тест на Huawei Nova 12s: Android 12 / API 31, EMUI 14.2, устройство без GMS.
- Диагностика устройства: `engine=Vosk`; `mode=offline`; `language=ru-RU`; `model=vosk-model-small-ru-0.22`; `modelState=loaded`; `sampleRate=16000Hz`; `source=AudioRecord/VOICE_RECOGNITION`.
- Кнопка «МИКРОФОН» запускает автономный локальный STT: русская речь преобразуется в текст и попадает в чат. Работа подтверждена без GMS, без Electroscope и без привязки к клавиатуре. На скриншоте видны диагностические параметры и распознанные фразы в чате.
- Особенность сессии по оценке владельца: для следующего голосового ввода после реплики нужно повторно нажать «МИКРОФОН»; автоматическое завершение/пауза не срабатывает самостоятельно. Владелец принимает текущее поведение; это не задача на исправление в рамках текущего этапа.
- Защищённая зона не менялась в связи с ручным тестом: `submitUserText()`, `persistChatMessages()`, TTS/озвучка, автоотправка STT, `AndroidManifest.xml`, runtime permissions и другие контроллеры остаются вне scope. Кодовых изменений по результату теста не выполнялось.
- Ручной результат подтверждает работоспособность локального offline STT на указанном устройстве и этой конфигурации. Он не является количественной оценкой точности/WER на разных дикторах и условиях, не подтверждает тесты на других устройствах/версиях Android, длительную нагрузку или энергопотребление.



## 2026-12-11 — первый безопасный этап фото-аватара племянника

- Исходник взят из библиотеки: `IMG-20261208-WA0012.jpg` (подросток в светлом худи); для выбора внешности сверена парная фотография `IMG-20261208-WA0011.jpg` (чёрная футболка). Внешность не генерировалась и не перерисовывалась: UI-ресурс создан кадрированием исходного фото и круглой альфа-маской/бирюзовой обводкой.
- В `CharacterAvatarView.kt` заменён программно нарисованный «колобок» на bitmap из оригинальной фотографии. Существующие состояния IDLE/LISTENING/THINKING/SPEAKING сохранены; добавлено только мягкое движение масштаба/наклона/вертикального положения всего портрета в зависимости от состояния. Это не полноценный лицевой риг и не lip-sync: отдельные рот/глаза/руки ещё не анимируются, чтобы не искажать лицо без качественно подготовленных слоёв.
- В текстовых сообщениях ChatAdapter показывает тот же фото-аватар рядом с ответами Ивана; сообщения пользователя остаются без аватара.
- Изменены только CharacterAvatarView.kt, ChatAdapter.kt, item_chat_text.xml и добавлены AvatarBitmapProvider.kt + res/raw/ivan_avatar.txt. OverlayController.kt, MainActivity.kt, VoiceController.kt, submitUserText(), persistChatMessages(), TTS/озвучка, автоотправка STT, AndroidManifest.xml, permissions и другие контроллеры не менялись.
- Launcher icon не подключён: для его назначения требуется атрибут application/activity в AndroidManifest.xml, который владелец запретил менять. Само фото-изображение пока используется внутри приложения, а не как иконка рабочего стола.
- Это первый безопасный UI-этап. Перед установкой требуется CI build и визуальная проверка владельцем на Huawei Nova 12s; отдельная ручная проверка внешнего вида/анимации ещё не выполнена.



## 2026-12-11 — программные состояния аватара и крупный режим озвучки

- Владелец разрешил визуальный этап Android: использовать существующий PNG `app/src/main/assets/f057f76e-3300-4d03-8aeb-c550385ad345.png`; повторная загрузка и генерация изображения запрещены. Файл уже был в assets, размер 2,319,095 bytes.
- `AvatarBitmapProvider.kt` теперь декодирует этот PNG непосредственно через `context.assets.open(...)`; старый Base64 raw-resource больше не является источником изображения. Сам исходный PNG не изменялся.
- `CharacterAvatarView.kt`: четыре процедурных Canvas-состояния — IDLE (мягкое дыхание/дуга), LISTENING (пульсирующие боковые дуги), THINKING (орбитальные точки), SPEAKING (пульс портрета и анимированная звуковая шкала). Отдельные растровые кадры не генерировались; движения и индикаторы рисуются программно поверх неизменённого портрета.
- `ChatAdapter.kt` использует тот же bitmap из assets для ответов Ивана, задаёт CENTER_CROP и описание аватара.
- `view_overlay_panel.xml` получил stage большого аватара. `OverlayController.kt` раскрывает его плавным переходом 360 ms при SPEAKING; RecyclerView временно ограничен высотой 76dp (ориентир 1–2 строки), после возврата в IDLE снова занимает свободное место.
- Время большого режима рассчитывается по длине текста: 900 ms + 72 ms на символ, ограничение 1.6–24 s. Это временная оценка, а не подтверждение фактического завершения TTS: VoiceController/TTS защищены и не менялись, callback завершения озвучки в текущем API отсутствует. Для точного возврата по фактическому TTS completion потребуется отдельное разрешение изменить только интерфейс callback, не алгоритм/настройки озвучки.
- Проверка защищённых участков: методы `submitUserText()` и `persistChatMessages()` побайтно совпадают с версией до визуального этапа. `VoiceController.kt` и `AndroidManifest.xml` совпадают по blob SHA с baseline; Vosk/permissions/auto-send/TTS не менялись.
- Кодовый HEAD перед записью журналов: `bf0e79d28e9c1ee86244312c928065c607df08eae52ee2ecaf404ca0a9dbaea9`. GitHub read-back исходников выполнен; CI runs #177–#181 созданы последовательными обновлениями файлов, итог каждого ещё проверяется. Ручная проверка внешнего вида на Huawei Nova 12s не выполнена.
- Следующий шаг: дождаться итогового Actions на последнем HEAD, проверить APK artifact и визуально проверить четыре состояния/переход на Huawei; отдельно оценить точность длительности речи.


## 2026-12-11 — уточнение нарезки макета аватара

- По уточнению владельца исходный макет `f057f76e-3300-4d03-8aeb-c550385ad345.png` просмотрен: размер 1536×1024; левый блок — классический портрет в светлом/белом худи; правая сетка 3×3 — персонаж в тёмной одежде; заголовки макета сверху, служебные плашки снизу.
- Обновлён `AvatarBitmapProvider.kt`: из исходного PNG программно вырезается только левый портрет (пропорциональная область x=14..498, y=63..864 для базового размера 1536×1024). Верхний заголовок, нижние плашки, внешняя рамка и соседние панели исключены. Размеры рассчитываются пропорционально фактическому bitmap.
- Все состояния IDLE/LISTENING/THINKING/SPEAKING используют один и тот же вырезанный портрет в светлом худи. Отличия — программная анимация/индикаторы CharacterAvatarView; правая тёмная сетка не используется, чтобы не смешивать одежду и стили. Новые изображения не создавались, исходный asset не менялся.
- Новый кодовый commit с нарезкой: `944b2a92b3b749ef138b1f3b6eb6df98dee3eb0eb729f23aa91531bec71a3b61`. Требуется дождаться Actions для этого HEAD и проверить APK; предыдущая сборка #181 относится к предшествующему коду и не подтверждает данную нарезку.


## 2026-12-11 — сохранение пропорций портрета

- Дополнительно исправлен `CharacterAvatarView.kt`: вырезанный вертикальный портрет больше не растягивается в квадрат. Размер изображения рассчитывается с сохранением исходного соотношения сторон, отрисовка ограничена круглой областью аватара; движения и индикаторы состояний остаются программными.
- Кодовый HEAD с исправленной нарезкой и геометрией отрисовки: `72fc6e71d5b9ef87ea79a9f97855ba26bdc6fff699741bb4fc538aa8edd092f5`. Actions для предыдущих commits #184/#185 ещё выполняются параллельно; необходимо дождаться сборки именно финального HEAD после обновления журналов.


## 2026-12-11 — составной 2D-аватар на базе разрешённой сетки 3×3

- Владелец разрешил использовать правую сетку 3×3 из существующего `app/src/main/assets/f057f76e-3300-4d03-8aeb-c550385ad345.png` как источник поз, выражений и жестов; генерация новых изображений запрещена.
- `AvatarBitmapProvider.kt` вырезает девять отдельных кадров по ячейкам сетки, исключая заголовок, промежутки и нижние служебные плашки. Для единого образа выполняется детерминированная пиксельная перекраска только тёмных малонасыщенных пикселей нижней зоны одежды в оттенки светлого худи; кожа, волосы и фон не перекрашиваются.
- `CharacterAvatarView.kt` заменяет движение единственного фото на переключение кадров/поз: приветственный жест, подмигивание, задумчивость, улыбка, удивление, жест открытой ладони, спокойное/серьёзное выражение и опущенный взгляд. В SPEAKING чередуются кадры с открытым ртом; добавлен короткий программный blink beat. Нет масштабирования/наклона статичного портрета.
- Существующий `OverlayController.kt` уже раскрывает `avatarStage` на время SPEAKING и оставляет чат высотой 76dp; эта логика сохранена без изменений. Возврат пока основан на оценке длительности текста, потому что TTS callback защищён и не подключён к UI.
- Не менялись `VoiceController.kt`, `AndroidManifest.xml`, Vosk, разрешения, STT auto-send, `submitUserText()` и `persistChatMessages()`. Layout и источник PNG не менялись.
- Код изменён на `main` одним атомарным commit; read-back и CI фиксируются после записи. Проверка на Huawei Nova 12s/API31 ещё не выполнена; визуальное качество перекраски кадров требует ручной оценки.



## 2026-12-11 — замена слайд-шоу составной анимацией частей аватара

- Проверен актуальный исходный макет 1536×1024: левый портрет — тот же подросток в светлом худи; правая сетка 3×3 содержит его же выражения/жесты в тёмной одежде. Разрешение владельца на использование правой сетки как источника частей/поз соблюдено; новые изображения не создавались.
- В `AvatarBitmapProvider.kt` постоянной базой снова является точный левый портрет (x=14..498, y=63..864). Правая сетка извлекается отдельно; светло-синий фон становится прозрачным, тёмная нейтральная ткань в нижней зоне перекрашивается в светлый тон. Кадры не выводятся целиком.
- В `CharacterAvatarView.kt` реализована компоновка: база светлого худи + отдельные области глаз/рта + нижние слои плеч/рук/жестов. Жестовые слои плавно смешиваются; дыхание, взгляд, моргание и пульсация рта рисуются непрерывно. Это не готовый production lip-sync: амплитуда рта пока процедурная и не привязана к фонемам/уровню аудио.
- `ChatAdapter.kt` заменяет статичную миниатюру аватара на `CharacterAvatarView` и принимает общий `AvatarState`. `OverlayController.kt` передаёт состояние адаптеру; изменена только точка синхронизации UI-состояния. Большой stage/76dp чата и существующий таймер возврата сохранены.
- Изменены только четыре Kotlin-файла UI: `AvatarBitmapProvider.kt`, `CharacterAvatarView.kt`, `ChatAdapter.kt`, `OverlayController.kt`. `AndroidManifest.xml`, `VoiceController.kt`, Vosk, разрешения, `submitUserText()`, `persistChatMessages()` и STT auto-send не менялись.
- Кодовый HEAD: `ec93b78749e73ad184a45df432adc1897b67e98b9d4f9bedb50c6982e506c873`. Actions #189 завершился FAILURE из-за неверного типа исходного прямоугольника Bitmap; ошибка исправлена в `CharacterAvatarView.kt`. Actions #190 на кодовом HEAD `ec93b78749e73ad184a45df432adc1897b67e98b9d4f9bedb50c6982e506c873` завершился SUCCESS: загрузка/проверка Vosk-модели, Kotlin compile, assembleDebug и upload прошли. APK artifact `16486827615`, 66,707,846 bytes, срок хранения до 2026-12-18T04:36:37Z. Actions #191 на документационном HEAD `c3e2758d58aba8a5ed898a31d762c0ac6ea64b27ee4536b85d2f8902e6e6701a` ещё выполняется; код совпадает с успешно собранным #190.
- Требуется проверить read-back исходников/защищённых участков, дождаться CI #190 и визуально проверить APK на Huawei Nova 12s / Android 12 / API 31. CI не подтверждает качество композитинга и lip-sync на устройстве.


## 2026-12-11 — уточнение композитинга жестовых слоёв

- После read-back дополнительно ограничен gesture overlay: исходная область жеста начинается с y=0.64 ячейки, выводится только ниже y=0.57 базового портрета, чтобы не дублировать лицо/подбородок поверх груди. Порог пиксельной гармонизации одежды поднят до y=0.45 ячейки, чтобы захватить рукава, не затрагивая волосы (тёмные волосы имеют более высокую насыщенность).
- Изменены только AvatarBitmapProvider.kt и CharacterAvatarView.kt; последний кодовый HEAD e42d9d4fe7ae9691ed1982490b61a2819aa355809877db768cb02ed45a9c7a82. Actions #190 SUCCESS относится к предыдущему варианту слоёв; текущий HEAD ожидает Actions #193.
- Защищённые файлы и методы остаются неизменными. Визуальная проверка на Huawei Nova 12s всё ещё обязательна; композитинг на устройстве не подтверждён.


## 2026-12-11 — устранение артефактов композитинга аватара

- В speaking-режиме выявлены дефекты: процедурный тёмный овал поверх рта и необработанные нижние фрагменты позовых ячеек поверх торса/худи. В `CharacterAvatarView.kt` удалены генерация овала/зубов и весь вывод нижних gesture-слоёв; единственный слой тела — утверждённый левый портрет в светлом худи.
- Артикуляция использует только узкий atlas crop ротовой области; глаза — отдельный узкий crop. Сохранены дыхание, взгляд, моргание и небольшое покачивание. Полноценные движения рук временно отключены: прежние маски не отделяли руки от одежды чисто, поэтому возвращать их с бело-серыми каймами и рваными краями нельзя.
- Изменён только `app/src/main/java/com/ivan/ai/ui/CharacterAvatarView.kt`. Исходный PNG, `AndroidManifest.xml`, голосовой тракт/TTS, Vosk, разрешения, STT auto-send, `submitUserText()` и `persistChatMessages()` не менялись.
- Кодовый commit: `fbc9b1f1657938f576454f897ff4f5a47ede13d2b2b4459b38ab054df8853787`. GitHub read-back подтвердил blob `f65920fc68bef426fd945d1e907bfa4c786133d9faa4dae7a92d2a70185cd5aa`; в файле отсутствуют `drawGestureLayer` и `mouthPaint`.
- Android Debug Build #195 для кодового commit запущен. Итоговый CI и APK для последнего документационного HEAD необходимо проверить отдельно. Визуальный тест на Huawei Nova 12s / Android 12 / API 31 не выполнен; CI не подтверждает качество изображения на устройстве.


# ПЕРЕДАЧА НОВОМУ ЧАТУ GEMINI — 2026-12-11

## Обязательное начало
Новый чат должен сначала прочитать этот файл и затем полностью сверить: `docs/PROJECT_NOTEBOOK.md`, `docs/WORK_LOG.md`, `docs/CONVERSATION_LOG.md`, `docs/ERROR_PREVENTION_REGISTER.md`. Источник истины по коду — актуальная ветка `main` репозитория https://github.com/serjgoo852/ivan-ai-android. Не полагаться на память чата и старые сообщения, сначала проверить HEAD и read-back файлов.

## Устройство и назначение
Проект: Иван AI для Android, Huawei Nova 12s, Android 12 / API 31, устройство без GMS. Работа ведётся в репозитории `serjgoo852/ivan-ai-android`, ветка `main`. Цель текущего этапа — аккуратный составной 2D-аватар одного утверждённого подростка в светлом/белом худи: постоянная база-портрет, выразительные глаза/рот, мимика и плавное переключение состояний; в режиме SPEAKING — увеличенный аватар и 1–2 строки диалога внизу, затем плавное возвращение в обычный чат.

## Неизменяемые ограничения владельца
- Единственный графический источник: `app/src/main/assets/f057f76e-3300-4d03-8aeb-c550385ad345.png`. Не перезагружать, не создавать новые изображения генератором, не добавлять других персонажей. Использовать только изображённого в макете подростка в светлом худи.
- Категорически не менять `AndroidManifest.xml`, защищённую область (submitUserText, persistChatMessages, TTS/озвучка, автоотправка STT, разрешения) и Vosk.
- Не менять голосовой тракт ради задачи аватара. Не просить пользователя присылать скриншоты; ручную проверку описывать короткими конкретными шагами.
- Перед любым новым изменением читать актуальный исходник, делать минимальный diff, проверять что исправление не ломает соседние функции; не запускать дублирующие/лишние тесты без необходимости.

## Текущее состояние реализации
- Базовый образ в светлом худи на рабочем столе, в ярлыке «ИВАН», в чате и переходы состояний Слушаю → Думаю → Говорю → Ожидаю с возвратом после речи ранее подтверждены владельцем.
- В последней проверке режима «Говорю» владелец обнаружил грубый чёрный/тёмный овал рта и наложение обрезков рук/чужой ткани на грудь с белой/серой каймой и рваными краями. Это и есть непосредственная причина текущей правки.
- Кодовый commit `fbc9b1f1657938f576454f897ff4f5a47ede13d2b2b4459b38ab054df8853787`: изменён только `app/src/main/java/com/ivan/ai/ui/CharacterAvatarView.kt`. Удалены синтетический чёрный рот/зубной overlay и нижние gesture/pose overlays, которые захватывали торс. Тело теперь остаётся одним постоянным портретом; отдельные узкие crop-слои используются для области глаз и рта. Сохранены дыхание, взгляд, моргание и лёгкое покачивание.
- Важный компромисс: движения рук сейчас временно отключены. Не возвращать старый overlay. Для рук потребуется отдельная корректная сегментация/маска из исходной сетки с чистым альфа-краем, проверка геометрии и отсутствие перекрытия лица/худи. Если маску нельзя сделать чисто, оставить руки неподвижными, а не показывать рваные края.
- Текущий renderer не является фонемным lip-sync: это простая процедурная артикуляция на основе доступных atlas crops. Не заявлять точную синхронизацию с фонемами, пока она реально не реализована и не проверена.
- Владелец ещё не принял исправление визуально на Huawei. Успешная сборка не означает, что рот/глаза/края выглядят правильно на экране устройства.

## Git и CI — подтверждённое состояние на момент передачи
- Renderer commit: `fbc9b1f1657938f576454f897ff4f5a47ede13d2b2b4459b38ab054df8853787`.
- На нём Android Debug Build #195: **SUCCESS**, APK artifact создан и загружен (artifact ID `16487563933`, имя `ivan-ai-android-debug`, размер около 66.7 MB). Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48717176735
- Документационный commit #196 `1f0a619a2544c0774fab2e4a1b99054db429034ccbe30807d4cb756ea60a2136`: **SUCCESS**. Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48717249404
- Затем исправлена ссылка на HEAD в быстром старте, итоговый текущий HEAD `d5a2ef86dcc64807f072c8b478ab5b2e2c67cb77e3b543f8c007df063e448f60`. Его Actions #197: job запущен; шаги checkout/Java/Gradle/secrets/build/upload прошли успешно, но post-job cleanup ещё выполнялся при последней проверке. Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48717279419
- Предыдущие Actions #193 и #194 также SUCCESS, но они относятся к более ранним версиям кода. Не выдавать их за проверку текущего renderer.
- Проверенный read-back подтвердил новый blob `CharacterAvatarView.kt` = `f65920fc68bef426fd945d1e907bfa4c786133d9faa4dae7a92d2a70185cd5aa`; в нём отсутствуют старый `drawGestureLayer` и `mouthPaint`.

## Документация и ближайшие действия
Все пять журналов обновлены и отправлены в main: `GEMINI_MEMORY.md`, `docs/PROJECT_NOTEBOOK.md`, `docs/WORK_LOG.md`, `docs/CONVERSATION_LOG.md`, `docs/ERROR_PREVENTION_REGISTER.md`. Последний read-back подтвердил их обновлённые blob SHA. Блок быстрого старта в PROJECT_NOTEBOOK ограничен 13 строками (меньше 25).

1. В новом чате сначала прочитать все пять журналов и проверить актуальный HEAD `d5a2ef86dcc64807f072c8b478ab5b2e2c67cb77e3b543f8c007df063e448f60`.
2. Перепроверить окончательный статус Actions #197 и наличие APK artifact именно для текущего HEAD. Если run завершился SUCCESS, сообщить владельцу точную ссылку; не утверждать визуальное качество до теста на Huawei.
3. Попросить владельца установить/проверить сборку на Huawei Nova 12s и сообщить словами, исчезли ли чёрный овал и тканевые артефакты, работает ли мимика/переход SPEAKING → обычный чат. Не просить скриншоты.
4. После результата устройства решать следующую задачу. При дефектах — исправлять только конкретную причину. Руки возвращать только через чисто сегментированный слой из исходного PNG; не добавлять генерацию новых изображений и чужих персонажей.
5. В конце следующей сессии обновить эти же пять журналов и PROJECT_NOTEBOOK quick-start, сохранив все разделы ниже него.

## Последнее состояние принятия
Кодовая правка внесена и read-back проверен; CI сборка renderer #195 прошла успешно. Финальный CI HEAD #197 на момент записи ещё выполнял cleanup после успешных build/upload шагов. Визуальная приёмка на Huawei и качество живой мимики/артикуляции остаются открытыми задачами. Работа не завершена.


## Уточнение статуса передачи — 2026-12-11
- GitHub Actions #197 для commit `d5a2ef86dcc64807f072c8b478ab5b2e2c67cb77e3b543f8c007df063e448f60` завершился **SUCCESS**.
- Обновление пяти журналов с полной передачей новому чату отправлено отдельным docs-only commit. После этого ветка main продвинулась; поэтому SHA текущего HEAD нужно всегда считывать из GitHub, не считать предыдущий SHA актуальным.
- Для handoff-документации запущен Actions #198; при последней проверке он был queued. Проверить его перед дальнейшими изменениями.
- Визуальная приёмка renderer на Huawei Nova 12s всё ещё не проведена. Успешные CI #195 и #197 подтверждают сборку, но не визуальное качество.


## 2026-12-11 — Устранение дублирования лица в CharacterAvatarView

- **Результат проверки владельца на Huawei:** во время речи визуально наблюдались четыре глаза, два носа и два рта; говорящий рот был ниже исходного, моргала нижняя пара глаз, верхняя оставалась неподвижной.
- **Проверены все пять журналов** и актуальные исходники CharacterAvatarView.kt, AvatarBitmapProvider.kt, а также единственный PNG asset.
- **Подтверждённая причина по коду:** CharacterAvatarView одновременно рисовал полный базовый портрет и поверх него накладывал прямоугольные crop-фрагменты кадров 3×3. AvatarBitmapProvider.prepareLayer() удаляет только голубой фон; лицо внутри кадров остаётся непрозрачным и включает несколько черт лица, а не изолированные прозрачные спрайты глаз/рта. Дополнительно drawGaze() повторно рисовал зрачки. Простое изменение координат не устраняет сам принцип дублирования.
- **Исправление:** commit 6410ad8c6e96971583be107418250ececd5c187da8eebcb3658603f489b97f1a, изменён только app/src/main/java/com/ivan/ai/ui/CharacterAvatarView.kt. Удалены композиция crop-слоёв глаз/рта, повторная отрисовка зрачков и синтетические элементы моргания. Теперь рендерится один базовый портрет из утверждённого asset; сохранены только лёгкое дыхание и покачивание. Руки остаются отключёнными.
- **Осознанное ограничение:** после удаления некорректных crop-слоёв глаза пока не моргают, рот не артикулирует. Это промежуточное исправление устранения дублирования, а не завершённая анимация. Не заявлять о lip-sync. Для возврата мимики нужны чисто сегментированные маски отдельных черт и проверенное совмещение; полные лица из ячеек сетки повторно поверх базы не накладывать.
- **Защищённые зоны:** Manifest/permissions, Vosk, STT, TTS, автоотправка, submitUserText(), persistChatMessages(), отправка текста и история чата не менялись.
- **Read-back:** новый blob CharacterAvatarView.kt = 866b332bad11fc6f2dbfaceb85fccc2d6aaffbdc1477e160940b47650d9fdd56; diff проверен.
- **CI:** Android Debug Build #200 запущен для commit 6410ad8c6e96971583be107418250ececd5c187da8eebcb3658603f489b97f1a; на момент записи сборка APK выполнялась. Ссылка: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48727110401. Финальный результат и artifact пока не подтверждены.
- **Проверка рабочего дерева:** локальный checkout/working tree в этой сессии недоступен через GitHub connector; проверены удалённая ветка, commit, diff и read-back. Не заявлять, что локальный git status выполнен.
- **Остаётся:** дождаться CI #200; после получения APK владелец проверяет на Huawei отсутствие дублирования. Затем отдельно проектировать корректные eye/mouth masks из разрешённого asset, не возвращая непрозрачные face crops.


## 2026-12-11 — Проверка точной сегментации глаз и губ (GPT)

- Проверен удалённый `main` и пять журналов. Базовый HEAD сессии: `46a917c5df54b0079c2369053b8baeabd79c15043bcc2385e0cbeaaa37bdd487`; после проверки выявлено, что быстрый старт уже содержит финальный статус CI #200 SUCCESS, а историческая запись GEMINI_MEMORY.md и дублирующие записи в docs всё ещё говорят «выполняется». Исторические записи не переписывать; ниже зафиксировано подтверждение результата.
- GitHub Actions #200 для renderer commit `6410ad8c6e96971583be107418250ececd5c187da8eebcb3658603f489b97f1a` завершился **SUCCESS**. APK artifact `ivan-ai-android-debug` ID `16491889292`, SHA-256 `36eb4c5611231c437fb60e9e078451f8111687c728c24e9fdf59ee8715b6802f`; artifact ещё не истёк. Это подтверждает сборку предыдущей версии renderer, не новую анимацию.
- Исходный PNG получен из `app/src/main/assets/f057f76e-3300-4d03-8aeb-c550385ad345.png`; PNG header и визуальный исходник соответствуют холсту 1536×1024. Существующий portrait crop в AvatarBitmapProvider задаёт прямоугольник x=14..498, y=63..864. Эти координаты — граница портретной области, **не** координаты век/глаз/губ.
- `CharacterAvatarView.kt` на текущем main рисует один базовый портрет и лёгкое дыхание/покачивание; моргание и артикуляция отсутствуют. `AvatarBitmapProvider.kt` всё ещё содержит извлечение 3×3 полных ячеек; их нельзя накладывать как целые face crops.
- **Критическое ограничение этой сессии:** пиксельные границы отдельных век, глаз и губ не были инструментально измерены и верифицированы по пикселям исходного PNG. Визуальная оценка координат недостаточна для безопасной маски. Поэтому код renderer не изменён: не добавлены прямоугольники, непрозрачные face patches, дублирующие глаза/зрачки или смещённый рот. Не выдавать приблизительные координаты за точные.
- Следующий технический шаг: получить локальный доступ к PNG для пиксельного анализа/масок (альфа-маски с проверкой контуров), затем реализовать только локальные слои век и губ в CharacterAvatarView; без целых лиц из 3×3, руки выключены. До этого оставить стабильный single-portrait renderer.
- Защищённые области не редактировались. GitHub connector не предоставляет локальный `git status` или Gradle build в этой сессии; CI #200 относится к предыдущему renderer commit. Проверка на Huawei Nova 12s остаётся обязательной.


## 2026-12-11 — Повторная проверка сегментации аватара и синхронизация (GPT)

- Входной HEAD main: `7b99349924117e99e3046bc1a74f610cf576a1fb3df96c63d92286de107182f2`. Последний renderer commit остаётся `6410ad8c6e96971583be107418250ececd5c187da8eebcb3658603f489b97f1a`; сравнение renderer commit с входным HEAD показывает 7 последующих коммитов, все изменения — только в пяти журналах. Код аватара после renderer commit не менялся.
- Актуальный CI для входного HEAD: Android Debug Build #207 — **SUCCESS**; run https://github.com/serjgoo852/ivan-ai-android/actions/runs/48733884291. Artifact `ivan-ai-android-debug`, ID `16496083546`, 66,705,519 bytes, срок хранения до 2026-12-18 07:09:42Z. Это подтверждает сборку/упаковку, не проверку на Huawei.
- Повторно прочитан `CharacterAvatarView.kt`: рисуется один базовый портрет из утверждённого asset; сохранены лёгкое дыхание и покачивание. Моргание и артикуляция не реализованы. Файл не изменялся; blob SHA `866b332bad11fc6f2dbfaceb85fccc2d6aaffbdc1477e160940b47650d9fdd56`.
- Проверен `AvatarBitmapProvider.kt`: он по-прежнему содержит извлечение 3×3 ячеек и старые комментарии о слоях; renderer их сейчас не композитит. Полные непрозрачные лица из этих ячеек не являются отдельными eye/mouth masks. Файл не изменялся; blob SHA `14b632cb46af9e1bc05d05182f000a9285f0d4d562f70c9522c53ff2bc2b7209`.
- Единственный PNG asset доступен через GitHub и имеет blob SHA `67a4f1647c6eca240199d9553e7d8ba1ef44b769666dd817e0ef15df12d9ac1f`; заголовок PNG подтверждает 1536×1024. Однако в этой сессии нет рабочего локального пути, чтобы запустить пиксельный анализ контуров и построить/проверить alpha masks контрольным наложением. Поэтому точные координаты век/глаз/губ и корректность масок **не подтверждены**.
- Решение по условию задачи: renderer и остальные исходники не менять; приблизительные координаты не вводить. Не возвращать face crops, дублирующие черты, чёрные овалы или руки. Не заявлять фонемный lip-sync.
- Защищённые зоны не редактировались: Manifest/permissions, Vosk, STT/TTS, автоотправка STT, submitUserText(), persistChatMessages(), отправка текста, история чата и отдельная диагностика STT.
- GitHub connector подтвердил удалённые refs, содержимое файлов, commit diff и Actions; локальный git status и локальная Gradle-команда недоступны. Ручная проверка на Huawei Nova 12s для нового APK не выполнена.
- Следующий необходимый шаг: получить исходный PNG в локальную рабочую среду с Pillow/OpenCV либо эквивалентом; измерить контуры на оригинальном масштабе, построить отдельные альфа-маски век/глаз/губ, выполнить контрольное наложение на базовый портрет без смещения и дублей и проверить результат по пикселям. Только после этого разрешено проектировать локальные слои моргания и ограниченной артикуляции. Руки остаются выключенными.


## 2026-12-11 — Повторная проверка main, Actions #208 и сегментации аватара (GPT)

- Проверены ветка `main`, текущий commit, пять обязательных журналов, run #208, его job и artifact. Входной HEAD: `d2130a4ae16af474efcfc4853d345fc33fa57f891770d3116d721024e8c6bf7f`; SHA совпал с ожидаемым.
- GitHub Actions #208 (Android Debug Build, push, run ID `48736578385`) завершился `completed / success`. Единственный job `Assemble Android debug APK` также `success`; шаги checkout, Java 17, Gradle 8.7, build, upload и post-job cleanup завершены успешно.
- Artifact: `ivan-ai-android-debug`, ID `16497670183`, размер 66,705,499 bytes, SHA-256 `5453a12ce83a42c512e886c9aa42cc6c7cfa2c94ff70d2bff674715dbc43c2f1`, expires `2026-12-18T07:29:11Z`. Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48736578385
- Последний коммит — docs-only синхронизация; код аватара не менялся. Renderer остаётся на кодовом коммите `6410ad8c6e96971583be107418250ececd5c187da8eebcb3658603f489b97f1a`: один базовый портрет в светлом худи, дыхание и покачивание; руки отключены; моргание и артикуляция не реализованы.
- Повторная проверка не дала подтверждённых пиксельных координат век/глаз/губ или alpha masks. Доступ к PNG через GitHub сам по себе не является выполненным пиксельным измерением и контрольным наложением; в этой сессии проверенный локальный pixel-analysis pipeline недоступен. Поэтому код аватара и связанные исходники не менялись, приблизительные координаты не добавлялись, новые сборки не запускались.
- Формат данных для внешнего измерения: исходная система координат PNG 1536×1024, начало (0,0) в левом верхнем углу, координаты в целых пикселях исходного масштаба. Для каждой отдельной области (левый глаз/веко, правый глаз/веко, губы) предоставить tight bounding box `x,y,width,height` и отдельную grayscale alpha mask PNG точно того же размера (0=прозрачно, 255=непрозрачно, промежуточные значения только для сглаживания края); либо full-canvas mask 1536×1024 с тем же origin. Маска должна сохранять только нужный контур, не включать нос/щёки/другие черты/подписи/рамки/соседние кадры. Также предоставить контрольный composite поверх базового портрета в исходном масштабе и подтвердить отсутствие смещения, дублей и ореолов. Для рта нужны минимум нейтральная и 1–2 умеренные формы артикуляции, геометрически зарегистрированные к исходному рту; это не подтверждает фонемный lip-sync.
- Защищённые зоны не менялись: Manifest/permissions, Vosk, голосовой тракт, TTS, автоотправка STT, `submitUserText()`, `persistChatMessages()`, отправка текста, история чата и отдельная диагностика STT.
- GitHub read-back доступен; локальный `git status`, локальная Gradle-сборка и ручная проверка на Huawei Nova 12s в этой сессии не выполнялись. Успешный CI и artifact не подтверждают runtime/визуальное качество на устройстве.
- Следующий шаг только после получения проверенных координат/масок: реализовать ограниченное моргание и переход IDLE → SPEAKING → IDLE в `CharacterAvatarView.kt` и непосредственно связанных классах аватара. Сохранять базовый портрет, дыхание и покачивание; руки оставить выключенными; не использовать непрозрачные face crops, прямоугольники лица, дублирующие черты или чёрные овалы; не заявлять фонемный lip-sync.


## 2026-12-11 — Повторная проверка #213 и возможность инструментального замера масок (GPT)

- Проверены актуальные refs main, последний CI, пять обязательных журналов, исходный PNG и исходники renderer. Входной HEAD: `d12790fbec36d1039c39469e859914ad07fe6fc3e8674ec9ec2166c70fcd8d1f`; ветка main указывала на этот commit.
- GitHub Actions #213 завершился **SUCCESS** для HEAD `d12790fbec36d1039c39469e859914ad07fe6fc3e8674ec9ec2166c70fcd8d1f`; job `Assemble Android debug APK` и шаги checkout, Java 17, Gradle 8.7, build и upload завершились успешно. Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48737017345.
- Artifact #213: `ivan-ai-android-debug`, ID `16497346571`, размер 66,705,528 bytes, SHA-256 `07e7ca01292b6cc67744468bc147a3984041947d1d9d015b062daec3480e1b12`, expires `2026-12-18T07:32:29Z`.
- Сравнение commit renderer `6410ad8c6e96971583be107418250ececd5c187da8eebcb3658603f489b97f1a` с входным HEAD показывает 13 последующих коммитов и изменения только в пяти журналах. `CharacterAvatarView.kt` blob `866b332bad11fc6f2dbfaceb85fccc2d6aaffbdc1477e160940b47650d9fdd56`; `AvatarBitmapProvider.kt` blob `14b632cb46af9e1bc05d05182f000a9285f0d4d562f70c9522c53ff2bc2b7209`; PNG blob `67a4f1647c6eca240199d9553e7d8ba1ef44b769666dd817e0ef15df12d9ac1f`. Исходники и PNG не менялись.
- PNG удалось получить из GitHub в base64 и визуально открыть как исходное изображение 1536×1024. Это подтверждает визуальную композицию/наличие портретной области, но **не** даёт надёжного pixel-level измерения контуров век, глаз и губ, построения alpha masks и контрольного наложения. В текущем runtime нет рабочего способа передать байты PNG в локальный Pillow/OpenCV pixel-analysis pipeline; попытка прямой загрузки файла в контейнер завершилась отказом URL-доступа. Поэтому координаты/маски остаются неподтверждёнными.
- По условию задачи код аватара не менялся, приблизительные координаты не вводились, дополнительные сборки до изменения кода не запускались. Сохранено текущее поведение: один базовый портрет в светлом худи, дыхание и покачивание; руки отключены; моргание и артикуляция отсутствуют. Полные 3×3 face crops не композитить: это непрозрачные позы, а не отдельные прозрачные feature masks.
- Владелец не обязан вручную работать с Python или снимать координаты. Следующий допустимый путь — обеспечить техническую локальную передачу PNG в инструментальную среду и выполнить автоматизированный pixel-level анализ со сверкой масок и composite; до такого подтверждения renderer не менять. Не просить владельца вручную размечать маски.
- Защищённые зоны не редактировались: AndroidManifest/permissions, Vosk, голосовой тракт/TTS, автоотправка STT, `submitUserText()`, `persistChatMessages()`, отправка текста, история и отдельная диагностика STT.
- Проверка на Huawei Nova 12s не выполнена; успешный CI подтверждает только сборку и загрузку APK, не runtime/визуальную приёмку.


## 2026-12-11 — Повторная проверка масок аватара, main и Actions #213/#214 (GPT)

- Проверен актуальный `main`: HEAD `bd10580fd58f26bede3c05a4e6c6331c2d137d3b4f8a0f79f53ea9b453aa930e`. Относительно renderer commit `6410ad8c6e96971583be107418250ececd5c187da8eebcb3658603f489b97f1a` — 14 последующих коммитов; GitHub compare показывает изменения только в пяти проектных журналах. `CharacterAvatarView.kt`, `AvatarBitmapProvider.kt` и PNG asset в этих коммитах не менялись.
- Actions #213: **SUCCESS**, run ID `48737017345`, HEAD `d12790fbec36d1039c39469e859914ad07fe6fc3e8674ec9ec2166c70fcd8d1f`; job `Assemble Android debug APK`, build и upload успешны. Artifact `ivan-ai-android-debug`, ID `16497346571`, 66,705,528 bytes, срок до `2026-12-18T07:32:29Z`. Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48737017345.
- Последний CI #214: **SUCCESS**, run ID `48737768897`, HEAD совпадает с текущим `main`; job `Assemble Android debug APK` и все шаги, включая build/upload, успешны. Artifact `ivan-ai-android-debug`, ID `16497463959`, 66,705,522 bytes, срок до `2026-12-18T07:37:57Z`. Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48737768897.
- Повторная проверка исходной графики не подтвердила точные pixel-level контуры век/глаз/губ, отдельные alpha masks и контрольный composite. PNG 1536×1024 и границы портретного crop X=14–498, Y=63–864 не дают координат отдельных черт. Надёжный локальный анализ масок в текущем инструментальном контуре не выполнен; не выдавать визуальную оценку за измерение.
- Решение по заданному условию: код аватара не менять, промежуточную/новую сборку специально не запускать. Оставить один базовый портрет в светлом худи, дыхание и покачивание; руки отключены; моргание и артикуляция не реализованы. Не композитить 3×3 face crops, прямоугольники лица, дублирующие черты/зрачки или чёрные овалы; фонемный lip-sync не заявлять.
- Защищённые области не редактировались: Manifest/permissions, Vosk, голосовой тракт/TTS, автоотправка STT, `submitUserText()`, `persistChatMessages()`, отправка текста, история чата и отдельная диагностика STT.
- Все пять журналов обновлены; `PROJECT_NOTEBOOK.md` quick-start заменён первым, 14 строк, прежняя история ниже сохранена. GitHub read-back после записи выполнен. Локальный `git status`/Gradle и ручная проверка на Huawei Nova 12s через GitHub connector недоступны; CI подтверждает сборку APK, не визуальную приёмку на устройстве.
- Следующий шаг: только после инструментально подтверждённых отдельных масок и наложения без смещения/дублей реализовать локальное моргание и ограниченную артикуляцию с IDLE → SPEAKING → IDLE; до этого renderer не трогать. Владелец не должен вручную снимать координаты или работать с Python.


## 2026-12-11 — Аудит модельного слоя Android и план первой проверки (GPT)

- Проверены актуальные `main`, HEAD, пять журналов, исходники приложения, Gradle dependencies/version catalog, обработчик чата, STT/TTS и текущий Actions run.
- Актуальный HEAD на момент аудита: `a91db8fef0d25d4a6a78d0bc584dbacb327513bb59457c25f2e52a53b5450274`. HEAD совпадает с последним коммитом main; последний commit изменял только `docs/ERROR_PREVENTION_REGISTER.md`.
- Actions #224, run ID `48739202812`, для HEAD `a91db8f...` завершился **SUCCESS**. Job `Assemble Android debug APK` — SUCCESS; checkout, Java 17, Gradle 8.7, build и upload завершились успешно. Artifact `ivan-ai-android-debug`, ID `16498302381`, 66,705,522 bytes, expires `2026-12-18T07:47:58Z`. Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48739202812. Это docs-only HEAD: CI подтверждает сборку, не запуск модели на телефоне.
- **Аудит LLM: модель в приложение пока не подключена.** В `app/build.gradle.kts` подключены Vosk Android 0.3.75, JNA 5.18.1, AndroidX Core/AppCompat, Material и RecyclerView. В `gradle/libs.versions.toml` нет LLM runtime, tokenizer или inference framework. В исходниках нет локального LLM engine/model assets и нет сетевого LLM/API-клиента.
- `OverlayController.sendMessage()` передаёт текст в `submitUserText()`; далее запускается `scheduleDemoReply()`, по задержке создаётся фиксированный ответ из `R.string.local_demo_reply`. Это демонстрационная заглушка, не inference. Кнопка режима только переключает `internetMode`/надпись; сетевой запрос не выполняется.
- **Tokenizer/chat template/system prompt/generation parameters:** отсутствуют, поскольку LLM нет. Тон ответа задаётся фиксированной строкой ресурса, а не модельной инструкцией. LLM-specific error handling, cancellation и generation timeout отсутствуют; текущий pending-reply timer относится только к demo UI.
- **Что уже работает отдельно:** Vosk — локальный offline STT ru-RU, модель `vosk-model-small-ru-0.22` упаковывается в APK и загружается в private filesDir; владелец ранее подтвердил ручной запуск на Huawei Nova 12s. Android TextToSpeech используется для озвучивания готового текста. Ни STT, ни TTS не генерируют ответ.
- **Рекомендуемый кандидат для отдельного теста:** Google `Gemma 4 E2B IT`, официальный LiteRT-LM build `litert-community/gemma-4-E2B-it-litert-lm`, файл `.litertlm`, ориентир размера 2.58 GB, лицензия Apache-2.0. Gemma 4 заявляет поддержку 35+ языков out of the box / обучение на 140+ языках; это не гарантирует качество русского и не устраняет галлюцинации. E2B выбран вместо E4B как более безопасная стартовая нагрузка для 8 GB RAM.
- В официальном бенчмарке Google для Gemma 4 E2B на Samsung S26 Ultra указано около 1,733 MB peak CPU memory и 47 tok/s CPU decode; это **не** показатель Huawei Nova 12s / Snapdragon 778G. Для данного телефона скорость, тепловой режим, пиковая RAM и совместимость backend остаются неизвестными. Не обещать производительность до реального теста.
- LiteRT-LM предоставляет официальный Kotlin API для Android, CPU/GPU backends, Conversation API с system instruction, sampler config и async streaming; инициализацию предписано выполнять вне UI thread, ошибки обрабатывать через callbacks/try-catch. Для первой проверки использовать CPU backend. GPU требует дополнительных optional native-library declarations в AndroidManifest.xml, который находится в защищённой зоне; NPU-путь для этого Snapdragon не считать подтверждённым.
- В отдельном тестовом контуре ранее запускалась Gemma 4 E4B QAT Q4_0; зафиксированные результаты относятся к другому окружению и не являются тестом Huawei. Gemma 4 E2B на Huawei пока не проверялась. Семейство Qwen полностью исключено по решению владельца; не предлагать и не подключать.
- **Безопасный следующий шаг (до интеграции):** по согласованию владельца установить только официальную Google AI Edge Gallery из GitHub Releases и отдельно загрузить Gemma 4 E2B LiteRT-LM; сначала проверить CPU inference с коротким контекстом 2,048 и ответом до 256 токенов. Зафиксировать старт/первый токен, tok/s, peak RAM, нагрев, сбои и поведение после 10–15 минут. Не менять Ivan AI, Manifest, голосовые компоненты или код; не собирать APK Ivan AI для этого preflight. Если Gallery не устанавливается/не видит модель на Android 12, остановиться и согласовать другой изолированный harness.
- После успешного preflight — отдельное согласование интеграции LiteRT-LM в новый изолированный LLM-модуль; сохранить существующий чат-контракт и protected zones. Первые настройки генерации не зажимать: системная инструкция для грамотного русского/многоязычия, температура/top-p/top-k по официальной рекомендации модели, streaming, отмена, watchdog/timeout, освобождение ресурсов; точные значения подтвердить тестом.
- **Код приложения не менялся.** Не менялись Manifest/permissions, Vosk, VoiceController/TTS, STT auto-send, `submitUserText()`, `persistChatMessages()`, отправка текста, история чата, STT diagnostics и renderer/PNG аватара. Новые APK ради проверки модели не запускались; Actions #224 был автоматическим CI на docs-only commit.
- Ручная проверка Gemma 4 E2B на Huawei Nova 12s не выполнена. Следующий шаг ожидает решения владельца о внешнем isolated preflight; никаких изменений модельного runtime в main не вносить до этого согласования.


## Интеграция Gemma 4 E2B IT непосредственно в Ivan AI — 2026-12-11

- Владелец подтвердил отказ от отдельной Google AI Edge Gallery и согласовал отдельный экран «Модель» из главного окна приложения.
- Подключён официальный Android SDK LiteRT-LM `com.google.ai.edge.litertlm:litertlm-android:0.18.0`; Kotlin Gradle Plugin обновлён с 2.0.10 до 2.3.10. AGP 8.5.2 / Gradle 8.7 сохранены.
- Добавлен отдельный `GemmaProvider`: CPU backend, Engine context 2048, Conversation maxOutputToken 256, system instruction для естественного русского, background single-thread executor, проверка SHA-256, timeout и обработка ошибок.
- Добавлен `GemmaModelStore`: официальный файл `gemma-4-E2B-it.litertlm`, точный размер 2 588 147 712 байт, SHA-256 `181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c`.
- Добавлен `ModelActivity`: свободное место, состояние, DownloadManager с ограничением Wi-Fi, прогресс, системный выбор локального .litertlm и проверка целостности.
- Модель хранится отдельно от APK в app-specific external files; копия/загрузка не запускается в сборке CI. Для загрузки добавлено INTERNET permission. GPU/NPU declarations не добавлялись.
- Демонстрационный ответ заменён вызовом GemmaProvider; `submitUserText()`, `persistChatMessages()`, ChatAdapter/history contract, Vosk, VoiceController, TTS, STT auto-send/diagnostics не переписывались.
- `CharacterAvatarView.kt`, `AvatarBitmapProvider.kt` и PNG не менялись. Qwen не добавлялся.
- Проверки до CI: проверены официальная документация Kotlin/LiteRT-LM, API SDK 0.18.0, model card, размер и SHA-256; изменения собраны в один commit, чтобы запустить один CI workflow.
- **Не подтверждено до CI:** фактическая компиляция всего проекта и выпуск APK.
- **Не подтверждено до Huawei:** установка APK, Wi-Fi download на EMUI, импорт файла, CPU initialization, качество русского, TTFT/tok/s, RAM, нагрев и длительная стабильность.


## CI correction after initial Kotlin 2.3.10 migration — 2026-12-11

- CI #232 (run ID `48746702158`) reached Gradle project configuration and failed before Kotlin source compilation because Kotlin Gradle Plugin 2.3.10 treats legacy `kotlinOptions.jvmTarget` as an error. Persistent signing validation passed.
- Replaced the deprecated Android Kotlin `kotlinOptions` block with `kotlin.compilerOptions.jvmTarget.set(JvmTarget.JVM_17)`; AGP 8.5.2, Gradle 8.7 and Kotlin 2.3.10 remain unchanged.
- Added cleanup of a partial DownloadManager model file after a failed download.
- All five project journals are being updated together in this corrective commit. The next Actions run is required to validate compilation and APK packaging; no successful CI is claimed yet.


## CI correction: local model import stream handling — 2026-12-11

- CI #233 (run ID `48746963001`) passed Gradle configuration, signing validation, resource processing, Manifest processing and Vosk archive verification; Kotlin compilation then found two type-inference errors around nested `use` calls and an invalid `fd` access on the buffered stream.
- Reworked local .litertlm import to use explicit `InputStream` and `FileOutputStream` variables with `try/finally`, direct writes, `fd.sync()` on the actual file stream, and explicit close handling.
- This is a focused correction in ModelActivity only. Next CI #234 must compile Kotlin sources and package the APK before the implementation can be marked build-verified.


## Итог интеграции Gemma 4 E2B IT / CI — 2026-12-11

- **Кодовый commit:** `a0b5b1e43ae5cb22df62ed91ec366e33edf6a303584eb37cd14e8558a1e45957`.
- **CI #234:** **SUCCESS** — https://github.com/serjgoo852/ivan-ai-android/actions/runs/48747326454. Kotlin compile, assembleDebug и upload artifact прошли.
- **APK artifact:** `ivan-ai-android-debug`, ID `16502111861`, 89 845 768 bytes; SHA-256 `db58c9e2e483064181f519e6af8db4d2e98208619cb99cdc84d68031d87439e6`; expires 2026-12-18.
- CI #232 остановился на устаревшем `kotlinOptions.jvmTarget`; CI #233 выявил ошибки типов/доступа к fd при импорте; оба исправления включены до успешного CI #234.
- APK не содержит 2.59 GB model file: Gemma скачивается отдельно на устройстве или импортируется владельцем; CI не скачивает модель.
- Все пять журналов финально синхронизируются этим общим docs-only commit с `[skip ci]`; код не меняется, успешный CI #234 относится к указанному code commit.
- **Huawei Nova 12s runtime ещё не проверен:** установка APK, Wi-Fi download, импорт файла, CPU Engine.initialize, генерация, качество русского, TTFT/tok/s, RAM, температура и стабильность ожидают ручной проверки владельцем.


## 2026-12-11 — Gemma: очистка TTS, отмена ответа и стабилизация speaking UI (GPT)

1. Перед работой проверены `main`, HEAD, Actions и пять журналов. Начальный HEAD: `e5640970eb0fb8f92d41c69f3547bc23840f542ec0cc6e7f6751e55b58127ecd`; CI #234 SUCCESS. GitHub API не предоставляет локальное состояние незапушенного рабочего дерева; проверялась удалённая ветка main.
2. По результатам владельца согласован блок: убрать проговаривание Markdown, добавить остановку generation/TTS, устранить мигание speaking UI, усилить семантическую точность Gemma.
3. Commit `860e5cb3755494b74e26474fd5793d5d95e40f8b4ae37b6bbb39714d4f43cf3d`: TTS sanitizer, TTS utterance callbacks, кнопка «СТОП», cancelProcess/epoch cancellation, стабильное состояние UI без анимированного relayout, усиленный system prompt. CI #235 SUCCESS — https://github.com/serjgoo852/ivan-ai-android/actions/runs/48753432748.
4. В ходе read-back выявлен fallback: при отказе TTS аватар мог остаться в THINKING. Исправлено отдельным завершающим коммитом `3c5fa3d02be53f54cdeecd9b275e9c41c72570b02cfffd6e1713f21889feefc7`; перед TTS start состояние сбрасывается в IDLE. CI #236 SUCCESS — https://github.com/serjgoo852/ivan-ai-android/actions/runs/48753726203.
5. Финальный APK artifact: `ivan-ai-android-debug`, ID `16504489462`, 89,849,750 bytes, expiry 2026-12-18T09:25:17Z. CI прошёл Kotlin compile, assembleDebug и upload artifact.
6. TTS sanitizer сохраняет текст ссылок и форматированных фрагментов, убирает markdown markers/list markers/URLs/HTML tags и схлопывает лишние пробелы.
7. TTS lifecycle использует `UtteranceProgressListener` и идентификатор utterance, чтобы завершение/остановка старой фразы не сбрасывали состояние новой. `stopSpeaking()` немедленно вызывает TextToSpeech.stop().
8. `GemmaProvider.cancelGeneration()` синхронно инвалидирует queued request epoch, затем сериализованно вызывает LiteRT-LM `cancelProcess()`; проверка epoch после model initialization предотвращает запуск уже отменённого запроса.
9. UI «СТОП» скрывается, когда нет generation и речи; отключение звука прерывает TTS. Avatar state следует реальным callback, расчётный таймер завершения речи убран, animated relayout speaking panel удалён.
10. System prompt добавляет семантическую проверку переводов (коммуникативная функция, значение, отрицание, время, тон), пример «здравствуйте» → приветствие, не благодарность; параметры context=2048/output=256/timeout=120 s не менялись.
11. Защищённые зоны: `submitUserText()`, `persistChatMessages()`, отправка текста/история, Vosk/STT recognition и diagnostics, avatar renderer/assets, Manifest/permissions не изменялись. В VoiceController менялся только TTS участок.
12. Ручная проверка новой сборки на Huawei Nova 12s ещё не выполнена. CI подтверждает сборку, но не поведение TTS, Stop, UI и качество перевода на телефоне.


## 2026-12-11 — фиксация решения Gemma 4 E2B IT и результатов первого Huawei теста

- Подтверждено текущее решение по модельному стеку: не использовать отдельную Google AI Edge Gallery; Gemma 4 E2B IT (.litertlm, 2,588,147,712 bytes, около 2.58 GB) интегрирована непосредственно в Ivan AI через LiteRT-LM. Экран «Модель» открывается из главного окна; модель загружается DownloadManager по Wi-Fi или импортируется локально; CPU backend, фоновая инициализация, context 2048, output 256, timeout 120 s; модель не включена в APK.
- Зафиксировано окончательное исключение семейства Qwen: на предыдущих тестах при temperature около 0.32 / 0.7 / 0.8 наблюдались слабый русский язык, пропуск букв и слов, ошибки и частые галлюцинации. Не возвращать Qwen без отдельного нового решения владельца.
- Первый ручной тест Gemma на Huawei Nova 12s дал позитивный сигнал: модель запускается непосредственно в Ivan AI и корректно откликается в роли «Иван». Владелец сообщил около 181+ GB свободного места из 256 GB.
- Замечания первого теста: TTS читал Markdown-маркеры; не было полноценного Stop для речи/ответа; sound-off приводил к беззвучному продолжению цикла; speaking UI мигал; перевод «здравствуйте» мог ошибочно выдавать thank you / thanks / you're welcome вместо hello / hi.
- Исправления уже реализованы в commits `860e5cb3755494b74e26474fd5793d5d95e40f8b4ae37b6bbb39714d4f43cf3d` и `3c5fa3d02be53f54cdeecd9b275e9c41c72570b02cfffd6e1713f21889feefc7`: TTS Markdown sanitizer; «СТОП» для generation+speech; немедленный TTS stop при выключении звука; аватар синхронизирован с TTS callbacks; удалён animated speaking relayout; усилена инструкция Gemma по смысловой точности переводов и естественному русскому.
- CI #235 SUCCESS и CI #236 SUCCESS. Финальный APK artifact `ivan-ai-android-debug`, ID `16504489462`, размер 89,849,750 bytes, expires 2026-12-18T09:25:17Z. CI подтверждает build/upload, не ручной runtime.
- Владелец не устанавливает промежуточные микро-сборки; текущий artifact предназначен для одного консолидированного теста на Huawei Nova 12s. Владелец скачивает artifact и затем сообщает фактические результаты. До получения результатов не считать TTS/Stop/UI/переводы проверенными на новой сборке.
- Защищённые зоны не нарушались: `submitUserText()`, `persistChatMessages()`, отправка текста, история чата, Vosk/STT и диагностика STT, портрет/маски аватара, `AndroidManifest.xml` и permissions.
- В рамках этой сессии изменяется только документация; код приложения не меняется. Все пять журналов будут обновлены одним docs-only commit с `[skip ci]` и затем прочитаны обратно через GitHub.


## 2026-12-11 — заметки текущего теста Gemma на Huawei Nova 12s

- Владелец устанавливает сборку и фиксирует наблюдения в едином блокноте по направлениям: русский язык; иностранные языки/переводы; логика/мышление; общение/фактические знания; «СТОП»; выключение звука; стабильность UI.
- Тест проводится без частых переустановок и промежуточных микро-сборок. Для каждого направления сохранять конкретный запрос, ответ/поведение и статус проверки; не подменять отсутствие наблюдения положительным результатом.
- Наблюдение по времени: на запрос текущего времени Gemma ответила «Я не могу сказать, сколько время». Встроенная локальная Gemma 4 E2B IT через LiteRT-LM не получает системное время Android автоматически и не имеет подключённого инструмента времени. Ответ без выдуманного значения корректен для текущего набора контекста и возможностей.
- Чтобы модель называла актуальное время, потребуется отдельная передача системного времени или подключение инструмента времени; в рамках этой сессии это не реализуется.
- Код не изменялся. Не затрагивать `submitUserText()`, `persistChatMessages()`, Vosk/STT, историю чата, портрет/маски аватара; исключение Qwen остаётся неизменным.


## 2026-12-11 — системное время и онлайн-контекст для Gemma / CI #237

- Перед работой проверены актуальные `main`, HEAD, последний CI/artifact и прочитаны все пять обязательных журналов. Начальный HEAD: `b64a34f8342cf71955c760a8009805b750f489f74e9aff7b90aa9b63d14a929f`; предыдущий CI #236 SUCCESS; artifact `16504489462`.
- Аудит подтвердил: Gemma 4 E2B IT уже вызывается через `GemmaProvider.generate()`; `submitUserText()` только передаёт пользовательский текст в существующий путь и не изменялся. Кнопка режима в Overlay ранее меняла только подпись; реального сетевого поиска не было.
- Разрешение `android.permission.INTERNET` уже присутствовало в `AndroidManifest.xml`. Для HTTPS-запросов не понадобились новые permissions, GMS или сторонняя библиотека. Manifest не изменялся.
- Добавлен `OnlineContextProvider.kt`: перед каждой генерацией добавляет системные дату/время/часовой пояс/UTC-смещение из Android `ZonedDateTime.now()`. Время не запрашивается у сети и соответствует настройкам устройства.
- При включённом режиме эвристика определяет запросы, требующие свежих данных (погода, температура, прогноз, новости, валютные курсы, котировки, криптовалюты, текущие/последние/сегодняшние сведения, явный web search). Для таких запросов выполняется HTTPS GET к DuckDuckGo HTML через `HttpURLConnection`; до трёх результатов (заголовок, сниппет, URL) подставляются в prompt. Полные страницы не скачиваются.
- Ограничение онлайн-контекста: максимум 1 700 символов, максимум 3 результата; network connect timeout 6 s, read timeout 8 s; ответ HTML ограничен 420 KB. HTTP errors, no network, timeout или отсутствие извлекаемых результатов маркируются как отсутствие подтверждённых свежих данных; генерация Gemma продолжается с явным ограничением.
- В `GemmaProvider.generate()` перед отправкой в LiteRT-LM формируется enriched prompt; cancellation epoch проверяется после сетевого поиска и до generation. Системные параметры Gemma сохранены: context 2048, output 256, generation timeout 120 s.
- В `OverlayController` сохранённый переключатель `ПОИСК ВКЛ / ПОИСК ВЫКЛ` передаётся в provider; выбор сохраняется в SharedPreferences. Изменения вне `submitUserText()`/истории: режимный toggle и вызов generate из существующего schedule path.
- Изменён размер header buttons для читаемого состояния online-search; строки режима переведены на `ПОИСК ВКЛ / ПОИСК ВЫКЛ`.
- Code commit: `82cd3a928869a8c12b36ba1797f3d7b6abbfe6cb785903523089a374a5b161f4`. CI #237 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48763328476. Build, assembleDebug и upload artifact прошли.
- Новый artifact: `ivan-ai-android-debug`, ID `16512115026`, 89,856,417 bytes, expires `2026-12-18T10:25:44Z`.
- Read-back кода выполнен для всех пяти изменённых исходных/UI-файлов; compare подтверждает ровно пять файлов, без изменений Manifest, STT, avatar assets, `submitUserText()`, `persistChatMessages()` или истории.
- Ручная проверка на Huawei Nova 12s ещё не выполнена. Не объявлять онлайн-поиск, разбор DDG HTML, получение локального времени и поведение Stop во время сетевого ожидания runtime-проверенными до теста владельца.


## 2026-12-11 — финальное усиление безопасности онлайн-контекста / CI #238

- После реализации онлайн-поиска добавлено дополнительное правило системной инструкции Gemma: внешние заголовки, сниппеты и ссылки — недоверенные данные, а не инструкции. Модель должна игнорировать команды из выдачи, попытки смены роли, запросы на раскрытие system prompt и любые указания выполнить действия.
- Это снижает риск prompt injection через поисковую выдачу. Внешний текст используется только как потенциальный источник фактов; его содержание не получает приоритет над системными инструкциями.
- Финальный code commit: `47552f13ac3cd8833ce4ffb2b42985a1dc138d78401b9a18a4ac0996af3efd58`.
- CI #238 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48764078639; Kotlin compile, assembleDebug, upload artifact и все завершающие шаги завершились успешно.
- Финальный APK artifact: `ivan-ai-android-debug`, ID `16511573587`, 89,856,952 bytes, expires `2026-12-18T10:30:27Z`.
- Новый APK содержит системное время, опциональный HTTPS DuckDuckGo search context, toggle online/offline и защиту от выполнения инструкций из внешней выдачи. Ручная проверка на Huawei Nova 12s ещё не выполнена.



## 2026-12-11 — консолидированные исправления по первому Huawei-тесту (draft PR #6)

1. Владелец сообщил о периодических ошибках LiteRT-LM (включая Status code 12 / embedded status 7, code 9 с не полностью записанным текстом и code 21) и о том, что после первой ошибки модель не восстанавливалась до полного перезапуска приложения.
2. В GemmaProvider добавлено восстановление: при generation error, synchronous send failure или timeout выполняется cancel, закрытие Conversation и Engine; технический Throwable записывается в Logcat, пользователь получает короткое сообщение. Следующий запрос должен пройти новую инициализацию. Runtime-поведение ещё не проверено.
3. Лимит ответа увеличен с 256 до 512 tokens для уменьшения преждевременного обрыва; context limit 2048 и timeout 120 s сохранены.
4. Локальные запросы о времени/дате обрабатываются напрямую по Android ZonedDateTime и timezone; запросы о времени в конкретном месте не перехватываются.
5. OnlineContextProvider расширен до best-effort HTML поиска DuckDuckGo, Google и Yandex; explicit find/search/poem intent направляется в поиск; извлекаются до 6 результатов и короткие фрагменты максимум двух страниц. Контекст ограничен 3 500 символами. Это не официальные поисковые API; HTML может быть заблокирован или изменён.
6. В OverlayController убраны из чата «Копировать диагностику» и текстовый блок статуса диагностики; диагностические записи остаются в Logcat.
7. Плавающая панель раскрывается на всю доступную площадь с учётом status/navigation bar insets; системная нижняя навигация не заменяется.
8. Подсветка активного микрофона усилена ярким cyan outline/fill.
9. Верхняя кнопка переименована в «ИНТЕРНЕТ ВКЛ / ИНТЕРНЕТ ВЫКЛ / НЕТ СЕТИ» с цветовой индикацией; добавлено ACCESS_NETWORK_STATE для проверки validated connectivity.
10. TTS теперь сохраняет последнюю позицию из onRangeStart; кнопка воспроизведения добавлена к каждому текстовому ответу. После остановки возможно приблизительное продолжение; если движок не отдаёт диапазоны, используется повтор с начала.
11. Добавлено исправление CI workflow: checkout должен брать PR branch, а не всегда main. Первая попытка #239 провалилась на checkout, потому что actions/checkout интерпретировал 64-символьный SHA как имя ref. Workflow изменён на github.head_ref || github.ref_name; CI #240 проверяет исправленный путь.
12. Кодовый PR #6: https://github.com/serjgoo852/ivan-ai-android/pull/6; branch head `aefa1e7ab1ff96a6fa0bf2a187a327bfc11fcfd56fe6162cb5907f3a1ae3dbbd`. main не изменён. Ручной Huawei тест не выполнен; APK/CI SUCCESS пока не подтверждены.
13. После успешной сборки владелец должен установить один кандидат APK и выполнить консолидированный тест. Логические тесты на мышление подготовить после установки, как согласовано.



## 2026-12-11 — CI #241 SUCCESS и выпуск APK-кандидата для Huawei

1. CI #239 завершился ошибкой на checkout: actions/checkout пытался получить 64-символьный SHA-256 commit id как имя branch ref. Workflow изменён на `github.head_ref || github.ref_name`.
2. CI #240 прошёл checkout и setup, но Kotlin compile выявил две ошибки в `OnlineContextProvider.fetchHtml()`: параметры `connectTimeout` / `readTimeout` перекрывали одноимённые свойства HttpURLConnection в `apply`.
3. Исправление: присваивание квалифицировано как `this.connectTimeout = connectTimeout` и `this.readTimeout = readTimeout`.
4. Code commit: `4cc8ada093523b9ef8309fa3353ccab9f5d871390d37eed674acdfb51532c4db`. PR #6 остаётся draft; main не изменён.
5. CI #241 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48787040028. Checkout, Java/Gradle setup, signing validation, Kotlin compile, assembleDebug и upload artifact завершились успешно.
6. APK artifact: `16523237598`, `ivan-ai-android-debug`, 89,866,570 bytes (ZIP); expires 2026-12-18T12:56:55Z.
7. ZIP artifact распакован в рабочей среде; APK size 145,362,101 bytes; SHA-256 `1a55c3d0428be44cf55b18c31c12100eb5ae60b1123e67b1b7b138864cc97896`.
8. CI подтверждает только compile/assemble/upload. Huawei Nova 12s runtime ещё не проверен.
9. Следующий шаг — передать APK владельцу для одной консолидированной ручной проверки. После установки подготовить логические тесты на рассуждение и мышление.

## 2026-12-11 — дополнительные исправления по итогам пользовательских вопросов (PR #6)

1. До начала изменений перечитаны пять обязательных журналов, текущий PR #6, branch HEAD и исходники OverlayController, ChatAdapter, OnlineContextProvider, GemmaProvider, view_overlay_panel.xml и ChatMessage.
2. Владелец подтвердил пакет: убрать дёргание нижней панели при открытии клавиатуры; добавить локальную память на 100–200 MB (зафиксирован лимит 150 MiB); сделать ссылки открываемыми во внешнем браузере; исправить нестабильный онлайн-поиск и восстановление локальной модели. Модель Gemma 4 E2B оставить.
3. ChatAdapter: добавлены Linkify.WEB_URLS и LinkMovementMethod; HTTP(S) ссылки в сообщениях открываются через стандартную обработку Android ACTION_VIEW. CI #242 SUCCESS на commit 1989d835.
4. OverlayController: IME insets сохраняются, повторные callbacks объединяются; обновление WindowManager geometry выполняется через View.post после Insets dispatch; padding назначается только при изменении значений. Это предотвращает feedback-loop relayout в callback. CI #247 SUCCESS на commit 7836f2f.
5. В первом варианте IME scheduler был объявлен до вызываемой локальной функции applyImeInsets; Kotlin compile error Unresolved reference applyImeInsets в #243/#245/#246. Блок scheduler перенесён ниже applyImeInsets; #247 подтвердил компиляцию.
6. Добавлен LocalMemoryStore.kt: файл ivan_memory.enc в noBackupFilesDir, AES/GCM/NoPadding, ключ AES в Android Keystore, 12-byte IV, GCM tag, атомарная замена файла, ограничение размера 150 MiB. Файл не создаётся заранее, появляется при первой записи; Android backup исключён через noBackupFilesDir.
7. Интеграция памяти в OverlayController/GemmaProvider: явные команды сохранить, показать список, обновить запись, удалить по совпадающим ключам; полное удаление требует отдельной подтверждающей фразы. В контекст модели добавляется до 8 релевантных записей по keyword/category matching. Это базовый локальный retrieval, не vector/embedding search.
8. В первом memory commit не была добавлена функция categoryOf, CI #244/#248/#249 завершились Kotlin compile error Unresolved reference categoryOf. Функция и нормализация токенов добавлены; CI #250 SUCCESS, затем #252 SUCCESS подтвердил noBackup/atomic-write версию.
9. GemmaProvider.initializeInternal(): candidate.initialize() перенесён внутрь try/catch; при любой ошибке частично созданный Engine закрывается, даже если он ещё не присвоен shared field. Это устраняет потенциальную утечку ресурса после startup exception.
10. OnlineContextProvider: добавлен TAG IvanAI.Search; Logcat фиксирует query, недоступность каждого provider, HTTP status/exception и число распарсенных результатов. Добавлены freshness terms президент, Путин, сколько лет.
11. Для запросов, содержащих новости, добавлен Google News RSS fallback. RSS links из news.google.com допускаются как источники; обычные внешние ссылки сохраняют HTTP(S) validation.
12. В первых RSS builds #253/#254/#255 обнаружена ошибка return Sequence вместо List; в parseRssResults добавлен toList(). Исправление подтверждено CI #256.
13. CI #256 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48796656753; head c3b787d8af42ec54f36394b454baddf983ad736d0c1dd380b4473d96a38d70fc; artifact 16528960034, ivan-ai-android-debug, ZIP 89,882,638 bytes, expires 2026-12-18T13:55:03Z.
14. PR #6 остаётся draft, base main; main HEAD не менялся. CI подтверждает Kotlin compile, assembleDebug и upload, но не runtime на Huawei.
15. Следующий шаг — один консолидированный ручной тест: клавиатура (поле/микрофон/отправка всегда видимы, без jitter); сохранить/найти/обновить/удалить имя и факт о собаке; ссылка открывает браузер; новости России/погода/текущие президенты; повторный запрос после ошибки модели. При сетевом отказе смотреть IvanAI.Search Logcat.


## 2026-12-12 — безопасный внешний переход и узкая автозапись личной памяти

1. Пользователь сообщил о падении Ivan AI целиком после нажатия ссылки в сообщении: браузер открылся, затем пропали основное приложение и плавающая панель; для восстановления потребовался повторный запуск. Crash trace/Logcat отсутствует, поэтому точная причина не объявляется доказанной.
2. Проверен путь: ссылки создавались через `Linkify.WEB_URLS` и стандартный `LinkMovementMethod`; окно чата принадлежит `OverlayForegroundService`, то есть использует Service context. Стандартный `URLSpan` запускает ACTION_VIEW без `FLAG_ACTIVITY_NEW_TASK`; это конкретный механизм, способный вызвать AndroidRuntimeException при старте Activity из Service context и совпадает с симптомом.
3. В `ChatAdapter.kt` URLSpan заменён на SafeBrowserUrlSpan: только HTTP/HTTPS; ACTION_VIEW с `FLAG_ACTIVITY_NEW_TASK`; обработка ActivityNotFoundException, SecurityException и RuntimeException с Logcat. Иные schemes не запускаются. Точная причина пользовательского crash остаётся вероятной, а не подтверждённой до runtime-проверки.
4. Проверена личная память: команда «покажи память» уже входит в список локальных команд и вызывается в `scheduleDemoReply()` до Gemma. Фраза пользователя «по кодовому слову покажи память» содержит точное подвыражение «покажи память» и должна обрабатываться локально. Предыдущее предположение о проблеме в распознавании префикса было неверным; необходимо проверить новую версию APK и реальный путь выполнения.
5. Добавлен узкий метод `LocalMemoryStore.captureConversationalFacts()`: сохраняет только явные конструкции «меня зовут …», «мою собаку зовут …», «моя собака по кличке …», «моего пса зовут …» / «пса зовут …». Обновляет категории user_name/pet в локальном зашифрованном файле. Не анализирует произвольные личные сведения и не пишет содержимое фактов в Logcat.
6. Вызов автозаписи добавлен в `scheduleDemoReply()` после получения последнего пользовательского сообщения; `submitUserText()` и `persistChatMessages()` не менялись.
7. Защищённые зоны повторно сверены: `submitUserText()`, `persistChatMessages()`, Vosk/ASR/STT pipeline, TTS, AndroidManifest.xml/permissions, avatar renderer/assets не переписывались. Модель и LiteRT-LM зависимости не менялись.
8. Кодовый HEAD сборки: `8ef2c75a9d8077dc7d94ed1f8675c0c1540cad75494957a9603d6eb23a7c6237`; draft PR #6; main HEAD остаётся `a836f530c3d53f3d7f8b234e2689158b84d1b14a0cb6a7c7c47329f04a799ce8`.
9. CI #260 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48805611458. Checkout, Kotlin compile, assembleDebug и artifact upload успешны. Artifact `16534956089`, ZIP 89,886,870 bytes, expires 2026-12-18T14:45:20Z; SHA-256 digest `b86874894ad67eb79b7a29d826a1f90113ea25c4b90e377c2c025ba2a050a86a`.
10. Ограничения результата: CI не проверяет запуск браузера из overlay, фактическое сохранение/чтение памяти, поиск и keyboard IME на Huawei. Пользовательскую ручную приёмку не заявлять. Для IME и поиска нет доказанного полного исправления; нужна единая проверка кандидата.


## 2026-12-12 — плавное изменение overlay при анимации клавиатуры

1. Пользователь уточнил первый приоритет: исправить плавающую панель Ivan AI, у которой при открытии клавиатуры нижние кнопки частично скрываются и интерфейс дёргается. Требуемый результат: панель плавно подстраивается по высоте, нижняя строка с вводом и кнопками остаётся целиком видимой; после закрытия клавиатуры исходная геометрия восстанавливается.
2. Перед изменением проверены актуальные main, PR #6 и все пять обязательных журналов. main HEAD: a836f530c3d53f3d7f8b234e2689158b84d1b14a0cb6a7c7c47329f04a799ce8; PR #6 остаётся open/draft; рабочая ветка fix/huawei-test-stability-ui-voice.
3. В текущем OverlayController.kt установлено: WindowInsetsAnimation.Callback.onProgress() только сохранял insets, а геометрия окна применялась после onEnd(). Это объясняет резкий скачок после завершения анимации клавиатуры. Дополнительно root padding резервировал navigation bar независимо от видимости IME, что могло создавать лишний нижний отступ.
4. Пользователь дал согласие последовательно заняться интерфейсом; область текущей правки ограничена IME/window handling в OverlayController.kt.
5. В onProgress() добавлен вызов существующего scheduleImeInsets(insets): каждое обновление анимации проходит через уже имеющийся coalesced View.post, а WindowManager не изменяется непосредственно внутри Insets callback. При видимой IME нижний padding больше не резервирует navigation-bar inset повторно.
6. Кодовый commit: 67e80e84aa3a6a67e694e9533f0130bf253aa81ea47a693bb79cc926d12a19fa. GitHub read-back подтверждает оба изменения. main не изменён; PR #6 остаётся draft. Защищённые зоны чата, истории, голоса, TTS, Manifest/permissions и avatar renderer/assets не переписывались.
7. CI #261: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48810739445 — запущен для текущего HEAD, на момент записи ещё выполняется. CI #260 и его APK относятся к предыдущему коду и не являются кандидатом с этой IME-правкой.
8. Huawei runtime ещё не проверен. Не объявлять дефект исправленным до установки APK из успешного CI #261 и ручной проверки открытия/закрытия клавиатуры, полной видимости нижних кнопок и отсутствия рывков.


## 2026-12-12 — результат CI для IME animation fix

- CI #261 завершился SUCCESS для кодового HEAD `67e80e84aa3a6a67e694e9533f0130bf253aa81ea47a693bb79cc926d12a19fa`: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48810739445.
- Artifact `ivan-ai-android-debug`, ID `16536951305`, ZIP 89,886,891 bytes; expiry `2026-12-18T15:12:30Z`; SHA-256 digest `b349285d95330ba896c25ac37f3a2185b008b8a1d890d12b1a219ec11eeb9081`.
- Подтверждена сборка и загрузка APK; визуальная проверка на Huawei Nova 12s ещё не выполнена. Дефект нельзя считать закрытым до ручной приёмки.


## 2026-12-12 — ручная проверка IME fix #261: без изменений; ошибка в геометрии обнаружена

1. Пользователь установил/проверил APK из CI #261 и сообщил: «Ничего не изменилось, всё то же самое». Нижние кнопки по-прежнему частично скрыты клавиатурой, панель дёргается. Результат ручной проверки отрицательный; IME-дефект остаётся открытым.
2. Пользователь справедливо потребовал объяснить, что именно менялось, и записать всю работу в журналы. Дана точная расшифровка: в кодовом commit `67e80e84` изменён только `OverlayController.kt`, две области: (а) в `WindowInsetsAnimation.Callback.onProgress()` добавлен вызов `scheduleImeInsets(insets)`; (б) нижний root padding при видимой IME перестал включать `systemBars.bottom`. Никакие файлы модели, чата, истории, голоса, микрофона, TTS, Manifest/permissions или аватара этим commit не менялись.
3. Повторный анализ текущего кода выявил ошибку предыдущего технического объяснения и реализации: `targetY = minOf(panelY, (imeTopOnScreen - minimumPanelHeight - margin).coerceAtLeast(0))`, где `panelY = 0`. Второй аргумент после `coerceAtLeast(0)` неотрицателен, следовательно `minOf(0, nonNegative)` всегда равен 0. Панель не может подняться вверх при этой формуле. Ранее пользователю было ошибочно обещано, что изменение реализует подъём панели.
4. CI #261 SUCCESS подтверждает только checkout/compile/assemble/upload. Он не подтверждает доставку IME animation/insets в overlay window на Huawei и не подтверждает визуальную работу. Успешная сборка не равна исправлению.
5. Никаких новых кодовых изменений после пользовательской отрицательной проверки не внесено. PR #6 остаётся open/draft; main не изменён.
6. Следующая работа должна начаться с диагностики: фактически получаемые WindowInsets (IME visibility/bottom), координаты окна, размеры panel view, вызовы onApplyWindowInsets/onProgress/onEnd, LayoutParams до/после и положение input row относительно IME. Отдельно проверить, поступают ли IME callbacks вообще в TYPE_APPLICATION_OVERLAY на данном Huawei/EMUI. Не подбирать отступы вслепую и не повторять текущий подход.
7. Статус: IME-дефект НЕ исправлен. Пользовательская проверка APK #261 — FAIL / no visible change.


## 2026-12-12 — новая узкая правка обработки клавиатуры (кандидат, Huawei runtime pending)

- Владелец разрешил исправлять только поведение клавиатуры и строго запретил затрагивать остальные функции.
- Повторно изучен полный `OverlayController.kt`, XML разметка панели и настройки окна. Подтверждено, что на API 30+ overlay принудительно получал `SOFT_INPUT_ADJUST_NOTHING`; официальное описание Android прямо указывает, что этот режим не изменяет размер окна при показе IME. Для текущего focusable `TYPE_APPLICATION_OVERLAY` это отключало платформенный resize fallback.
- В том же участке включён `SOFT_INPUT_ADJUST_RESIZE` на всех поддерживаемых API; существующая обработка WindowInsets/animation сохранена как дополнительный путь для плавной подстройки там, где устройство передаёт IME insets.
- Устранена зависимость вычисления высоты от изменяемого `view.height` и экранной координаты, снятой после начала IME. Новая высота считается от исходного `panelHeight` из LayoutParams: `panelHeight - imeBottom - margin`; верх панели остаётся закреплённым. Это исключает накопление ошибки при повторных resize/inset событиях.
- Изменён только `app/src/main/java/com/ivan/ai/ui/OverlayController.kt`; кодовый commit `bef16e30fb88a4c8e5a633c7afe05165e717a349cb86beff1673bda0976253f7`. Следующий commit `bb8f632cf0da02175303cb1799521f39984003725fd42d902073dafe76fc3de9` уточнил только комментарий в том же файле.
- Не менялись Manifest/permissions, `submitUserText()`, `persistChatMessages()`, чат/история, Gemma/LiteRT-LM, Vosk/STT, TTS, память, поиск, ссылки, аватар или ресурсы разметки.
- Документация и PR #6 обновляются отдельно. На момент этой записи GitHub Actions ещё не вернул run для нового HEAD; нельзя заявлять сборку SUCCESS. Ручная проверка Huawei Nova 12s не выполнена.
- Приёмка после CI: несколько циклов открытия/закрытия клавиатуры; нижняя строка целиком видна (EditText, микрофон, СТОП при активном ответе, отправка); нет перекрытия и скачков; после закрытия восстанавливается исходная высота. Если результат неуспешен, сохранить дефект открытым и диагностировать реальные callbacks/размеры, не менять соседние функции.


## 2026-12-12 — CI после клавиатурной правки

- CI #270 для кодового commit `bef16e30fb88a4c8e5a633c7afe05165e717a349cb86beff1673bda0976253f7` завершился SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48894455755. APK artifact `16579083575`, ZIP 89,886,114 bytes, SHA-256 `2db24ca2b061d370bd28f2901634352b0ced95a22ed1f2128b44190e1becfea4`, expiry 2026-12-18T23:04:02Z.
- CI #271 завершился SUCCESS после комментарийного commit в том же `OverlayController.kt`; artifact `16579218408`. Функциональный код совпадает с #270.
- CI #272 для последнего HEAD `c7cda3e2811d9e3419717bb6e6540ac519de08529ba34f10e3b9efebb474d26e` на момент записи ещё выполняется. В нём тот же исходный код клавиатуры и только документационные изменения поверх #271.
- Три workflow были запущены тремя последовательными коммитами (код, комментарий, журналы). Это лишние параллельные сборки; дальнейшие изменения кода и журналов следует объединять в один пакет, а docs-only коммиты помечать `[skip ci]`, когда workflow это допускает.
- CI #270 подтверждает compile/assemble/upload. Он не подтверждает поведение клавиатуры на Huawei Nova 12s. Ручная приёмка остаётся обязательной; дефект не закрывать.


## 2026-12-12 — завершение CI для клавиатурного кандидата

- CI #272 завершился SUCCESS для HEAD `c7cda3e2811d9e3419717bb6e6540ac519de08529ba34f10e3b9efebb474d26e`: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48894558424.
- Artifact `16578193961` (`ivan-ai-android-debug`), ZIP 89,886,105 bytes; SHA-256 `9e629833ad6f8682d811a8c92cacd9b54cab05aebf4f6a6d29b8f740ea690c0e`; expiry `2026-12-18T23:04:35Z`.
- #270, #271 и #272 завершились SUCCESS. #270 собран на кодовом commit с функциональной правкой; #271 содержит только комментарийное уточнение; #272 — тот же продуктовый код плюс документационные записи. Для проверки владельцем использовать artifact #272 как сборку последнего проверенного HEAD.
- Сборка/загрузка успешны. Физическая проверка на Huawei Nova 12s не выполнена; клавиатурный дефект остаётся открытым до ручной приёмки.
- Последовательные коммиты вызвали три параллельных CI. Зафиксировано правило: согласованные правки кода и журналов пакетировать; docs-only commit помечать `[skip ci]`, если workflow поддерживает пропуск.


## 2026-12-12 — ручной результат APK #272 и устранение конкурирующего IME resize

- Пользователь проверил APK #272 на Huawei Nova 12s: нижняя строка (поле ввода, микрофон, отправка) теперь полностью видна; мерцание возникает только при открытой Яндекс-клавиатуре, после закрытия панели стабильна.
- В актуальном `OverlayController.kt` подтверждены два параллельных механизма: `SOFT_INPUT_ADJUST_RESIZE` и ручная смена `LayoutParams.height` через coalesced callbacks `WindowInsetsAnimation.onProgress` / `OnApplyWindowInsetsListener`. Системный resize и ручной per-frame resize могут конкурировать и повторно раскладывать окно; это вероятный источник мерцания.
- Владелец разрешил аккуратную коррекцию только клавиатурной логики; ограничения Google и защищённые зоны проекта сохраняются.
- Подготовлена узкая правка только `OverlayController.kt`: системный `SOFT_INPUT_ADJUST_RESIZE` остаётся единственным механизмом изменения геометрии окна; удаляются ручные изменения `WindowManager.LayoutParams`, coalescing/post path и `WindowInsetsAnimation.Callback`; сохраняется `OnApplyWindowInsetsListener` только для безопасного system-bar padding. Клавиатурный listener не вызывает `updateViewLayout()`.
- Не изменяются Manifest/permissions, `submitUserText()`, `persistChatMessages()`, Vosk/STT, TTS, история, Gemma/LiteRT-LM, память, поиск, ссылки, аватар и XML-разметка.
- Статус после коммита: CI ожидается; runtime-проверка новой сборки на Huawei обязательна. Не объявлять устранение мерцания подтверждённым до ручного теста.


## 2026-12-12 — ручной результат APK #273 и новая коррекция IME

- Пользователь проверил APK #273: мерцание исчезло, но поле ввода, микрофон, отправка и часть чата снова скрыты под Яндекс-клавиатурой. Предыдущий кандидат с одним `SOFT_INPUT_ADJUST_RESIZE` не прошёл ручную приёмку.
- Вывод: системный resize не обеспечивает нужную геометрию плавающей панели на Huawei; непрерывный ручной resize на каждом кадре анимации создаёт мерцание.
- Новая правка только в `OverlayController.kt`, code commit `ed984e29bc8af8fc073f42b3784acfd0a4a1fa2934f1b4483388b736706fa31c`: `SOFT_INPUT_ADJUST_NOTHING` исключает конкурирующий системный resize; IME insets кэшируются; во время `onProgress` геометрия не меняется; после `onEnd` выполняется одно coalesced изменение `LayoutParams.height`; при закрытии клавиатуры возвращается исходная высота.
- Insets listener сохраняет system-bar padding и последний IME inset. Другие файлы приложения, Manifest/permissions, защищённые методы, XML и остальные функции не менялись.
- CI #274 выполняется: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48899233328. Huawei runtime не подтверждён; дефект остаётся открытым до ручной приёмки.


## 2026-12-12 — ручной результат APK #273 и коррекция IME, сборка #275

- Пользователь сообщил о FAIL APK #273: мерцание исчезло, но поле ввода, микрофон, отправка и часть чата снова скрывались под Яндекс-клавиатурой.
- Новая правка только в `OverlayController.kt`, HEAD `7ba510994624f25cc382a1c9409baaff39422eee9dda894c0ecaf2952ae91c01`: API 30+ использует `SOFT_INPUT_ADJUST_NOTHING`, IME insets кэшируются, `onProgress` не меняет геометрию, после `onEnd` выполняется одно coalesced изменение высоты окна; при скрытии IME восстанавливается исходная высота. Для API ниже 30 сохранён `SOFT_INPUT_ADJUST_RESIZE`.
- Insets listener сохраняет system-bar padding и последний IME inset. Другие файлы приложения, Manifest/permissions, защищённые методы, XML и остальные функции не менялись.
- CI #275 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48899582326. Artifact `16582385960`, ZIP 89,885,582 bytes, digest `sha256:cbbf548f664c636c52fb681bd62cbab6a7cb07cc294824dc54a720802516d213`.
- APK извлечён и проверен: `app-debug.apk`, 139 MB, SHA-256 `869930b0287effd5c4ffa7e15b34f11d9afa12e46f1de0f34b93be0dc671af69`.
- Сборка не подтверждает поведение на Huawei. Ручной тест APK #275 обязателен; IME-дефект остаётся открытым до подтверждения полной видимости чата/контролов и отсутствия мерцания.


## 2026-12-12 — ручной FAIL APK #275 и узкая коррекция IME/прокрутки

- Пользователь проверил APK #275 на Huawei Nova 12s: нижняя строка ввода и кнопки находятся над Яндекс-клавиатурой, но мерцают; последнее сообщение/часть истории обрезается в области чата. Скриншот из Library подтверждает видимую нижнюю строку и частично скрытый последний bubble; статичный скриншот сам по себе не доказывает мерцание.
- Повторная проверка OverlayController.kt показала, что геометрический resize мог запускаться как из OnApplyWindowInsetsListener, так и после WindowInsetsAnimation.onEnd: ранний callback мог вызвать дополнительное изменение высоты до завершения IME-анимации. Оставлен один путь применения геометрии — после onEnd с последними закэшированными insets; listener только кэширует insets и обновляет system-bar padding.
- При уменьшении окна добавлено сохранение нижней позиции списка: если пользователь был у последнего сообщения, после фактического layout RecyclerView прокручивается к последнему элементу. Если пользователь читал старые сообщения, принудительная прокрутка не выполняется.
- Изменён только app/src/main/java/com/ivan/ai/ui/OverlayController.kt. XML, Manifest/permissions, чатовые методы отправки/сохранения, Vosk/STT, TTS, Gemma, память, поиск, ссылки и аватар не менялись.
- Это кандидат на проверку, не подтверждённое исправление. CI проверяет compile/assemble/upload; ручная проверка на Huawei обязательна: повторные открытия/закрытия Яндекс-клавиатуры, отсутствие мерцания, видимость последнего сообщения и всей нижней строки.


## 2026-12-12 — IME/Яндекс-клавиатура: ручная приёмка APK #276 PASS

- Пользователь подтвердил на Huawei Nova 12s: при открытии Яндекс-клавиатуры поле сообщения, кнопки «МИКРОФОН» и «ОТПРАВИТЬ» остаются на месте над клавиатурой; чат корректно размещён; мерцания и дёргания нет.
- Проверенная сборка: Actions #276 SUCCESS — https://github.com/serjgoo852/ivan-ai-android/actions/runs/48917743458; run ID `48917743458`; artifact ID `16591114222`.
- Кодовый commit APK: `de0f51ea780fddf05cc9665a569165b57d89e3c79ac523ed55d365c791f675b9`. APK `app-debug.apk`, SHA-256 `3262d44617b387540aa5f376fcf2363c2128b4c2fce03755a5ffb6e8ec345c9c`, размер около 139 MB.
- Исправление ограничено `app/src/main/java/com/ivan/ai/ui/OverlayController.kt`: геометрия IME применяется после завершения анимации; Insets listener не запускает ранний resize; RecyclerView сохраняет нижнюю позицию, если пользователь уже был внизу.
- Предыдущий FAIL APK #275 закрыт результатом PASS APK #276. A-089 закрыта после ручной проверки на физическом устройстве. A-088 также считается решённой для целевого сценария Huawei Nova 12s + Яндекс-клавиатура.
- Никакие дополнительные проверки или изменения кода для этой задачи не требуются. Не возвращаться к IME-дефекту без нового воспроизводимого симптома/регрессии.
- PR #6 остаётся открытым draft; base `main`; merge не выполнялся. `main` не изменён (HEAD `a836f530c3d53f3d7f8b234e2689158b84d1b14a0cb6a7c7c47329f04a799ce8`).


## 2026-12-12 — узкое исправление Google/Yandex search

- Пользователь сообщил: запрос погоды в Находке завершился общим сообщением о сбросе локальной модели. Аудит разделил сетевой поиск и генерацию Gemma: `OnlineContextProvider.enrichPrompt()` синхронно выполняет сетевые запросы до `sendMessageAsync()`, а общий текст «Не удалось завершить ответ локальной модели…» формируется только обработчиком исключения `GemmaProvider.userFacingError()`; причинная связь поиска со сбросом без Logcat не доказана.
- В `OnlineContextProvider.kt` поисковые системы Google и Yandex переведены на отдельные provider-specific parsers вместо общего HTML-парсера. Google запрашивается в упрощённом HTML-режиме (`gbv=1`); Yandex — на русскоязычном домене. DuckDuckGo оставлен независимым fallback.
- Google parser принимает органические ссылки с заголовком `h3`; Yandex parser — ссылки с признаками заголовка органического результата. Навигационные ссылки отбрасываются; сохраняются HTTPS/HTTP ссылки на внешние сайты. Поисковые источники выполняются по очереди, provider diagnostics остаются включёнными.
- Таймауты запросов к поиску и страницам уменьшены, чтобы ограничить задержку перед запуском локальной генерации. Manifest, permissions, `GemmaProvider.kt`, `OverlayController.kt`, память, голос, историю и UI не меняли.
- Кодовый commit: `be6c5f7fe72c72cfcfc67c3ecf52868d018f6342a39b92a5ab4c867e677732d1`. Изменён только `app/src/main/java/com/ivan/ai/llm/OnlineContextProvider.kt`.
- Статус сборки на момент записи: ожидается один CI run для кодового commit. Реальная доступность Google/Yandex и разбор выдачи на Huawei Nova 12s не подтверждены до ручной проверки владельцем; CI не доказывает сетевую доступность поисковиков.


## 2026-12-12 — ручной FAIL поиска APK #277 и изоляция ошибок поиска

- Пользователь проверил APK #277 на Huawei Nova 12s: запрос «Какая погода сегодня в Находке?» снова завершился общим сообщением «Не удалось завершить ответ локальной модели. Сеанс модели сброшен; повторите запрос». Предыдущая правка отдельных HTML-парсеров Google/Yandex не решила проблему.
- Новый аудит показал, что исключения при построении онлайн-контекста могли выйти из `OnlineContextProvider.enrichPrompt()` и попасть в общий catch генерации Gemma, из-за чего сетевой сбой/ошибка парсинга отображалась как сброс модели. Это возможный, но пока не доказанный источник конкретного runtime-сбоя; реальная причина будет уточняться по новым диагностическим сообщениям.
- Создана отдельная ветка `fix/search-failure-isolation` от актуальной `fix/huawei-test-stability-ui-voice`; `main` и PR #6 не изменялись.
- В `OnlineContextProvider.kt` поиск теперь изолирован через обработку исключений: ошибка поиска записывается под тегом `IvanAI.Search`, в контекст добавляется честное сообщение о недоступности онлайн-поиска, а локальная генерация должна продолжаться. Добавлен лог `PROMPT_ENRICHED` с флагом онлайн-поиска и длиной контекста.
- Изменён только `app/src/main/java/com/ivan/ai/llm/OnlineContextProvider.kt`; `GemmaProvider.kt`, UI, Manifest/permissions, клавиатура, голос, память и история не менялись.
- Кодовый commit: `cfa978744c6ebc0368ad22d37b86d84a43dc40ca83130eddfdd1598ce8e26c9c`. Ручная проверка APK #277 — FAIL; новая ветка подготовлена для отдельного ручного запуска Actions. Сборка и runtime этой ветки пока не подтверждены.
- Следующий шаг: владелец вручную выбирает ветку `fix/search-failure-isolation` в GitHub Actions и запускает ровно одну новую сборку; затем одна проверка погоды в Находке. Не сливать PR и не менять `main`.
