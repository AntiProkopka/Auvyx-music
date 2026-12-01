# Optional NewPipe experiment

This uses the same NewPipe Extractor version as Unison, v0.26.4. The adapter is newly written against the library API, not copied from Unison.

Default review and release builds do not link NewPipe. An explicit local evaluation build can use `-Pauvyx.providerReview -Pauvyx.newPipeExperiment`. The separate CI workflow compiles the experiment without uploading an APK. NewPipe Extractor is GPL-3.0-or-later; do not distribute the linked application until the owner has resolved the applicable licensing obligations. auvyx's existing licensing has not been changed.

The experiment searches the music catalog and connects eligible audio to the existing Media3 path. Playback is limited to public, non-age-restricted, non-live recordings with an explicitly reusable Creative Commons Attribution licence reported by the extractor. If verification or extraction fails, playback fails closed. No offline copying, no paid-access or age-gate bypass. Real playback still needs testing. Spotify is unchanged.
