# Offline Russian STT model

## Runtime

- Engine: Vosk Android `com.alphacephei:vosk-android:0.3.75@aar`.
- JNA: `net.java.dev.jna:jna:5.18.1@aar`.
- Model: `vosk-model-small-ru-0.22`, Apache License 2.0.
- Official model catalogue: https://alphacephei.com/vosk/models
- Official Android integration guide: https://alphacephei.com/vosk/android

## Pinned model archive

- URL: https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip
- Exact archive size: 46,236,750 bytes.
- SHA-256: `961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4`.
- Build task: `downloadVoskRussianModel` in `app/build.gradle.kts` downloads the archive into generated assets and rejects any size/hash mismatch.
- The ZIP is packaged into the APK. No model download occurs on the device; after installation, model extraction and recognition are offline.

## Device processing

- On first microphone use, `VoiceController` extracts the archive into app-private `filesDir/vosk-model-small-ru-0.22`, validates the model's `am/final.mdl`, then loads `org.vosk.Model`.
- `org.vosk.android.SpeechService` owns the microphone AudioRecord stream: VOICE_RECOGNITION, mono PCM16, 16 kHz.
- Completed utterance segments are collected; final text is sent through the existing `onRecognized` callback. No Android RecognitionService, GMS, Electroscope or keyboard integration is used.
- Model remains loaded between microphone sessions and is closed when VoiceController is destroyed. SpeechService/Recognizer are stopped and released on the ASR executor.

## Performance and known limits

The Vosk model catalogue describes small models as mobile-oriented and estimates about 300 MB runtime memory. Published Russian evaluation figures for this model include WER 22.71 on audiobooks, 31.97 on YouTube, 29.89 on SOVA device audio and 11.79 on Golos crowd audio. These are dataset-specific benchmarks, not a guarantee of accuracy on the Huawei Nova 12s. The large Russian Vosk models are over 1 GB and are not selected for this lightweight Android target.

CI #171 successfully downloaded and checksum-verified the model, compiled Kotlin, assembled and uploaded the APK. This does not replace a real microphone/STT test on Huawei Nova 12s (Android 12/API 31); that manual test is pending.
