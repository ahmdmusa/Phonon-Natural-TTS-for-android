# Phonon TTS, embedded checkpoints

This is the upstream engine app with the checkpoints packed inside it, so nothing is downloaded at
runtime, plus mixed Arabic/English routing.

## Changes from upstream

- `ptts-ffi` accepts `model.q4k.gguf` (`Quant::Q4k`) as well as q8 and f32. Upstream's C interface
  listed only q8 and f32, so q4k weights did not load at all.
- `assets/models/<code>/` holds a checkpoint: `config.json`, `tokenizer.json`, `model.q4k.gguf`,
  `default-voice.safetensors` and `voices/*.safetensors`. `assets/models/manifest.json` lists what
  is carried and what to call each voice.
- `Models.kt` copies a checkpoint out of the APK the first time it is used, loads it on demand, and
  frees it once the engine has been idle for 90 s.
- `Splitter.kt` splits text by script, then into clauses: Arabic runs go to the Arabic checkpoint,
  Latin runs to the English one, so a mixed sentence is spoken by both in order. The first piece is
  capped at 60 characters so the first audio comes back sooner.
- `Stretch.kt` is a WSOLA time-stretch for the system speech rate, pitch preserved.
- `SettingsActivity.kt` is built for a screen reader: one control per row, headings, spoken state,
  56 dp touch targets, nothing carried by colour.
- The APK carries only `arm64-v8a`, because that is the only ABI the library is built for.

## Licence

The app code is upstream's, MIT OR Apache-2.0. The checkpoints are **CC BY-NC 4.0**: non-commercial
only. This build is for one person's personal use. Nothing commercial may be built on it.
