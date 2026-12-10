## 2026-12-10 — Huawei STT timeout: порядок и длина Toast (commit 007b585)

1. Ручной тест APK #106 на Huawei Nova 12s в 19:42: Toast начинался «STT timeout #1; stage=waiting_onReadyForSpeech; mode=...», часть после mode обрезана. Аватар показал «Ожидаю», подсветка снята.
2. Это подтверждает, что watchdog срабатывает на ожидании onReadyForSpeech(); тест не установил режим recognizer, службу и offline flag, поскольку эти поля не попали на экран.
3. В VoiceController.kt проверено: при API >= 31 on-device recognizer выбирается только при isOnDeviceRecognitionAvailable(context)==true; иначе вызывается createSpeechRecognizer(context), то есть default system recognizer. isRecognitionAvailable() лишь обнаруживает доступную RecognitionService и не гарантирует готовность backend.
4. describeProvider() вызывает PackageManager.resolveService(Intent(RecognitionService.SERVICE_INTERFACE), MATCH_DEFAULT_ONLY) и queryIntentServices(). Результат — default/candidate service и видимые службы, не подтверждение фактического backend. Особенно нельзя трактовать resolveService candidate как on-device backend, если выбран createOnDeviceSpeechRecognizer().
5. Возможные причины отсутствия onReadyForSpeech(): служба не завершила инициализацию, не имеет подходящей ru-RU модели, её backend недоступен/не отвечает или возникла особенность vendor RecognitionService. Это гипотезы; конкретная причина Huawei пока не установлена. EXTRA_PREFER_OFFLINE=true является предпочтением.
6. Минимальная правка только VoiceController.kt: Toast теперь короткий и начинается с STT#N, mode, svcCand, offline=1, stage; имя candidate ограничивается 24 символами, чтобы не вытеснять последующие поля. Полная диагностика продолжает записываться в Logcat IvanAI.STT.
7. Кодовый commit 007b58564243337b304cb441edd8809672c50b01d1b2678ea8930f656e7ed98e; GitHub read-back blob 7ab8f0a8830e5f3bc7ea7ffa924681d95233580a8b0bf96549a408459a3db6e6. Diff только VoiceController.kt.
8. Actions #108 запущен для этого commit; итог CI и APK artifact ждём. Новый APK ещё не проверен на Huawei.
9. Защищённые методы, TTS, автоотправка, Manifest/permissions, OverlayController.kt и другие контроллеры не менялись.
