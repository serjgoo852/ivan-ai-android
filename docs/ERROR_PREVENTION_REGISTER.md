# ERROR PREVENTION REGISTER — Ivan AI Android

| ID | Риск / ранее обнаруженная ошибка | Предотвращение / проверка | Статус |
|---|---|---|---|
| A-001 | GitHub Actions checkout падал: couldn't find remote ref <commit SHA> | Checkout должен использовать существующую ветку main; Git SHA-256 формат настраивается до checkout. Проверять run logs при падении до Gradle. | Исправлено в workflow |
| A-002 | Несовместимость формата SHA-256 репозитория с обычной настройкой Git runner | Сохранять git config --global init.defaultObjectFormat sha256 перед checkout. | Исправлено |
| A-003 | Debug APK не подписывался устойчивым ключом / промежуточная конфигурация signing | Использовать постоянные GitHub Secrets ANDROID_DEBUG_KEYSTORE_BASE64, ANDROID_DEBUG_KEYSTORE_PASSWORD, ANDROID_DEBUG_KEY_ALIAS; workflow обязан валидировать keystore и alias до Gradle build. Не возвращать временную генерацию ключа в CI. | Текущий workflow зелёный |
| A-004 | Kotlin compile failure из-за дублирующего import ContextCompat в MainActivity | Перед добавлением import проверять существующие импорты; после compile failure читать точную строку в Actions logs. | Исправлено commit 8b98c2b |
| A-005 | Надпись кнопки звука обрезалась при ширине 42dp и затем 68dp | Учитывать суммарную ширину header: avatar, title-weight container, sound, mode, collapse, padding/margins. Проверять не только ширину самой кнопки, но и ограничения родителя. В #40 soundButton 82x48dp, maxLines=1, ellipsize=none. Обязательна ручная проверка на Huawei. | Код #40; device check pending |
| A-006 | Кнопка микрофона не даёт видимой реакции при отсутствии/сбое системного STT backend на Huawei без GMS | Проверять click listener → toggleListening, RECORD_AUDIO, SpeechRecognizer.isRecognitionAvailable, on-device availability и RecognitionListener. Яндекс-клавиатура может иметь отдельный STT backend; её работа не доказывает системный SpeechRecognizer. RHVoice — TTS. | Wiring подтверждён; runtime-причина на устройстве не установлена; VoiceController защищён |
| A-007 | EXTRA_PREFER_OFFLINE воспринимается как гарантия офлайн-распознавания | Документировать: EXTRA_PREFER_OFFLINE — только preference; системная служба может требовать сеть или быть отсутствующей. Проверять фактический backend отдельно. | Учтено; подтверждено чтением VoiceController.kt |
| A-008 | Дрожание окна и перекрытие нижней строки ввода при открытии IME | Не вызывать updateViewLayout синхронно в dispatch Insets. Не смешивать координаты inset текущего окна с displayBounds: screen IME top вычислять как view.getLocationOnScreen().y + view.height - imeBottom. Дождаться onEnd именно IME-анимации, затем через View.post однократно уменьшить окно/RecyclerView; при hide восстановить исходные Y/height. | Исправлено в f77dde6; Actions #58 SUCCESS; ручная проверка APK #58 ожидается |
| A-009 | Успешный CI ошибочно трактуется как подтверждение работы на телефоне | Разделять статусы: «CI build SUCCESS», «APK artifact uploaded», «проверено пользователем на Huawei». Не смешивать. | Постоянное правило |
| A-010 | Изменение нескольких подсистем одновременно затрудняет поиск регрессий | Изменять одну согласованную область за коммит; этапы: цвета/layout → avatar → chat; каждый этап отдельной зелёной сборкой. IME — отдельная задача. | Постоянное правило |
| A-011 | Изменение защищённых файлов может нарушить голос/историю/службу | Без прямого разрешения не менять VoiceController.kt, MainActivity.kt, OverlayForegroundService.kt, AndroidManifest.xml; submitUserText() и persistChatMessages() не трогать. Для IME получено отдельное разрешение только на window/insets handling в OverlayController.kt; иные изменения этим разрешением не покрыты. | Жёсткое ограничение; IME-разрешение соблюдается, защищённые области не меняются |
| A-012 | Несогласованная версия или неверная сборка для ручной проверки | В каждом отчёте давать точный commit, run URL, artifact name и expiry; перед тестом убеждаться, что APK из последнего успешного run. | Постоянное правило |
| A-013 | Слишком частые push-коммиты порождают множество промежуточных Actions runs | Сначала собрать связанные правки в один проверенный commit; не делать отдельный push на каждый ресурс/файл, если можно атомарно зафиксировать набор. | Правило на будущее |
| A-014 | Kotlin callback WindowInsetsAnimation.Callback не компилируется без onProgress | При реализации Callback проверять обязательные abstract methods SDK: onProgress(insets, runningAnimations) должен вернуть переданные insets без изменений, если анимация не модифицируется. | Исправлено в da9f477; Actions #54 SUCCESS |

## Перед каждым изменением

1. Получить актуальный HEAD ветки main и перечитать целевые файлы.
2. Проверить ограничения пользователя и точную область разрешения.
3. Зафиксировать ожидаемые файлы и минимальный diff.
4. Не менять голос, разрешения, service или chat persistence попутно.
5. После коммита проверить read-back из GitHub, затем Actions run до завершения и artifact.
6. В отчёте раздельно указать: изменено, CI, artifact, что требуется проверить на устройстве.


## Дополнение 2026-12-10 — STT без GMS

- Статический анализ не равен runtime-проверке: `isRecognitionAvailable()` сообщает о доступности распознавателя для контекста, но не гарантирует успешный запуск конкретного backend/языковой модели. Ошибки могут приходить асинхронно через RecognitionListener.
- Учитывать отсутствие отдельной UI-индикации кнопки: текущая обратная связь — Toast и состояние аватара. Если Toast не виден, нельзя заключать, что click listener не вызвался.
- Не переносить работоспособность диктовки клавиатуры на Android SpeechRecognizer: клавиатура может использовать свой сервис.
- Не менять VoiceController.kt без отдельного прямого разрешения пользователя. Не трогать Manifest/permissions, TTS, автоотправку, отправку текста и сохранение истории в рамках диагностики.
