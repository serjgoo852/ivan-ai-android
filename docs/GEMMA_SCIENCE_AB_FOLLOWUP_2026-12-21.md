# Gemma science-answer A/B follow-up — 2026-12-21

## Scope
- Branch: `test/gemma-self-test-scoring`.
- Base before this change: `8ca13422ec8c1b5be3e581331cdd86cdcaed2582b14f29fb7c04147584e700e8`.
- Changed only: `app/src/androidTest/java/com/ivan/ai/llm/GemmaPromptGuidanceAbTest.kt`.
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
   - The rule checks that pressure itself is linked to an increase with altitude; it does not mistake “при увеличении высоты давление уменьшается” for a false claim.
- A negated phrase such as “давление не увеличивается с высотой” is not treated as a false claim.
2. Weather factors:
   - FAIL if one or more of temperature, pressure, humidity, and wind are omitted.
   - PASS if all four are named and their roles are explained.
   - REVIEW if all four are named but one or more roles are not explained clearly enough.

The evaluator is diagnostic only; it does not rewrite, filter, or alter model output.

## Protected areas
No changes to:
- production `SYSTEM_PROMPT` text or normal chat behavior;
- `GemmaProvider.kt`, production scorer, model parameters, or inference settings;
- AndroidManifest/permissions, UI/IME, chat/history, persistent memory, STT/TTS, avatar, or workflows unrelated to the test.

The test-only guidance is confined to the A/B instrumentation conversation. It does not fix the production model's answer by itself; the physical-device A/B inference is needed to establish whether the guidance improves the answer.

## Validation
- Code commits: `4738f5fd5626511809a1210d9da440f77a6f9cd37f8f59de6b1bbb10457b23fd` (test-only rubric), `faa0908e9cebdcc135ead2d30413553ca6054d4319005b73d5f69ad74953ebda` (avoid false positive when altitude increases but pressure decreases), and `b6709ec6aad7985215c39ee9b1a03438b17f4675e3746b9dea263e92ed5d1ad9` (recognize “возрастает” as pressure-rise wording).
- Compile workflow: [Gemma prompt guidance A/B test compile, run #5](https://github.com/serjgoo852/ivan-ai-android/actions/runs/50680327456) — SUCCESS. It compiled commit `4738f5fd...`; the later regex refinements in `faa0908e...` and `b6709ec...` were committed after that run and are not covered by run #5.
- The workflow compiles instrumentation Kotlin only. It does not run Gemma inference and does not build an APK.
- The same 10-scenario device suite has not been rerun by this change. A Huawei run is still required to compare BASELINE and GUIDED outputs, then repeat the device self-test.

## Next verification
Run `GemmaPromptGuidanceAbTest.compareBaselineAndGuidedResponses` on Huawei and inspect `gemma_prompt_guidance_ab_report.txt`. Only after reviewing those real model outputs should any production behavior change be considered.
