## Nightly regression 50066268813 — 2026-12-17 13:41:41 UTC

- Source SHA tested: 7d60b4d94073dc9b662b2190733aa08c8240128f6ec26838d79267317b692e74; branch: main; trigger: push.
- Android JVM suite (RU/EN, memory save/read/update/delete/deduplication, prompt and performance tests): ${ steps.jvm.outputs.status || 'NOT_RUN' }, ${ steps.jvm.outputs.duration_ms || '0' } ms.
- Python evaluation-rubric tests (language/logic/safety/scorer regressions): ${ steps.rubric.outputs.status || 'NOT_RUN' }, ${ steps.rubric.outputs.duration_ms || '0' } ms.
- Live data/source checks (weather, time, currency and contacts): ${ steps.live.outputs.status || 'NOT_RUN' }, ${ steps.live.outputs.duration_ms || '0' } ms.
- Real Gemma 4 E2B IT CPU inference and response-time evaluation: ${ steps.gemma.outputs.status || 'SKIPPED' }, ${ steps.gemma.outputs.duration_ms || '0' } ms. Scheduled at 20:00 UTC once nightly; manual and initial runs include it.
- Run details and raw logs: https://github.com/serjgoo852/ivan-ai-android/actions/runs/50066268813; artifacts are attached to this run.
- Scope: no APK build; no edits to production code by the test workflow. A failed assertion is preserved as a regression finding for targeted review rather than allowing an unattended workflow to rewrite application logic.
- Limits: JVM tests do not exercise Android Keystore/AES-GCM on a physical Huawei device. GitHub-hosted CPU timings are not Huawei inference timings. Device-only checks remain pending.

