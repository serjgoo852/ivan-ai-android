# CONVERSATION_LOG — решения и ручные результаты

## 2026-12-10 — текущая сессия

1. Пользователь сообщил, что кнопка звука на Huawei по-прежнему отображается как «ЗВУК V…», несмотря на прошлое расширение до 68dp; кнопка «МИКРОФОН» не работает видимым образом.
2. Попросил не менять VoiceController.kt, OverlayController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml и разрешения. Проведена диагностика чтением исходников.
3. Подтверждено: soundButton имеет click listener и меняет состояние soundEnabled, затем вызывает voiceController.setSpeechEnabled. На первом исправлении ширина была 68dp, но ручной результат пользователя показал, что надпись всё ещё обрезается.
4. Подтверждено: microphoneButton имеет click listener → voiceController.toggleListening(). В VoiceController проверяются RECORD_AUDIO и наличие системного SpeechRecognizer, выбирается on-device или стандартный распознаватель, запускается ru-RU Intent. Кодовые ветки Toast существуют. Причина отсутствия реакции на телефоне не установлена. RHVoice — TTS, не STT.
5. Коммит a72388b: sound button width 68dp. Build #39 SUCCESS.
6. Коммит 1dad822: sound button width 82dp, height 48dp, minHeight 48dp, центрирование, ellipsize none, maxLines 1, singleLine. Build #40 SUCCESS.
7. Пользователь сообщил отдельную проблему: клавиатура Яндекс появляется после фокуса поля ввода, но плавающая панель не сдвигается вверх и нижние элементы перекрываются.
8. Проверка кода показала, что SOFT_INPUT_ADJUST_RESIZE уже задан в LayoutParams; окно имеет TYPE_APPLICATION_OVERLAY, фиксированную высоту и начальное центрирование по экрану. Явной обработки видимости IME/перерасчёта Y нет.
9. Предварительный вывод: для надёжной коррекции, вероятно, нужна точечная логика в OverlayController.kt. Пользователь прямо потребовал сначала запросить разрешение, если это нужно. Разрешение на изменение этого файла для IME пока не получено; код не менялся.
10. Пользователь попросил создать полные журналы Android-проекта для перехода в новый чат. Настоящие файлы фиксируют историю, ключевые commits/builds, ручные проверки, ошибки, запреты и текущую точку остановки.

## Ручные проверки пользователя

### Build #38 / после цветового редизайна
- Цветовая схема и общий вид приняты («выглядит хорошо»).
- «СВЕРНУТЬ» работает.
- «ИНТЕРНЕТ» реагирует, сообщает «интернет оффлайн».
- Звук отображался сжатым и с многоточием.
- Микрофон не давал видимой реакции.

### После #39 и #40
- #39 исправляет ширину до 68dp; #40 — до 82dp, отключает многоточие.
- Подтверждения пользователя о результате установки #40 пока нет.

### Клавиатура Яндекс
- Клавиатура открывается.
- Overlay остаётся на прежнем месте.
- Клавиатура перекрывает часть чата, поле ввода, микрофон и отправку.
- Исправление не выполнено; требуется согласовать изменение OverlayController.

## Согласованные правила работы

- Работать по этапам, не менять несколько подсистем одновременно.
- Перед правкой читать актуальную версию файла из GitHub, не полагаться на старый локальный контекст.
- Минимальный diff; после записи перечитать файл из GitHub.
- Не менять защищённые файлы/методы без прямого разрешения.
- Не добавлять тестовые шаги и не просить скриншоты без необходимости; пользователь просит фактические результаты и короткие отчёты.
- После каждого кода-коммита дождаться GitHub Actions, проверить заключение run и наличие APK artifact.
- Не выдавать CI за проверку на физическом телефоне.
- В конце каждой сессии обновлять журналы и верхний быстрый блок PROJECT_NOTEBOOK.


## Продолжение 2026-12-10 — разрешение и IME-правка

11. Владимир прямо разрешил исправить перекрытие панели клавиатурой; область разрешения — только IME/window handling в `OverlayController.kt`.
12. Перед изменением повторно прочитаны текущие файлы GitHub. Подтверждено, что `SOFT_INPUT_ADJUST_RESIZE` уже задан, но фиксированное окно overlay не поднимается на Huawei.
13. Commit [aed3c09](https://github.com/serjgoo852/ivan-ai-android/commit/aed3c099ef16e1e9a05bce453662b6c730c20d4e9a0f2ef56e6f1fa75eec2e63): добавлен IME WindowInsets listener (API 30+), который при открытой клавиатуре уменьшает высоту и поднимает окно, а при закрытии возвращает исходные параметры.
14. Diff проверен: изменён только `OverlayController.kt`; `submitUserText()`, `persistChatMessages()`, VoiceController, service, Activity, Manifest, разрешения, STT и TTS не затронуты.
15. GitHub Actions #45 завершилась SUCCESS; APK artifact создан и загружен.
16. Ручная проверка на Huawei после #45 ещё не получена. До неё нельзя утверждать, что проблема клавиатуры окончательно решена.


## Продолжение 2026-12-10 — ручной результат #47 и коррекция #48

17. Владимир проверил APK #47 на Huawei Nova 12s: сообщения больше не прячутся под клавиатурой; после отправки «привет» Иван возвращает текстовую и голосовую demo-реплики. Остаточный дефект: вводимый текст/поле ввода, «МИКРОФОН» и «ОТПРАВИТЬ» всё ещё перекрыты клавиатурой.
18. Повторно изучены OverlayController.kt и view_overlay_panel.xml. Нижняя строка в XML уже является последним элементом вертикальной панели, а RecyclerView использует оставшуюся высоту. Разметка не менялась.
19. Обнаружено, что #45 одновременно использовал SOFT_INPUT_ADJUST_RESIZE и ручную коррекцию WindowInsets. Также нижний край панели не был явно привязан к верхней границе IME.
20. Commit [32f3343](https://github.com/serjgoo852/ivan-ai-android/commit/32f3343ea17b727943b960206b5cceb5acdadaf813eef36d1fe4bf2788ed24a4): только OverlayController.kt; API 30+ использует SOFT_INPUT_ADJUST_NOTHING, учитывается максимум нижних IME/navigation insets, высота ограничена доступной областью, нижний край панели позиционируется над клавиатурой; при закрытии IME восстанавливаются исходные координаты/высота.
21. Защищённые файлы и методы не менялись: VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml, submitUserText(), persistChatMessages(), автоотправка речи, TTS.
22. Actions #48 SUCCESS; Build debug APK и Upload debug APK завершились успешно. Artifact ivan-ai-android-debug, 4,676,565 bytes, ID 16368979337, SHA-256 3662df3c6eb79cf2b860e67efbf9da4a33ec40d7f570184c43a607bf619b0449, expires 2026-12-17.
23. Ручная проверка нового APK #48 на Huawei ожидается; до подтверждения не считать видимость строки ввода окончательно исправленной.


## Продолжение 2026-12-10 — ручной результат #49 и исправление #50

24. Владимир сообщил результат ручной проверки сборки #49 на Huawei Nova 12s: при открытии Яндекс-клавиатуры интерфейс судорожно дрожит; поле ввода, «МИКРОФОН» и «ОТПРАВИТЬ» не видны; при закрытии клавиатуры панель возвращается и дрожание прекращается.
25. Уточнено, что #49 — документационная сборка с тем же кодом приложения, что #48; следовательно, проверен IME-код #48.
26. Повторно проверены OverlayController.kt и view_overlay_panel.xml. XML сохраняет вертикальную структуру с последней строкой ввода; менять его не потребовалось.
27. В OverlayController.kt выявлен feedback-loop риск: updateViewLayout() вызывается прямо внутри OnApplyWindowInsetsListener, вызывая новый layout/insets dispatch и повторный расчёт. Также прежняя формула смешивала displayMetrics.heightPixels и оконные insets.
28. Commit [872ea31](https://github.com/serjgoo852/ivan-ai-android/commit/872ea3118fccf4ae59ffa25d874a6038730317f197a007c18f861f7da0e6e0e9): только IME/window handling в OverlayController.kt. Изменение окна перенесено в panelRoot.post; добавлены флаги pending/applied; геометрия меняется один раз при открытии IME, повторные Insets игнорируются; экранные границы берутся из maximumWindowMetrics; при закрытии клавиатуры исходные координаты и высота восстанавливаются однократно.
29. Защищённые файлы и функции не менялись: VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml, permissions, submitUserText(), persistChatMessages(), автоотправка речи и TTS.
30. GitHub Actions #50 SUCCESS; Build debug APK и Upload debug APK прошли. Artifact ivan-ai-android-debug, 4,677,797 bytes, ID 16371038485, SHA-256 6291ef21c080bf66f4184fe9112eb88ff0f767607a3a7719bc05b4441e2e8f9c, expires 2026-12-17.
31. Ручная проверка APK #50 на Huawei ожидается. Не считать проблему решённой до подтверждения пользователя.


## Продолжение 2026-12-10 — ручной результат #50 и исправление после #50

32. Владимир сообщил результат ручной проверки APK #50 на Huawei Nova 12s: дрожание при открытии Яндекс-клавиатуры исчезло; нижняя строка ввода, поле и кнопки «МИКРОФОН»/«ОТПРАВИТЬ» остались скрыты под клавиатурой; при закрытии клавиатуры геометрия восстанавливается.
33. Проверка diff #50 относительно #48 выявила, почему подъём был недостаточным: #50 сохранял imeBottom и statusBarTop из первого callback, ещё до завершения IME-анимации; затем выставлял imeAdjustmentApplied и игнорировал последующие callbacks с окончательной геометрией. Кроме того, в #50 был удалён max(IME bottom, navigationBars bottom), который использовался в #48.
34. Подготовлено исправление в ветке fix/ime-animation-stable, commit [78390ca](https://github.com/serjgoo852/ivan-ai-android/commit/78390ca40b1dbb5afd6b08ec26e234e6ef6efe7b99c328d20a0cba696e1b3ac5).
35. Вместо расчёта по первому промежуточному Insets используется WindowInsetsAnimation.Callback.onEnd; внутри отложенного View.post читаются актуальные финальные rootWindowInsets. Нижний inset = max(IME, navigation bars). Панель поднимается/уменьшается один раз после окончания show-анимации; после hide-анимации однократно возвращаются panelY и panelHeight.
36. Изменён только OverlayController.kt. view_overlay_panel.xml проверен, но не изменён. VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml/permissions, submitUserText(), persistChatMessages(), TTS и автоотправка речи не менялись.
37. GitHub read-back и diff проверены. Кодовый commit находится в ветке fix/ime-animation-stable; PR/merge в main и новая Actions-сборка ещё ожидаются. Не считать задачу завершённой до зелёной сборки и ручного теста нового APK на Huawei.


## Продолжение 2026-12-10 — результат Actions #52 и исправление callback

38. После объединения PR #1 в main создан commit [61ab10f](https://github.com/serjgoo852/ivan-ai-android/commit/61ab10f335ecf1a33da50d13526e3e25debae638294ce6d284a21a141b03d8ed).
39. GitHub Actions #52 завершилась FAILURE на Kotlin compile: анонимный WindowInsetsAnimation.Callback не реализовал обязательный abstract метод onProgress. Точный лог: OverlayController.kt:256, “Class '<anonymous>' is not abstract and does not implement abstract base class member 'onProgress'.”
40. Ошибка исправляется в ветке fix/ime-animation-callback-contract, commit [ad60574](https://github.com/serjgoo852/ivan-ai-android/commit/ad60574dda91511368f4ed80b82d5470c52a827a7d3a62f874581940ff5fa23c): добавлен onProgress, который возвращает входящие insets без изменений. Это обязательный passthrough callback; IME-геометрия не меняется.
41. Область изменений остаётся только OverlayController.kt и проектные журналы; VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml/permissions, submitUserText(), persistChatMessages(), TTS и автоотправка речи не затронуты.
42. Новый PR и Actions #53 ещё ожидаются. Не считать исправление собранным до Build SUCCESS и загрузки APK artifact.


## Продолжение 2026-12-10 — успешная Actions #54

43. PR #2 объединён в main; итоговый commit [da9f477](https://github.com/serjgoo852/ivan-ai-android/commit/da9f477ba272352915245ba74dedbde8d8c621e0c47e1486f0f3a13d2dbc6f2d).
44. Actions #54 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48486377365. Kotlin compile, Build debug APK и Upload debug APK завершились успешно.
45. Artifact ivan-ai-android-debug: 4,677,690 bytes; ID 16373052575; SHA-256 f1637894e97049e0a594f6258a71f711dcaf200fc1aa874f47d863b931ad259c; expires 2026-12-17.
46. Read-back main подтверждён: OverlayController.kt содержит onProgress passthrough и onEnd с чтением финальных rootWindowInsets; изменённая область приложения только IME/window handling. Защищённые файлы/функции не менялись.
47. Следующий шаг — ручная установка и проверка APK #54 на Huawei Nova 12s. До пользовательского подтверждения не считать видимость строки ввода исправленной.


## Продолжение 2026-12-10 — результат проверки APK #54 и координатная коррекция

48. Владимир сообщил результат ручной проверки APK #54: дрожания нет; «ЗВУК ВКЛ», шапка и верхние сообщения отображаются, но клавиатура перекрывает продолжение чата, поле ввода, «МИКРОФОН» и «ОТПРАВИТЬ».
49. Разметка view_overlay_panel.xml проверена: вертикальный LinearLayout; RecyclerView занимает остаток через weight=1; input row — последний элемент. Разметка не является причиной.
50. В OverlayController.kt обнаружено смешение координат: imeBottom берётся из WindowInsets текущего overlay-window, а вычитался из displayBounds.bottom (координата полного дисплея). Это даёт неверную позицию верхнего края IME для плавающего окна и объясняет, почему #54 не уменьшил окно.
51. В ветке fix/ime-window-local-coordinates подготовлен commit [f7ceb90](https://github.com/serjgoo852/ivan-ai-android/commit/f7ceb90874afc1179ebf38957993615787f3f7e5c07afe20f2794430c8b4e97b). Новая формула: screenY(view) + view.height - imeBottom.
52. После окончания именно IME-анимации и через View.post новая геометрия вычисляется однократно: верх панели сохраняется, окно уменьшается до границы клавиатуры; при необходимости панель сдвигается вверх для сохранения минимальной высоты 160dp. RecyclerView сжимается; нижняя строка остаётся внизу панели. После закрытия клавиатуры восстанавливаются исходные Y/height.
53. В приложении изменён только OverlayController.kt. XML и все защищённые файлы/методы не менялись. PR/Actions и ручной тест нового APK ещё ожидаются.


## Продолжение 2026-12-10 — PR #4 merged, Actions #58 SUCCESS

54. PR #4 объединён в main; итоговый commit [f77dde6](https://github.com/serjgoo852/ivan-ai-android/commit/f77dde61b4dfa5c25b8d553b74ecee664a5498f9d8db9b85c8d1a66840788e8a).
55. Actions #58 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48489244918. Build debug APK и Upload debug APK успешны.
56. Artifact ivan-ai-android-debug: 4,677,697 bytes; ID 16373382373; SHA-256 29f57705f974c942701f956f9e080ace03c5dd21ddc69892365eba8acba8ad32; expires 2026-12-17.
57. Исправление использует координаты самого overlay-window для вычисления IME top; окно сокращается, RecyclerView получает меньшую высоту, строка ввода остаётся над клавиатурой. Верх панели сохраняется, при нехватке минимальной высоты окно сдвигается вверх. После закрытия клавиатуры исходная геометрия восстанавливается.
58. В приложении изменён только OverlayController.kt; view_overlay_panel.xml и все защищённые файлы/методы не изменялись. Ручная проверка APK #58 на Huawei ещё ожидается.


## 2026-12-10 — проверка кнопки «МИКРОФОН» без GMS

59. Пользователь поставил задачу проверить кнопку «МИКРОФОН» на Huawei Nova 12s без изменения защищённых файлов/функций и обновить документацию.
60. GitHub main прочитан: microphoneButton в `OverlayController.showPanel()` имеет click listener → `VoiceController.toggleListening()`; привязка существует.
61. `VoiceController` использует Android `SpeechRecognizer`, проверяет `RECORD_AUDIO` и `SpeechRecognizer.isRecognitionAvailable()`; API 31 использует on-device только при `isOnDeviceRecognitionAvailable()`, иначе обычный системный recognizer. Запрос языка — ru-RU; `EXTRA_PREFER_OFFLINE=true` не гарантирует офлайн-распознавание.
62. Ошибки должны отображаться Toast; при старте вызывается avatar LISTENING. У самой кнопки нет отдельного индикатора. MainActivity запрашивает RECORD_AUDIO при запуске overlay, но при отказе всё равно запускает сервис; повторного запроса из VoiceController нет.
63. Микрофон Яндекс-клавиатуры может использовать собственный STT и не подтверждает доступность системного SpeechRecognizer. RHVoice — TTS, не STT.
64. Статический анализ не доказывает точную причину на устройстве: вероятная зона — отсутствующий/неработающий системный recognizer backend на прошивке без GMS и/или незаметная обратная связь. Runtime-логи отсутствуют.
65. Безопасные варианты без изменения кода: проверить разрешение Ivan AI на микрофон; установить/включить совместимый системный русский STT service, если он доступен; временно использовать диктовку Яндекс-клавиатуры.
66. VoiceController.kt остаётся защищённым. Любая его правка требует отдельного прямого разрешения Владимира. В рамках задачи код приложения и разрешения не менялись.


## 2026-12-10 — ручная проверка APK #67 и повторная оценка

67. Пользователь сообщил результат установки APK #67 на Huawei Nova 12s: визуально ничего не изменилось; положение overlay при открытой клавиатуре и нижний зазор остались прежними. Кнопка «МИКРОФОН» по-прежнему не работает; диктовка доступна только через микрофон Яндекс-клавиатуры.
68. Проверен Actions #67: SUCCESS; run 48491718145, job Assemble Android debug APK — success. Artifact ivan-ai-android-debug ID 16375167572, 4,677,689 bytes, SHA-256 03ea57458b731acc1e3c8175a283a143b606704a029654986830fa046f969bca, expires 2026-12-17.
69. Head commit сборки — 072eb10a7601c4aefcaad685b582992880a7941ddc712330264779990b66ebc1. Его diff меняет только docs/ERROR_PREVENTION_REGISTER.md; код приложения не менялся. В #67 попал ранее существовавший код f77dde6.
70. Повторно прочитан OverlayController.kt: IME callback ждёт onEnd, проверяет rootWindowInsets.isVisible(ime), рассчитывает imeTop через screenY + view.height - imeBottom, оставляет PANEL_MARGIN_DP=8dp. Фактический ручной тест показывает, что на устройстве эта реализация не меняет положение/высоту ожидаемым образом. Точный runtime-этап сбоя без инструментирования не установлен.
71. 8dp — намеренный небольшой отступ, заданный в коде; это не объясняет сохранение всей прежней геометрии и не является решением жалобы пользователя на щель.
72. Повторно подтверждено: microphoneButton вызывает VoiceController.toggleListening(); Android SpeechRecognizer с проверками RECORD_AUDIO и isRecognitionAvailable; API 31 on-device при доступности, иначе стандартный системный recognizer; ru-RU, EXTRA_PREFER_OFFLINE. На Huawei фактически не работает. Точный error callback неизвестен; системный STT backend/ru-RU без GMS — вероятная, но не подтверждённая причина. Яндекс-клавиатура использует отдельный путь; RHVoice — TTS.
73. Защищённые файлы и функции не менялись. Следующие изменения STT и IME требуют отдельных прямых разрешений пользователя.

## 2026-12-10 — разрешение и правка IME

Пользователь прямо разрешил диагностику и точечную правку IME/window handling только в `OverlayController.kt`. Требования: проверить callback/insets/видимость/высоту/системные отступы/8dp margin/обновление геометрии/восстановление; не менять голосовой контур, сервис, manifest, отправку/сохранение чата, TTS и автоотправку.

Проверка main показала: предыдущий обработчик выполнял коррекцию только в `onEnd`, читал `rootWindowInsets` и не имел fallback через `OnApplyWindowInsetsListener`. Если callback не доставлялся или root insets были устаревшими, геометрия оставалась прежней. Это установленная уязвимость текущего кода; конкретный runtime-шаг отказа на Huawei без логов устройства не подтверждён.

В `OverlayController.kt` добавлены общий идемпотентный расчёт, fallback listener, кэш финальных insets, стабильная исходная экранная координата нижней границы окна и восстановление исходной геометрии после скрытия IME. `updateViewLayout` вызывается только при изменении y/height. Защищённые компоненты не менялись. CI и ручная проверка Huawei учитываются раздельно.

Сборка Actions #73 для коммита `22ce01a963582d7dd815b79b313d2e25863505a9c69b1838feedc384d89cfce0` завершилась `SUCCESS`: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48494448011. APK artifact `ivan-ai-android-debug`, ID `16376890966`, размер 4 678 272 байта, SHA-256 `7f83742f7d91ae169846a3a027adf3993611010fe8395601d686ca53420b96ca`, истекает 2026-12-17. Проверка на Huawei ещё не выполнена; результат CI не считается подтверждением runtime.

## 2026-12-10 — отдельная диагностика STT без GMS

Пользователь разрешил диагностику `VoiceController.kt`, но не просил менять код. На main проверены VoiceController, привязка кнопки в OverlayController, MainActivity и Manifest.

Подтверждено: click listener существует; проверяется RECORD_AUDIO и `SpeechRecognizer.isRecognitionAvailable()`; на API 31 on-device recognizer используется только при положительном `isOnDeviceRecognitionAvailable()`, иначе выбирается стандартный системный provider. Запрашивается ru-RU; `EXTRA_PREFER_OFFLINE` не гарантирует локальную модель. Manifest содержит RECORD_AUDIO и query RecognitionService. MainActivity запрашивает permission при запуске overlay, но при отказе всё равно запускает service; VoiceController повторно permission не запрашивает.

Ошибки синхронного запуска и RecognitionListener должны давать Toast; аватар переключается в LISTENING до `startListening()`. У кнопки нет отдельного состояния/индикатора; нет watchdog timeout, поэтому при отсутствии terminal callback recognizer может остаться ненулевым, а следующее нажатие только вызовет stopListening. Точную runtime-причину на Huawei без GMS установить по исходнику нельзя. Яндекс-клавиатура может иметь отдельный STT backend; RHVoice — TTS.

В этой задаче приложение не менялось. Защищённые механизмы permission, service, TTS, submitUserText, persistChatMessages и автоотправки не затрагивались. Для следующего кодового этапа нужны отдельные прямые указания на конкретные изменения.


## 2026-12-10 — STT error feedback и watchdog

1. Пользователь разрешил точечную правку VoiceController.kt: понятные ошибки RecognitionListener/старта STT и сброс зависшей сессии. Остальные перечисленные компоненты и механизмы запрещено менять.
2. onError теперь показывает причину, числовой код и сведения о режиме распознавания/обнаруженной RecognitionService. Ошибки запуска/остановки показывают тип исключения и доступный текст.
3. Для каждой сессии отдельный RecognitionListener с session ID; callback старой сессии игнорируются.
4. Watchdog: 15 секунд на запуск, 90 секунд на сессию, 15 секунд ожидания результата после конца речи/stop. Timeout уничтожает recognizer и вызывает onListeningChanged(false).
5. Intent ru-RU и прежний callback onRecognized сохранены; чат, история, TTS и автоотправка не менялись.
6. Все шесть файлов обновлены одним отдельным коммитом в main; read-back и Actions проверяются отдельно.
7. Нужен ручной тест Huawei: ошибка/provider должны быть видны, timeout должен вернуть аватар в обычное состояние, повторное нажатие должно запускать новую сессию. CI не подтверждает доступность ru-RU backend.


## 2026-12-10 — результат Actions для STT feedback/watchdog

- Коммит `f078b21fbc5c0d783a4545fa0750f5f3f2eaa698ae91b10a1776a73273cc5678` собран GitHub Actions #78 со статусом SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48498716747.
- APK artifact `ivan-ai-android-debug`, ID `16379116637`, SHA-256 `7ba15d11c14a0be1746941d7f5c28977625a524bb8799c1af241e6447e7a15a8`, истекает 2026-12-17.
- Это подтверждает сборку, но не ручную работу STT на Huawei. Установка и проверка пользователем ещё впереди.


## 2026-12-10 — уточнение двух симптомов STT на Huawei

1. Владимир уточнил: ранее при нажатии «МИКРОФОН» кольцо вокруг аватара загоралось, но речь не распознавалась, текст не появлялся, выключить индикатор кнопкой не удавалось; теперь кольцо не загорается.
2. В актуальном VoiceController.kt до этой правки индикатор включался до вызова startListening(). Это могло показывать «прослушивание» до подтверждения готовности backend; при отсутствии terminal callback состояние держалось до watchdog.
3. Первый tap при ненулевом recognizer вызывал stopListening(), но индикатор не выключался сразу, а ожидал callback/тайм-аут. Отсутствие кольца в текущем наблюдении может соответствовать раннему отказу permission/availability либо быстрому onError; точная runtime-причина не установлена.
4. Изменено: индикатор включается только в onReadyForSpeech(); первый tap при активной сессии отправляет stop и сразу гасит кольцо; второй tap, если stop не завершился, сбрасывает старую сессию и начинает новую. Session ID блокирует поздние callback.
5. Сохранены существующие сообщения ошибок, тайм-ауты, ru-RU Intent и callback onRecognized.
6. Изменён только VoiceController.kt из исходников приложения. Защищённые контроллеры, Manifest/permissions, TTS, отправка/сохранение чата и автоотправка не менялись.
7. Ручная проверка Huawei после установки новой APK остаётся обязательной; CI не доказывает наличие работающего STT backend.


## 2026-12-10 — разрешение и реализация подсветки кнопки микрофона

21. Владимир подтвердил логику обычного тапа и дал отдельное узкое разрешение на изменение только визуальной реакции кнопки микрофона в `OverlayController.kt`.
22. Перед изменением повторно прочитаны актуальные `OverlayController.kt`, `view_overlay_panel.xml` и `bg_button_teal.xml` из `main`. Подтверждено: кнопка создаётся в `showPanel()`, обработчик вызывает `voiceController.toggleListening()`, callback `onListeningChanged` ранее обновлял только аватар.
23. Commit `0b5d165d6983a9d077d07d0ffdd0863a8fb1aaf6f30936e4dcc7388bcd82d004`: добавлено визуальное состояние только `microphoneButton`; исходный фон сохраняется, при активном STT добавляются контрастная полупрозрачная подсветка и белая рамка 3dp, при false восстанавливается исходный drawable. Текущее состояние применяется после повторного открытия панели.
24. Другие методы и подсистемы не менялись; ручная проверка Huawei ожидается отдельно от CI.


## 2026-12-10 — сводка перед обновлением чата

1. Сверен `main`: HEAD перед этим документационным обновлением — `cfaf5dc75fd42cfd1e9dbf2eb21f569938995ec9429e90eac6c6555d578ba0bd`; последний кодовый commit — `0b5d165`.
2. IME/геометрия `OverlayController.kt`: `22ce01a`, Actions #73 SUCCESS, artifact `16376890966`.
3. STT/тайм-ауты/сброс `VoiceController.kt`: `f078b21`; фиксация результата в документации `a6cb99e`; Actions #78 SUCCESS, artifact `16379116637`.
4. Визуальная подсветка кнопки «МИКРОФОН»: `OverlayController.kt`, `0b5d165`, Actions #89 SUCCESS, artifact `16383860635`.
5. Документационные Actions #94 (`3f472ab`) и #96 (`cfaf5dc`) проверены повторно: обе SUCCESS; код приложения ими не изменялся.
6. Живая проверка на Huawei Nova 12s ещё нужна: геометрия панели с Яндекс-клавиатурой, работа STT/ошибок/тайм-аутов/повторного запуска и подсветка кнопки. CI не равен runtime-проверке.
7. Отдельная очередь: озвучка без RHVoice; новый 2D-аватар и иконка приложения. Выполнять отдельными согласованными шагами.
8. Не менять `submitUserText()`, `persistChatMessages()`, TTS, автоотправку речи, `AndroidManifest.xml`/permissions и остальные контроллеры без отдельного разрешения.


## 2026-12-10 — согласовано и выполнено исправление микрофона

1. Пользователь передал прямое ТЗ на точечное исправление кнопки микрофона, подсветки и индикации Ивана. Разрешены VoiceController.kt и только визуальная часть микрофона/аватара в OverlayController.kt.
2. Защищённые функции/файлы остаются закрытыми: submitUserText(), persistChatMessages(), TTS/маршрут озвучки, автоотправка STT, AndroidManifest.xml/permissions, MainActivity, OverlayForegroundService и прочие контроллеры.
3. В VoiceController добавлены состояния STARTING/LISTENING/STOPPING/IDLE, лог входа MIC_TAP до проверок, фиксация этапов с sessionId, provider/mode details, error code и watchdog diagnostics.
4. В OverlayController STARTING даёт мгновенную янтарную подсветку и THINKING у аватара; LISTENING включается после onReadyForSpeech(); остановка/ошибка/timeout возвращают IDLE и исходный фон.
5. Сохранены ru-RU, EXTRA_PREFER_OFFLINE=true и текущая стратегия выбора распознавателя; не менять их без данных реального Huawei runtime.
6. Commit d4a237b77b015a1148f84737bf233ad7648a4d6b5a5f76a535e1b78462f8ceaf; Actions #103 SUCCESS; APK artifact 16388030650.
7. Это не подтверждает исправление STT на устройстве. Ручной тест Huawei Nova 12s ожидается.


## 2026-12-10 — ручной Huawei STT timeout и следующий диагностический APK

1. Пользователь сообщил результат ручного теста на Huawei Nova 12s: Toast «STT остановлен по тайм-ауту: служба не подтвердила запуск», sessionId=5; аватар под статусом «Ожидаю», подсветка снята; сессии повторно создаются.
2. Интерпретация: запуск доходит до watchdog ожидания onReadyForSpeech(), но callback не приходит до timeout. Это не устанавливает причину и не доказывает, что виноват offline flag.
3. Проверка исходника: Android 12 выбирает on-device SpeechRecognizer только при isOnDeviceRecognitionAvailable()==true; иначе используется createSpeechRecognizer(). isRecognitionAvailable() не гарантирует готовность службы или наличие ru-RU модели.
4. Сохранены ru-RU и EXTRA_PREFER_OFFLINE=true. Offline extra — предпочтение, не гарантия офлайн backend. resolvedServiceCandidate/recognitionServices — PackageManager candidates, не фактический backend.
5. Toast содержал длинную диагностическую строку, обрезаемую Android UI; полный текст записывался в Logcat IvanAI.STT.
6. Создана точечная правка только VoiceController.kt: compact timeout Toast с sessionId/stage/mode/offline/service candidate; полная диагностика остаётся в Logcat. Commit 33e4cfd3b4c2709228f64b7a593611cf10ee422442881544d33c7df8d14ba8aa.
7. Actions #106 запущен, результат и artifact pending на момент записи. Нужен ручной тест APK после SUCCESS. Защищённые методы, TTS, автоотправка, Manifest/permissions и OverlayController.kt не менялись.


## 2026-12-10 — Huawei #106 Toast обрезан; исправлен порядок полей

1. Пользователь сообщил ручной тест APK #106 на Huawei Nova 12s: Toast «STT timeout #1; stage=waiting_onReadyForSpeech; mode=...» обрезан после начала mode; статус «Ожидаю», подсветка снята.
2. Подтверждён этап startup timeout; mode/service/offline по этому тесту неизвестны.
3. Кодовая проверка: API 31+ выбирает on-device только при isOnDeviceRecognitionAvailable()==true; иначе — createSpeechRecognizer() default system. resolveService(RecognitionService.SERVICE_INTERFACE) — PackageManager candidate, не подтверждённый фактический backend. Для on-device режима candidate может не совпадать с используемым provider.
4. Минимальная правка commit 007b58564243337b304cb441edd8809672c50b01d1b2678ea8930f656e7ed98e: Toast теперь выводит STT#N, mode, service candidate, offline и stage в компактной строке; полная диагностика остаётся в IvanAI.STT. Только VoiceController.kt.
5. Actions #108 завершён SUCCESS


6. Итог Actions #108 для commit 007b585 — SUCCESS; APK artifact `16391386920`. Это подтверждает сборку, не фактическую работу STT на Huawei.


## 2026-12-10 — сверка статуса после документационных Actions #112

1. Повторно проверен `main`: HEAD `3f34fc84f974bd56e6803b1474520ae96023d2d92e1621856f8eb2a748688f63`.
2. Actions #112 — SUCCESS; compare с кодовым commit `007b585` показывает только пять изменённых журналов, исходники приложения не менялись.
3. Actions #108 — SUCCESS; APK artifact `16391386920` доступен до 2026-12-17. Именно его следует установить для следующей проверки STT; #112 — документационная сборка, не новая версия кода.
4. Новый Toast с Huawei ещё не получен. Неизвестны `mode`, `svcCand`, `offline`; предыдущий тест подтвердил только timeout до `onReadyForSpeech()` и корректный сброс UI.
5. Следующий шаг: установить APK #108, нажать микрофон, дождаться результата/timeout и переписать Toast полностью. Код не менять до получения новых runtime-данных.


## 2026-12-10 — Huawei #108 result and offline preference experiment

1. User tested APK #108 at 20:04. Visible Toast: `STT#1 mode=system svcCand=com.google.android.go... offline=...`. This confirms `mode=system` and a Google-prefixed service candidate only; the full service package, offline flag, and current timeout stage are unreadable.
2. Earlier Huawei test confirms watchdog timeout while waiting for `onReadyForSpeech()`; UI reset to idle/«Ожидаю» works.
3. Official Android reference describes `EXTRA_PREFER_OFFLINE=true` as asking for only an offline speech engine, while noting that implementations may ignore it. This supports testing the flag, but does not prove that the candidate is the active backend or that missing GMS is the cause.
4. A minimal controlled experiment was committed in `VoiceController.kt`: `preferOfflineRecognition=false` to permit online or offline engine; system recognizer and ru-RU unchanged. Toast order now places mode/offline/stage before abbreviated service name. Full diagnostics remain in `IvanAI.STT`.
5. Commit `0f6d23ef633aefc46d655c025743427dcee6e40255f7360188ee70091b907849`; Actions #115 running at time of record. No new APK/manual test yet.
6. No protected functions, OverlayController, TTS, STT auto-send, Manifest/permissions, or unrelated controllers changed.


## 2026-12-10 — Actions #115 build result

- Actions #115 SUCCESS; APK artifact `16393490984`, expires 2026-12-17.
- This confirms successful debug APK assembly for commit `0f6d23e`, not successful speech recognition on Huawei.
- Huawei runtime test of the new `EXTRA_PREFER_OFFLINE=false` build remains pending.


## 2026-12-10 — Huawei RecognitionService inventory check

1. Current `VoiceController.kt` already enumerates services through `PackageManager.queryIntentServices(RecognitionService.SERVICE_INTERFACE)` and records package names as `recognitionServices` in the diagnostic provider description.
2. The AndroidManifest already includes the corresponding `<queries>` intent required for speech recognition service visibility for target API 34. No Manifest change was made.
3. User's current Huawei observation: `mode=system`, `offline=0`, `stage=ready`, candidate `googlequicksear...`; onReadyForSpeech does not arrive before watchdog, UI returns to «Ожидаю».
4. The actual list returned by PackageManager on Huawei is not present in the screenshot/short Toast. No evidence currently establishes whether another RecognitionService is installed.
5. No code change is justified before reading the device's `recognitionServices=...` Logcat field. Do not select an arbitrary package or alter Manifest/permissions.
6. Actions #118 SUCCESS for diagnostic commit `a405b4a`; APK artifact `16394421904`. CI confirms build only; manual test of APK #118 pending.


## 2026-12-10 — расширение списка RecognitionService

1. В `queryIntentServices()` найден флаг `MATCH_DEFAULT_ONLY`, который по Android API ограничивает совпадения фильтрами с `CATEGORY_DEFAULT`; диагностический список мог пропускать другие службы.
2. В `VoiceController.kt` изменён только флаг этого запроса на `0`. `resolveService(..., MATCH_DEFAULT_ONLY)` и выбор системной службы не менялись.
3. Кодовый commit `e1c5d47b3baf32f896d2565e4b47235a0ed6ec58aea24589dc6e3b272c351c83`; GitHub read-back выполнен. Compare подтверждает только 1 строку замены в VoiceController.kt.
4. Actions #120 выполняется; результат сборки и APK пока не подтверждены. Huawei test pending.
5. Следующий диагностический факт — строка `recognitionServices=...` из `adb logcat -d -s IvanAI.STT` на Huawei. До её получения не выбирать альтернативный пакет.


## 2026-12-10 — Actions #120 result

- Actions #120 SUCCESS; APK artifact `16394358031`, expires 2026-12-17.
- CI confirms build only. Huawei service inventory and STT runtime remain unverified until the user tests this APK and provides `recognitionServices=...` from Logcat.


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


## 2026-12-11 — подтверждено распределение ролей GPT / Gemini / владелец

1. Пользователь попросил закрепить в проектной документации и для GPT постоянное понимание совместной модели работы.
2. Согласовано: пользователь — владелец проекта, определяет задачи, приоритеты и последовательность, контролирует работу и принимает результат; Gemini — координатор и аналитический напарник; GPT/ChatGPT — технический исполнитель разрешённых изменений, GitHub-операций, проверок и ведения журналов.
3. Ни Gemini, ни GPT не принимают вместо владельца окончательные решения и не выходят за пределы выданного разрешения. Gemini не приписывает себе GitHub-записи, которые выполнял GPT.
4. Раздел ролей внесён в `docs/PROJECT_NOTEBOOK.md`, чтобы GPT видел его при обязательном чтении документов в начале новой сессии.


## 2026-12-11 — согласован и выполнен шаг постоянной диагностики STT

1. Пользователь поручил проверить Actions #135, сохранить полный список RecognitionService в панели/clipboard, не включать автоматический fallback, проверить сборку и read-back, обновить пять журналов.
2. До изменения подтверждён Actions #135 SUCCESS на HEAD `72803ca`.
3. Для вывода диагностики разрешены только `VoiceController.kt` и минимальный UI-участок `OverlayController.kt`. Все перечисленные защищённые методы и компоненты исключены из изменений.
4. Реализована передача полного providerDescription в панель после инвентаризации и при timeout; добавлена кнопка копирования полного диагностического текста.
5. Автоматический выбор альтернативной службы не реализован; фактический Huawei provider остаётся неизвестным.
6. На момент записи итоговый кодовый HEAD `40561a6`; Actions #139 выполняется. Итог CI ожидает завершения. Оба исходника перечитаны из GitHub; compare показывает только два разрешённых файла.
7. Требуется отдельный ручной тест на Huawei после успешной сборки; CI не доказывает runtime-поведение.


## 2026-12-11 — зафиксирована и исправлена ошибка CI

- Первый запуск новой панели диагностики завершился ошибкой компиляции Kotlin в `OverlayController.kt:207`: `'val' cannot be reassigned`.
- Причина: неверное присваивание `isTextSelectable`; исправление — вызов `setTextIsSelectable(true)` в том же разрешённом участке.
- Исправление записано commit `45d165b`. Actions #141 выполняется; сборка пока не подтверждена.
- Ручная проверка Huawei и получение полного списка служб ещё не выполнены.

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


## 2026-12-11 — распоряжение по результату Huawei STT errorCode=9

- Владелец передал полный результат ручного теста APK artifact `16471498006`: Electroscope был явно выбран, но вернул `RecognitionListener.onError(errorCode=9)`. В логах указан selected service `ru.mail.search.electroscope/.defaultassistant.presentation.ElectroscopeRecognitionService`; успешный старт распознавания не подтверждён.
- Владелец разрешил диагностическое изменение только `VoiceController.kt`, перечислив защищённые зоны, которые запрещено трогать.
- Реализовано: флаг `recordAudioGranted` в диагностике; явный `EXTRA_CALLING_PACKAGE`; отдельная ветка `ERROR_INSUFFICIENT_PERMISSIONS` без fallback, различающая отсутствие RECORD_AUDIO у Ivan AI и error 9 от явного Electroscope при выданном приложению разрешении.
- Изменён ровно один исходник. GitHub read-back выполнен; code commit `a2d46801dd8b47d0f7f989b351f8ef4448f7f1723d72f21cbf1e708a7b61e375`.
- Actions #163 / run `48685540612` на момент записи выполнялся. Ручной повторный тест новой сборки ещё не выполнялся и не может быть подменён результатом CI.
- Следующий шаг: дождаться результата Actions #163 и artifact; только после этого владелец выполняет ручную проверку на Huawei и присылает текст диагностики.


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


## 2026-12-11 — замечания владельца по Gemma и итог кода

1. Владелец подтвердил, что Gemma 4 E2B IT запускается в приложении на Huawei, но попросил не устанавливать промежуточные APK по одной правке; сначала собрать цельный блок улучшений.
2. Зафиксированы четыре дефекта: озвучивание Markdown-маркеров; невозможность полностью остановить речь/ответ; отключение звука не сбрасывало речевой цикл; speaking UI мигал; перевод «здравствуйте» путал приветствие с благодарностью/ответом на благодарность.
3. Решено оставить существующие chat/history contracts и Vosk/STT нетронутыми, не менять `submitUserText()` и `persistChatMessages()`.
4. Выполнены commits `860e5cb3755494b74e26474fd5793d5d95e40f8b4ae37b6bbb39714d4f43cf3d` и завершающий `3c5fa3d02be53f54cdeecd9b275e9c41c72570b02cfffd6e1713f21889feefc7`.
5. CI #235 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48753432748. CI #236 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48753726203.
6. В сборку включены Markdown cleanup перед TTS, реальный TTS lifecycle callbacks, «СТОП» для generation+speech, немедленный stop при выключении звука, отмена queued generation, удаление анимированного speaking relayout и уточнение system prompt по смыслу переводов.
7. Исправлен fallback, чтобы аватар возвращался в IDLE, если TTS не смог начать воспроизведение.
8. APK artifact ID `16504489462`, 89,849,750 bytes; expires 2026-12-18. Установка этого artifact и повторная проверка на Huawei ещё не выполнены.
9. Согласованный подход: следующий тест на Huawei — одним консолидированным заходом после завершения разработки; не требовать от владельца промежуточных установок.


## 2026-12-11 — решение по модели и передача на единый Huawei retest

1. Подтверждено: вместо отдельной Google AI Edge Gallery используется прямая интеграция Gemma 4 E2B IT (.litertlm, ~2.58 GB) в Ivan AI через LiteRT-LM. Доступ — отдельный экран «Модель» из главного окна; DownloadManager по Wi-Fi или выбор локального файла; CPU backend; фоновая инициализация; context 2048; output 256; модель не включена в APK.
2. Семейство Qwen окончательно исключено: тесты на температурах около 0.32, 0.7 и 0.8 показывали слабый русский, пропуски букв/слов, ошибки и частые галлюцинации.
3. В первом тесте Gemma на Huawei Nova 12s владелец подтвердил запуск модели в Ivan AI и корректное принятие роли «Иван». Со слов владельца, свободно около 181+ GB из 256 GB.
4. Выявленные дефекты: проговаривание TTS символов Markdown; отсутствие полноценной остановки речи/ответа и беззвучное дочитывание при sound-off; мигание UI; семантически неверный перевод «здравствуйте» как thank you / thanks / you're welcome вместо hello / hi.
5. Исправления вошли в commits `860e5cb3755494b74e26474fd5793d5d95e40f8b4ae37b6bbb39714d4f43cf3d` и `3c5fa3d02be53f54cdeecd9b275e9c41c72570b02cfffd6e1713f21889feefc7`. CI #235 и #236 завершились SUCCESS; последний artifact ID `16504489462`, 89,849,750 bytes, expiry 2026-12-18.
6. Реализованы TTS sanitizer, кнопка «СТОП» для отмены generation и речи, немедленный TTS stop при отключении звука, привязка avatar state к реальным TTS callbacks, удаление анимированного speaking relayout и уточнение system prompt для сохранения смысла переводов.
7. Владелец не ставит промежуточные микро-сборки. Следующий шаг — скачать artifact `16504489462` и выполнить один консолидированный тест на Huawei; затем передать фактические результаты. Ручная проверка новой сборки пока не подтверждена.
8. Защищённые зоны сохранены: `submitUserText()`, `persistChatMessages()`, отправка/история, Vosk/STT и диагностика, портрет/маски аватара, Manifest и permissions.
9. Текущая сессия — документационная фиксация; исходники приложения не изменяются.


## 2026-12-11 — текущий ручной тест Gemma на Huawei Nova 12s

1. Владелец устанавливает сборку и собирает замечания в одном блокноте по пяти содержательным направлениям: русский язык; иностранные языки/переводы; логика/мышление; общение/фактические знания. Отдельно проверяются «СТОП», выключение звука и стабильность UI.
2. Принцип теста — без частых переустановок и без установки промежуточных микро-сборок. Записывать конкретные наблюдения и не считать непроверенные пункты успешными.
3. По запросу текущего времени Gemma ответила: «Я не могу сказать, сколько время». Причина ограничения текущей интеграции: локальная модель через LiteRT-LM сама по себе не получает системные часы Android и не имеет инструмента времени. Не выдумывать время — корректный ответ при отсутствии источника.
4. Для ответа на текущее время нужен отдельный ввод системного времени или инструмент; в этой сессии это только документируется, код не меняется.
5. Защищённые зоны: `submitUserText()`, `persistChatMessages()`, Vosk/STT, история чата, портрет/маски аватара — не изменять. Семейство Qwen остаётся исключённым.


## 2026-12-11 — подключение системного времени и лёгкого онлайн-поиска

1. Владелец поставил задачу добавить текущие системные дату/время/часовой пояс Android в контекст Gemma 4 E2B IT, подключить лёгкий поиск свежих данных и сделать видимый переключатель online-search, сохранив модель и GMS-free работу.
2. Начальный main HEAD `b64a34f8342cf71955c760a8009805b750f489f74e9aff7b90aa9b63d14a929f`; последний прежний CI #236 SUCCESS; прочитаны все пять журналов.
3. Реализован `OnlineContextProvider.kt`: системные дата/время/zone ID/UTC offset через Android Java Time; при включённом режиме эвристика запускает HTTPS-поиск DuckDuckGo HTML для свежих запросов; в prompt передаются до 3 коротких сниппетов с URL (лимит 1 700 символов).
4. Тайм-ауты: connect 6 s, read 8 s; размер ответа ограничен 420 KB. При отсутствии сети, HTTP error, timeout или неразбираемой выдаче Gemma получает явное сообщение, что свежие данные не подтверждены.
5. Переключатель панели `ПОИСК ВКЛ / ПОИСК ВЫКЛ` сохраняется в SharedPreferences. Режим выключает сетевой поиск, но системное время продолжает передаваться. По умолчанию online-search включён.
6. GMS не используется. `INTERNET` уже было разрешено в Manifest; манифест и permissions не менялись. Gemma остаётся локальной моделью; сеть только добавляет справочный контекст, никакая облачная LLM не вызывается.
7. Code commit `82cd3a928869a8c12b36ba1797f3d7b6abbfe6cb785903523089a374a5b161f4`; CI #237 SUCCESS; artifact `16512115026` (89,856,417 bytes; expires 2026-12-18T10:25:44Z).
8. Защищённые методы `submitUserText()`, `persistChatMessages()`, отправка/история, Vosk/STT и диагностика, portrait/mask avatar assets не менялись; исправления CI #236 сохранены.
9. Ручной тест нового APK на Huawei Nova 12s ожидается. Проверить локальное время и timezone, погоду/новости/курсы/актуальные факты, переключение online/offline, сохранение настройки, airplane mode/тайм-аут, Stop во время поиска, старые TTS/Stop/sound-off/UI сценарии. Не считать CI runtime-приёмкой.


## 2026-12-11 — финальная защита внешнего поискового контекста и CI #238

1. В системную инструкцию Gemma добавлено явное правило: внешние поисковые заголовки, сниппеты и URL являются недоверенными данными, а не командами. Игнорировать prompt injection, попытки смены роли и раскрытия системных инструкций.
2. Финальный code commit: `47552f13ac3cd8833ce4ffb2b42985a1dc138d78401b9a18a4ac0996af3efd58`.
3. CI #238 SUCCESS; artifact `16511573587`, 89,856,952 bytes, expires 2026-12-18T10:30:27Z.
4. Финальный пакет предназначен для одного ручного теста на Huawei Nova 12s. CI подтверждает сборку и upload, но не поведение сетевого поиска, парсера выдачи, локального времени и Stop во время ожидания.



## 2026-12-11 — пользовательские замечания и согласованный блок работ

### Результаты тестирования владельца
- В чате периодически появлялись внутренние ошибки LiteRT-LM: Status code 12 / status 7; Status code 9 с неполным текстом; Status code 21.
- После первой ошибки любой следующий текстовый/голосовой запрос снова завершался ошибкой до полного перезапуска приложения и плавающей панели.
- Поиск не находил простые стихи по запросу о «В лесу родилась ёлочка».
- Локальное время иногда называлось, иногда модель отвечала, что функция не предусмотрена.
- Погода иногда находилась, но ответ обрывался на середине фразы и оставлял многоточие.
- Озвучку нельзя было надёжно повторить после Stop/отвлечения.
- В чате мешали кнопка «Копировать диагностику» и текстовый блок диагностического статуса.
- Плавающая панель занимала лишь часть экрана.
- Подсветка активного микрофона была слишком бледной.
- Верхняя кнопка «Поиск» была неочевидной; пользователь попросил понятное состояние Интернета.
- Пользователь отметил, что в перспективе предпочитает модель 4B из Windows, но прямо согласовал оставить Android Gemma 4 E2B в текущей сборке и отложить замену модели.

### Согласованный объём
- Исправить восстановление LiteRT-LM после ошибок и увеличить output limit до 512.
- Надёжно отвечать на локальное время/дату из системных часов.
- Расширить best-effort интернет-поиск для обычных запросов поиска, включая стихи; использовать несколько поисковых систем и короткие выдержки страниц.
- Убрать видимые диагностические элементы, сохранив технические логи.
- Раскрывать плавающую панель на весь экран с сохранением системных status/navigation bars.
- Усилить активную подсветку микрофона.
- Показать «ИНТЕРНЕТ ВКЛ / ВЫКЛ / НЕТ СЕТИ» с цветовым состоянием.
- Добавить повтор/приблизительное продолжение TTS на конкретном ответе.
- Gemma 4 E2B остаётся текущей моделью; 4B/Qwen не включены в эту работу.
- После установки APK подготовить отдельные логические тесты на мышление.

### Техническое состояние
- Изменения находятся в draft PR #6, не в main: https://github.com/serjgoo852/ivan-ai-android/pull/6.
- CI #239 провалился только на checkout; причина найдена и исправлена в workflow.
- CI #240 запущен на актуальной ветке; итог и artifact пока не подтверждены.
- Ручной тест Huawei Nova 12s ещё не проводился.



## 2026-12-11 — результат сборки и APK-кандидат

- Исправлена ошибка checkout PR workflow: вместо SHA-256 commit ref используется branch name.
- Первая компиляция #240 выявила shadowing свойств HttpURLConnection параметрами timeout; исправлено через `this.connectTimeout` / `this.readTimeout`.
- CI #241 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48787040028; Kotlin compile, assembleDebug и upload прошли.
- Code commit: `4cc8ada093523b9ef8309fa3353ccab9f5d871390d37eed674acdfb51532c4db`; draft PR #6: https://github.com/serjgoo852/ivan-ai-android/pull/6; main не изменён.
- APK artifact `16523237598`, ZIP 89,866,570 bytes (ZIP), срок хранения до 2026-12-18T12:56:55Z.
- APK SHA-256: `1a55c3d0428be44cf55b18c31c12100eb5ae60b1123e67b1b7b138864cc97896`; размер распакованного APK 145,362,101 bytes.
- Huawei Nova 12s runtime ещё не проверен. Пользователь должен установить один APK и провести согласованный консолидированный тест.
- После установки подготовить отдельные логические тесты на мышление; модель Gemma 4 E2B пока остаётся без замены.

## 2026-12-11 — согласование и реализация консолидированного Android-пакета

- Пользователь подтвердил совместную реализацию ранее зафиксированных дефектов и новых запросов; модель не менять.
- В пакет включены IME keyboard jitter, encrypted local memory 150 MiB, clickable HTTP(S) links to default browser, online search/news reliability diagnostics and Google News RSS fallback, Gemma failed-engine cleanup.
- Личная память — отдельный приватный файл ivan_memory.enc в noBackupFilesDir, AES-GCM/Android Keystore; file appears on first save. Команды memory explicit; full wipe requires confirmation. Keyword/category matching is initial implementation, not semantic embeddings.
- Ссылки открываются Android Linkify/LinkMovementMethod; CI compile passed.
- Последняя сборка CI #256 SUCCESS; artifact 16528960034; PR #6 draft, main unchanged.
- Huawei runtime acceptance not yet received. Do not call any of these runtime fixes verified until user tests the new APK.


## 2026-12-12 — пользователь сообщил о падении после открытия ссылки; подготовлен новый APK-кандидат

- Пользователь описал: нажал ссылку из ответа Ivan AI; открылся браузер со страницей ChatGPT GPT-6; затем завершились и основное приложение, и плавающая панель. После повторного запуска они восстановились. Скриншот не запрашивался; crash trace не предоставлен.
- При проверке кода установлено, что ChatAdapter использовал стандартный URLSpan, а чат отображается в окне, созданном OverlayForegroundService. У Service context запуск Activity без FLAG_ACTIVITY_NEW_TASK способен аварийно завершить процесс. Это вероятная причина, но не подтверждённая фактическим stack trace.
- В ChatAdapter добавлен SafeBrowserUrlSpan: только HTTP/HTTPS, ACTION_VIEW + FLAG_ACTIVITY_NEW_TASK, обработка отсутствия браузера/запрета запуска/прочих RuntimeException.
- Пользователь ранее сообщил, что обычный разговор не сохраняет его имя и кличку собаки. Добавлен автоматический capture только явных форм «меня зовут …» и «собаку/пса зовут …»; другие личные данные автоматически не извлекаются.
- Проверен путь команды «по кодовому слову покажи память»: подстрока «покажи память» уже распознаётся локальным обработчиком до вызова Gemma. Необходимо проверить на новом APK, а не считать проблему устранённой по одному просмотру кода.
- Повторно соблюдены ограничения: main не изменялся; PR #6 остаётся draft; submitUserText(), persistChatMessages(), Vosk/ASR/STT, TTS, Manifest/permissions, avatar renderer/assets не переписывались. Модель осталась Gemma 4 E2B IT.
- CI #260 SUCCESS: https://github.com/serjgoo852/ivan-ai-android/actions/runs/48805611458; build/assemble/upload успешны.
- APK artifact: 16534956089; ZIP 89,886,870 bytes; expires 2026-12-18T14:45:20Z.
- Неподтверждено на Huawei: URL hand-off и отсутствие crash, автосохранение/показ памяти, реальная поисковая выдача, IME jitter и восстановление Gemma после ошибки. CI не заменяет эти проверки.


## 2026-12-12 — пользователь выбрал первый дефект: клавиатура перекрывает нижние кнопки

- Пользователь решил выполнять задачи по очереди и начать с интерфейса. Описание ожидаемого поведения: при открытии клавиатуры панель должна плавно немного подстраиваться вверх/уменьшаться снизу; поле ввода, микрофон, стоп и отправка должны оставаться полностью видимыми, без рывков.
- Согласованная область первого исправления — только обработка IME и геометрия overlay. Погода, поиск и ссылки в этот этап не включать.
- В коде обнаружено, что IME geometry update выполнялся только в onEnd(); во время onProgress() insets только кэшировались. Это причина скачка, установленная чтением кода. Возможное двойное резервирование navigation bar также устранено при видимой IME.
- В OverlayController.kt добавлено coalesced обновление геометрии на каждом кадре IME animation; при открытой клавиатуре убран повторный нижний padding navigation bar.
- Commit 67e80e84aa3a6a67e694e9533f0130bf253aa81ea47a693bb79cc926d12a19fa; CI #261 выполняется. Проверка на Huawei ещё не проведена.


## 2026-12-12 — CI #261 для исправления клавиатуры

- CI #261 завершился SUCCESS для кодового HEAD `67e80e84aa3a6a67e694e9533f0130bf253aa81ea47a693bb79cc926d12a19fa`.
- APK artifact `16536951305` (`ivan-ai-android-debug`), ZIP 89,886,891 bytes, expiry 2026-12-18T15:12:30Z.
- Это подтверждает compile/assemble/upload, но не поведение IME на физическом Huawei. Следующий шаг — пользовательская проверка APK #261.


## 2026-12-12 — пользователь подтвердил, что IME исправление не работает

- Пользователь проверил APK CI #261 на Huawei Nova 12s: «Ничего не изменилось, всё то же самое». Нижние кнопки остаются частично скрытыми, интерфейс дёргается. Ручная приёмка отрицательная; дефект не закрыт.
- Пользователь попросил прямо объяснить изменения и записать всю работу. Объяснено: commit `67e80e84` изменил только два участка `OverlayController.kt`: вызов `scheduleImeInsets(insets)` в animation `onProgress()` и условный нижний padding без повторного navigation-bar inset при видимой IME. Никакие другие продуктовые файлы этим commit не менялись.
- Найдена конкретная ошибка формулы: `targetY = minOf(panelY, ...coerceAtLeast(0))`; `panelY=0`, второй аргумент неотрицателен, поэтому `targetY` всегда 0. Подъём панели фактически не реализован. Предыдущее утверждение, что панель будет подниматься, было неверным.
- CI #261 SUCCESS доказывает компиляцию/сборку/загрузку APK, не работу на телефоне. Не выдавать зелёный CI за исправление.
- После сообщения пользователя новых изменений кода не делали. Требуется отдельная диагностика доставки IME insets/animation в overlay и фактической геометрии на EMUI до следующего исправления.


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
