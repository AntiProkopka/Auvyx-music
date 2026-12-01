# Provider prototype status

Branch: provider-prototype (base functional-v5). This is an isolated review build, not a release.
No changes to main. Spotify is out of scope.

Reference: Unison (GPL-3.0). Its architecture is useful; no upstream implementation or third-party OAuth client credentials have been copied.

- YouTube: authorized Data API catalog adapter. No native audio route, because the documented API does not expose a licensed separate audio stream for this player. An external link is not counted as integrated playback.
- Yandex: catalog adapter and restricted direct full-stream selection, only if an authorized API response explicitly supplies such a stream. The response format has not been validated against a live granted account. No preview or indirect signing fallback.
- VK: catalog adapter and conditional Media3 route, using an unchanged HTTPS media URL supplied by an authorized API. Live full playback not verified.
- Credentials are process-local in the review APK. They must be explicitly granted to auvyx; no shared tokens or client impersonation.
- Native playback, effects, offline, crossfade, queue restoration, and live service behavior must be independently verified before promoting any source to the release. A successful build or fixture test does not prove access to a service.

CI: the first provider-review build compiled but two QueueMemoryTest cases failed because Maven Central returned 429 while fetching the default Robolectric Android 14 SDK. QueueMemoryTest is pinned to SDK 33 to match other tests; all assertions retained. The next full CI run is required to verify the fix.

## Library integration

The review search screen now includes individual provider filters and uses shared track rows for eligible native catalog entries. New search actions save stable provider IDs before using the existing favorites, playlist picker and queue actions. Library views react to session changes, and playlist counts use the same provider visibility. Backup import accepts stable Yandex and VK IDs and rejects temporary media URLs. New regression tests cover mixed playlists, source identity, favorites, history, queue and backup. These are integration paths and fixture tests; live provider access is not established by them. NewPipe is still an optional local compile experiment; no linked APK is published. Crossfade, offline and provider-specific album/artist pages are not implemented for the new sources.
