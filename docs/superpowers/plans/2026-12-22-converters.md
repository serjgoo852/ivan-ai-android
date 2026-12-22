# Конвертеры Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a reusable built-in unit-conversion engine and an importable data-only converter pack with eight categories.

**Architecture:** JSON package data defines categories and units. A fixed Kotlin engine applies positive factors and finite offsets; a parser recognizes Russian conversion requests and routes them before model generation. The plugin manager stores, enables, opens and removes the package independently of the app engine.

**Tech Stack:** Kotlin, Android app, org.json, JUnit 4, existing JSON/ZIP import pipeline.

**Spec:** `docs/superpowers/specs/2026-12-22-converters-design.md`

## Global Constraints
- Work only on `feature/plugin-system-png`.
- Preserve `applicationId=com.ivan.ai.next` and persistent debug signing configuration.
- Do not change `main`, AndroidManifest, timer alarm service/channel/audio/stop action, Radio, Notes, PNG, camera, Gemma, memory/encryption, voice or CI workflows.
- No formula interpreter, scripts, APK/DEX/JAR/SO or other executable content in plugin packages.
- Currency conversion is excluded.

## Review Focus
- Decimal comma and signed values: parser accepts locale-style decimals and conversion arithmetic preserves sign.
- Temperature offsets: Fahrenheit/Celsius/Kelvin conversions use affine conversion correctly.
- Digital units: decimal kB/MB and binary KiB/MiB remain distinct.
- Ambiguous aliases and token boundaries: aliases match complete unit names/symbols only.
- Invalid package data: reject duplicate IDs/aliases, non-finite factors/offsets, zero/negative factors and oversized collections.

---

### Task 1: Converter arithmetic
**Files:** create `converters/ConverterModels.kt`, `ConverterEngine.kt`; test `ConverterEngineTest.kt`.
- [x] Define immutable category/unit/command models.
- [x] Test length, temperature offset, binary data, invalid factor and non-finite input.
- [x] Implement canonical = value * factor + offset; reverse through target factor/offset.

### Task 2: Russian command parser
**Files:** create `converters/ConverterCommandParser.kt`; test `ConverterCommandParserTest.kt`.
- [x] Parse numeric and decimal-comma input, Russian aliases and multiword speed units.
- [x] Preserve significant precision in output; avoid rounding tiny conversions to zero.
- [x] Require exact aliases and avoid intercepting unrelated numeric text.
- [x] Keep missing-plugin detection limited to known unit pairs.

### Task 3: Package parsing and persistence
**Files:** modify `PluginPackage.kt`, `PluginInstallPayload.kt`, `InstalledPluginStore.kt`; test `PluginInstallPayloadTest.kt`.
- [x] Add strict converter schema validation and JSON serialization.
- [x] Dispatch the exact converter ID and engine through existing import path.
- [x] Persist and retrieve the converter package independently from schema-PNG packages.

### Task 4: Chat routing and manager
**Files:** modify `ChatPluginRouter.kt`, `PluginManagerDialog.kt`.
- [x] Route conversions before Gemma and provide explicit missing/disabled messages.
- [x] Add manager card with status, enable/disable, usage help and uninstall.
- [x] Leave OverlayController and existing timer/radio/notes UI paths unchanged.

### Task 5: Data-only package
**Files:** `plugins/ready-to-install/ivan-converters.json`, `ivan-converters-1.0.0.zip`, `plugins/packages/ivan-converters.json`, `plugins/catalog.json`, both READMEs.
- [x] Include eight categories, Russian aliases and coefficients/offsets; exclude currency.
- [x] ZIP contains only `plugin.json`; validate archive and JSON.
- [x] Add separate package and compatibility note to ready-to-install catalog.
- [x] Publish the JSON package in `plugins/packages/` and register its SHA-256 in `plugins/catalog.json`.

### Task 6: Documentation and verification
- [x] Append final CI/build and changed-file scope to project journals and Gemini memory.
- [x] Run all plugin JVM tests and existing Plugin Branch Validation (Plugin Branch Validation #266 — SUCCESS).
- [x] Confirm applicationId/signing configuration unchanged and compare protected paths; protected files were not touched.
- [x] Report CI result separately from physical Huawei validation; Huawei test remains pending.
