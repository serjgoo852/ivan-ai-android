# Radio playback and station-list clear follow-up — 2026-12-28

## Scope

Follow-up to PR #70, based on commit `5d3208386f04af4c4c26a35df9c8dbe8f2e9534d0bca4c1da4698e4bb3e0cab1`.

Only the following task items are included:
- Restore direct access to the bulk station-list clear action.
- Fix playback URL handling for Radio Dacha and Radio Vanya catalogue entries.
- Improve bounded stream-response validation for radio playback.
- Add focused tests and this task log.

No changes to `main`; no camera, memory, model, unrelated plugin, or other radio UI behavior changes.

## Findings

- The bulk clear action and `RadioStationStore.clearAll()` were still present, but the button was inside the collapsed Tools panel. It is now directly visible. Confirmation explicitly states that saved stations and favorites will be cleared.
- Radio Browser currently returns the generic Radio Dacha entry at `http://listen13.vdfm.ru:8000/dacha`. Regional Dacha entries and some regional Vanya entries also use HTTP. The existing app accepted only HTTPS, so these catalogue results were filtered out or rejected before playback.
- The main Radio Vanya catalogue entry is HTTPS and reports AAC+. The resolver already accepts `audio/*`; generic binary responses are now accepted only when the first bytes match a supported audio signature. The resolver deadline is increased from 9 to 15 seconds.
- No live-radio megabyte/download quota was found. The 100 MiB limit belongs to the separate track-file download path and is not changed.

## Changes

- Added station-name-scoped HTTP allowlists for verified Radio Dacha and Radio Vanya hostnames. Arbitrary HTTP URLs remain rejected.
- Redirects and playlist entries may remain HTTP only on the exact initially approved host. HTTPS-to-HTTP downgrade and redirects to another HTTP host remain rejected.
- Added Android Network Security Config with cleartext disabled by default and enabled only for the explicit radio host allowlist. No global cleartext permission was enabled.
- Applied the station-specific URL policy to Radio Browser parsing, station storage, stream checking, and playback startup.
- Moved the existing bulk-clear button out of the collapsed Tools panel without changing the store-clearing implementation.
- Added `RadioStationPlaybackUrlTest` coverage for approved station hosts, arbitrary HTTP rejection, and Radio Dacha catalogue parsing.

## Validation status

- Static diff scope: 9 files, all directly related to the requested radio playback and bulk-clear work.
- CI and JVM tests: pending on this branch head.
- Huawei Nova 12s real audio playback: pending. In particular, Radio Vanya must still be confirmed on-device; a successful resolver response alone is not proof of audible playback.
- No APK is to be distributed until the exact branch head passes the required GitHub checks.


## Follow-up diagnostics — 2026-12-28

The user's Huawei screenshot for station “Дядя Ваня на даче (18+)” reports `STREAM_RESOLVE_FAILED [SocketException]: Connection reset`; no HTTP status, final URL, or Content-Type was received. This means the failure occurs while the resolver is waiting for the server response, before MediaPlayer receives a resolved stream. The UI redacts full URLs, which hid the endpoint needed to distinguish a dead host, network reset, or endpoint-specific issue.

Narrow diagnostic changes on the PR branch:
- Log each resolver request before waiting for its HTTP response, using scheme plus host/path.
- Wrap response-acquisition IO failures with the endpoint host/path and original exception type/message.
- Keep query parameters out of visible diagnostics.
- Add a unit test for endpoint-label redaction.

No HTTP allowlist, network-security policy, redirect policy, player, station data, or UI layout changes are included in this diagnostic step. A new on-device run is still required to identify the failing endpoint and verify any subsequent playback fix.
