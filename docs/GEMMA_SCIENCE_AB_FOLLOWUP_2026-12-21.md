# Gemma science-answer A/B follow-up — 2026-12-21

## Scope
- Branch: `test/gemma-self-test-scoring`.
- Base before this change: `8ca13422ec8c1b5be3e581331cdd86cdcaed2582b14f29fb7c04147584e700e8`.
- Changed code only: `app/src/androidTest/java/com/ivan/ai/llm/GemmaPromptGuidanceAbTest.kt`. This document was also updated to record the follow-up.
- `main` was not changed; no merge was performed.

## Change
The existing device-only A/B test still compares:
- BASELINE: unchanged production system prompt.
- GUIDED: the same production prompt plus temporary science guidance supplied only to the isolated test conversation.

The report now adds a test-only evaluation for both targeted answers:
1. Atmospheric-pressure definition:
   - FAIL if the answer affirmatively claims pressure rises with altitude.
   - PASS if it gives a clear basic definition without that false claim.
   - REVIEW if the definition is too unclear for reliable automatic grading.
   - The rule recognizes multiple word orders, including “давление возрастает с высотой”, “с увеличением высоты давление возрастает”, and “на высоте давление становится выше”.
   - It does not mistake “при увеличении высоты давление уменьшается” for a false claim and handles an explicit negation such as “давление не увеличивается с высотой”. Contradictory claims in one sentence are tested separately.
2. Weather factors:
   - FAIL if one or more of temperature, pressure, humidity, and wind are omitted.
   - PASS if all four are named and their roles are explained.
   - REVIEW if all four are named but one or more roles are not explained clearly enough.
   - Each factor's explanation must occur in the same sentence/list clause as that factor. This prevents a nearby explanation of pressure from being incorrectly credited to wind.

The evaluator is diagnostic only; it does not rewrite, filter, or alter model output.

## Protected areas
No changes to:
- production `SYSTEM_PROMPT` text or normal chat behavior;
- `GemmaProvider.kt`, production scorer, model parameters, or inference settings;
- AndroidManifest/permissions, UI/IME, chat/history, persistent memory, STT/TTS, avatar, or workflows unrelated to the test.

The test-only guidance is confined to the A/B instrumentation conversation. It does not fix the production model's answer by itself; the physical-device A/B inference is needed to establish whether the guidance improves the answer.

## Validation
- Code commits: `4738f5fd5626511809a1210d9da440f77a6f9cd37f8f59de6b1bbb10457b23fd` (initial test-only rubric), `faa0908e9cebdcc135ead2d30413553ca6054d4319005b73d5f69ad74953ebda` (altitude-order false-positive guard), `b6709ec6aad7985215c39ee9b1a03438b17f4675e3746b9dea263e92ed5d1ad9` (recognize “возрастает”), `fcad38e85897b59ec1ad62bd7470e93b40774c899b5ce3fdb08bf490606369bb` (add rubric edge-case tests), `44d73572d3b0ce5bb7ca8a49db40f14a30f55ae77214ab3d84eee0e5562e3d5e` (recognize “на высоте ... выше”), `df5318bc7eb4c342912d47d34e53eed62a3ea96095e1c0e64e27c9ca7aebdd73` (score weather roles within clauses), and `cd3f5b503c34e9c463e24dbd133f0717a63e8f57aca9f71a5f4d33d6ce0cd770` (detect contradictory pressure-rise statements), `c45343b0b11927a1871a8ca23a90c3bc1530e4464aba4dfd46b496ffbd0724a6` (correct optional-negation capture index), and `163a2137da64b5bb76d262efeccc0e5900f561fb83b3d1c282974b22afef8408` (detect positive contradiction after a negated claim). Workflow commit `f33755d02f0b82dc2d3c4d522e26e1516ff3adc11eea15c98626509a3c142482` adds JVM unit tests to the CI gate before instrumentation compilation.
- Compile workflow: [Gemma prompt guidance A/B test compile, run #5](https://github.com/serjgoo852/ivan-ai-android/actions/runs/50680327456) — SUCCESS. It compiled commit `4738f5fd...`; the later regex refinements in `faa0908e...` and `b6709ec...` were committed after that run and are not covered by run #5.
- The workflow compiles instrumentation Kotlin only. It does not run Gemma inference and does not build an APK.
- Instrumentation rubric tests cover positive/negative pressure claims, alternate Russian wording, contradictory claims, all four weather factors, and cross-clause false positives.
- Compile runs #8–#11 succeeded, including run #11 for `cd3f5b50...`. Runs #12 and #13 validated later rubric refinements. Run #14 completed successfully: [GitHub Actions run #14](https://github.com/serjgoo852/ivan-ai-android/actions/runs/50681088892), head commit `f33755d02f0b82dc2d3c4d522e26e1516ff3adc11eea15c98626509a3c142482`. Its job passed both `:app:testDebugUnitTest` and `:app:compileDebugAndroidTestKotlin`. A later commit only updates this documentation; the tested code is unchanged. This workflow does not execute Gemma inference or build an APK.
- The same 10-scenario device suite has not been rerun. A Huawei run is still required to compare BASELINE and GUIDED outputs, then repeat the device self-test.

## Huawei device-package preparation
- Added `.github/workflows/gemma-prompt-guidance-ab-device-package.yml` on this test branch only.
- The workflow validates the same persistent debug-signing secrets used by the main debug-build workflow, runs JVM unit tests, and builds both `app-debug.apk` and `app-debug-androidTest.apk`. It uploads them as `gemma-ab-huawei-test-apks` for seven days.
- Package workflow run #1 was queued after commit `498992f0ef1fb14fadffbc5b0e0fff7d6a625712078b311ec9c65933d10052eb`: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50681643725
- This produces installable packages, not a remote device test. The actual `connectedDebugAndroidTest` run must execute on the Huawei because the Gemma model is stored on the device. Running the instrumentation test requires Android shell/ADB access; installing the instrumentation APK by tapping it alone does not execute the test.
- The workflow does not modify production code, app UI, persistent memory, model settings, or `main`.

## Next verification
Run `GemmaPromptGuidanceAbTest.compareBaselineAndGuidedResponses` on Huawei and inspect `gemma_prompt_guidance_ab_report.txt`. Only after reviewing those real model outputs should any production behavior change be considered.
