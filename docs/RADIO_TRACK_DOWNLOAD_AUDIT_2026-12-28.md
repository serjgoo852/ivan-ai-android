# Radio track download — follow-up audit (2026-12-28)

## Scope

Branch: `feature/radio-track-download-flow`, based on PR #61 head `82c3a122538a7df3730ef208945cc21ad6f8702105690e1b7ab0b1c9c4aaf5cb`.

This follow-up is limited to the metadata-to-download authorization path. Existing `RadioDialog.kt` buttons remain unchanged. No radio playback engine, manifest, permissions, signing, applicationId, memory, camera, timer, or TTS changes.

## Additional finding and correction

A station JSON field named `audio_url` is ambiguous: radio status payloads may use it for the live stream rather than the current track's downloadable file. Treating every HTTPS `audio_url` as a track URL could therefore expose the stream URL to the download action.

Correction in `RadioTrackMetadata.kt`: the accepted JSON field names are now `download_url`, `track_url`, and `file_url`. Generic `audio_url` is ignored. HTTPS validation remains required, and the downloader independently requires an `audio/*` response MIME type, enforces a 100 MiB limit, and validates HTTPS redirects.

Regression coverage added:
- An HTTPS `audio_url` pointing to a plausible live-stream path is ignored.
- An HTTPS `track_url` is accepted as an explicit track-file candidate.
- Existing direct `download_url`, non-HTTPS rejection, ICY isolation, and URL lifecycle tests remain.

## Verification status

- Source and tests were reviewed on the feature branch after the edits.
- GitHub Actions has not reported a workflow run or status check for the current feature head at the time of this audit.
- The Android Debug Build workflow supports manual dispatch with `ref=feature/radio-track-download-flow`.
- Online Context JVM Tests supports manual dispatch; the branch must be selected in the Actions UI.
- No successful compile, JVM test run, APK artifact, or Huawei runtime test is claimed.
- PR #61 and PR #62 are not modified by this follow-up; `main` is not modified.

## Next verification

Run Android Debug Build and Online Context JVM Tests against this exact branch head. Only after both required checks are green should the APK be considered for device testing.


## Test review follow-up
A review caught a weakly targeted test: the HTTP rejection test used `audio_url`, which is ignored by policy regardless of scheme. The test now uses the allowed `download_url` key, so it actually exercises HTTPS validation. Additional tests reject URLs containing embedded credentials and accept the explicit `file_url` key. CI remains pending.



## Follow-up: SAF Activity recreation

A review found that `CreateDocument` could return a destination URI after `MainActivity` recreation while the Activity-owned pending source URL and search query had been reset. The callback would then return without downloading, potentially leaving an empty document. The pending URL and query are now written to `onSaveInstanceState()` and restored in `onCreate()`.

Commit: `08617865f8ab3f4ee5e22f23ea773dfeac0debeaecee9e6a6393a5b2424c1fa2`.

This is source-level validation only. Actions, JVM tests, and Huawei runtime verification remain pending.

## Follow-up: URL must belong to the exact current track

A further source audit found that independently recursive lookups could combine current artist/title with a `download_url` from a different nested history or playlist record. The parser now accepts a download URL only from the same JSON object whose artist/title match the parsed current track. Direct fields on an object are preferred before descending into nested records. Added regression tests cover a mismatched history entry and a matching nested Icecast source object.

Code commits: `65d31846f3954911d69192dd6a5293ea9ef2d7d421bb0c02eb6bf49d0af4e4b7`, `9a43cfd505b8f560ca7101349c55930d15ceaf15c11560bfd5f3af3362035de5`, `8171c6e333ff2701b2ad6fda306624cd67dba123d6955a5b405a08c49e8688bb`.

Actions and JVM tests have not yet been run against the updated head; Huawei runtime validation remains pending.

## Kotlin source compatibility follow-up
The two-pass JSON field lookup was kept in a block-bodied Kotlin function; this avoids an invalid `return` inside an expression-bodied function. Commit: `f701bf88a43e2c317f2b9e55c4bf99e931a65e009184ecd0c7db1a4c9a193a4d`. This is a source review only, not a successful compile. CI remains pending.


## Дополнительная проверка HTTP-ответа загрузчика
- Загрузчик принимает только `HTTP 200 OK`. Ответ `206 Partial Content` отклоняется: запрос не содержит `Range`, поэтому частичный ответ не может считаться оригинальным полным аудиофайлом.
- Проверка MIME `audio/*`, HTTPS-only redirects, лимит 100 MiB и удаление неполного SAF-документа при ошибке сохранены.
- Компиляция, JVM-тесты и Huawei runtime для нового коммита ещё не выполнены; APK не устанавливать до зелёного CI.


## Защита от запоздавших JSON-метаданных
- `JsonStreamMetadataReader` передаёт идентификатор поколения каждому результату опроса и предоставляет проверку актуальности поколения.
- `RadioPlaybackService` повторно проверяет поколение уже в главном потоке перед публикацией метаданных и `downloadUrl`. Ответ, который был поставлен в очередь до `stop()`/перезапуска, отбрасывается после смены поколения.
- Это предотвращает повторное появление устаревшей композиции и прямой ссылки после остановки радио или старта нового сеанса той же станции.
- Изменены только `JsonStreamMetadataReader.kt` и `RadioPlaybackService.kt`; CI и проверка на Huawei для нового кода ещё не выполнены.


- Дополнительная Kotlin-проверка: self-reference из eager property initializer вызвала ошибку компилятора `variable must be initialized`; reader переведён на `by lazy`, что проверено отдельным компиляторным примером. Полная Android-сборка всё ещё ожидает GitHub Actions.


## Защита источника JSON-метаданных
- JSON-опросчик больше не следует HTTP-редиректам автоматически. Он вручную обрабатывает только 301/302/303/307/308, максимум 5 переходов; каждый `Location` разрешается относительно текущего URL и обязан оставаться credential-free HTTPS.
- Ответ JSON принимается только с HTTP 200 OK. Частичный HTTP 206 и прочие 2xx отклоняются.
- Добавлены JVM-тесты для относительного HTTPS-редиректа, запрета downgrade на HTTP и запрета URL со встроенными учётными данными.
- Отдельный локальный `kotlinc`-тест helper-функции выполнен: все три сценария PASS. Это не заменяет Android-сборку и полный JVM-набор; GitHub Actions для текущего HEAD ещё ожидаются.


### 2026-12-28 — контроль полного скачивания через SAF
- В `MainActivity.downloadRadioTrackToUri` добавлен общий дедлайн 120 секунд на скачивание, включая сетевое подключение, HTTP-ответы и чтение потока. Connect/read timeout ограничиваются оставшимся временем; read timeout пересчитывается перед каждым чтением, чтобы медленная передача не обходила общий предел.
- Если сервер объявил Content-Length, после EOF проверяется точное совпадение фактического числа байт. Пустой и неполный файл не считаются успешной загрузкой; существующий обработчик ошибки удаляет созданный SAF-документ.
- Повторная проверка исходного URL внутри downloader: только HTTPS, host обязателен, userInfo запрещён. Лимит размера остаётся 100 MiB, HTTP принимается только 200, MIME — только `audio/*`, редиректы — максимум 5 с HTTPS-проверкой.
- Проверка исходника подтвердила один `companion object` в `MainActivity`; лимиты добавлены в существующий блок, второй companion не оставлен.
- Полная Android-сборка, JVM suite и проверка на Huawei ещё не запускались; требуется GitHub Actions на итоговом HEAD.

## Результаты CI и исправление компиляции
- На SHA `6a69ed84cbef3a7f846e129d3cf24ed22508a467c0f726ccf7f42e471fa89a75` workflow Android Debug Build завершился SUCCESS: `:app:testDebugUnitTest`, `:app:assembleDebug`, signing/GigaChat preflight и upload artifact прошли.
- Отдельный Online Context JVM Tests на том же SHA завершился FAILURE: Kotlin compiler сообщил `RadioTrackMetadata.kt:41:43`, nullable `String?` передавался вместо `String` из Windows-1251 fallback.
- Исправлено в текущей ветке: результат true-ветки теперь `cyrillic.orEmpty()`. Это не меняет выбор кодировки: ветка срабатывает только при наличии кириллических букв. Оба workflow нужно повторно запустить на новом HEAD; artifact старого SHA не использовать.

## Повторная функциональная проверка: название трека, поиск и сохранение

### Now-playing metadata
- Radio Paradise main mix сохраняет проверенный endpoint https://api.radioparadise.com/api/now_playing?chan=0.
- Для известных прямых SomaFM stream URL добавлены station-specific endpoints: Groove Salad — https://somafm.com/songs/groovesalad.json; Indie Pop Rocks — https://somafm.com/songs/indiepop.json. Live scrape подтвердил актуальный JSON-формат: корневой songs array, текущая запись songs[0], поля artist и title. Варианты direct host ice.somafm.com и iceN.somafm.com поддержаны только для двух известных channel paths/stream suffixes.
- RadioJsonParser уже рекурсивно извлекает artist/title из songs[0]; добавлены регрессионные тесты на эту структуру и маршрутизацию metadata URL.
- Станции без проверенного JSON endpoint продолжают использовать ICY StreamTitle. IcyStreamMetadataReader теперь передаёт generation token; service проверяет isCurrent(runId) на UI thread перед публикацией, исключая старую песню после смены станции.

### Кнопка «Найти трек»
- Убрана зависимость только от Intent.ACTION_WEB_SEARCH. Кнопка строит браузерный поиск Yandex и при невозможности открытия пробует Google через Intent.ACTION_VIEW. Тот же путь используется из диалога при отсутствии direct file и после ошибки загрузки.

### Кнопка «Скачать трек»
- Источник по-прежнему должен быть явным HTTPS URL из download_url, track_url или file_url в том же JSON track record; audio_url и ICY StreamTitle не авторизуют скачивание.
- Downloader принимает audio/* MIME либо generic application/octet-stream только при подтверждённой сигнатуре MP3, AAC frame, M4A, Ogg, FLAC, WAV или WMA. HTML/text, неизвестный бинарный тип, HTTP downgrade, credentials, неполный файл и превышение лимитов отвергаются.
- SAF CreateDocument, предел 100 MiB, общий timeout 120 s, до 5 HTTPS redirects, HTTP 200 и удаление неполного файла сохранены.
- SomaFM now-playing JSON не предоставляет отдельный аудиофайл. По официальной информации SomaFM лицензирована на вещание и не распространяет копии треков; поэтому для этих станций «Скачать трек» корректно предлагает поиск, а не пытается записать радиоэфир.

### CI
- Final code SHA: beaadbbd462ed75a4a546c03859db48291d1c7f31f892af046ddde3acab18a64.
- Run: https://github.com/serjgoo852/ivan-ai-android/actions/runs/52205783069 — SUCCESS.
- Checkout verification, JVM unit tests, Android debug APK assembly, persistent signing, GigaChat OAuth/chat completion, Bing RSS live-search preflight, artifact upload — SUCCESS.
- Artifact ivan-ai-android-debug, ID 18015095120, 100867030 bytes, expires 2027-01-04T01:58:35Z.
- Runtime verification on Huawei Nova 12s remains pending; do not mark the feature fully device-verified until the user tests playback/title refresh, browser search, direct-file download and no-direct-file fallback.

## 2026-12-28 — итоговая проверка пользователем и фиксация радио-плагина

- Пользователь проверил обе кнопки на телефоне. Подтверждено: «Найти трек» работает не для всех станций; это ожидаемое ограничение станций без now-playing/ICY метаданных.
- «Скачать трек» открывает браузерный поиск/резервный сценарий; пользователь не получил прямой аудиофайл ни от одной проверенной им станции.
- Это согласуется с контрактом реализации: загрузка разрешается только при наличии явного HTTPS URL оригинального файла (download_url, track_url или file_url) в JSON-записи именно текущей композиции. ICY StreamTitle и общий audio_url не являются источником файла. Станции, которые отдают только поток или страницу, не дают приложению технически достоверного способа скачать оригинальный трек.
- Нельзя считать переход в браузер успешным скачиванием. Нельзя записывать радиоэфир под видом оригинального трека.
- Итоговое решение пользователя: дальнейшие попытки расширить универсальное скачивание прекратить; сохранить текущую реализацию плагина как есть. Не выполнять дополнительные изменения исходников, не менять main, не сливать PR без отдельного указания.
- Кодовая база: beaadbbd462ed75a4a546c03859db48291d1c7f31f892af046ddde3acab18a64; Android Debug Build run 52205783069 — SUCCESS, artifact 18015095120. На текущем HEAD ветки 39b729cc... после этого были только документационные коммиты. Реальная проверка пользователем выявила ограничение источников, а не новый дефект компиляции.
- PR #63 остаётся Draft/open; main не изменён. Состояние плагина зафиксировано как завершённое с ограничениями источников метаданных и файлов.
