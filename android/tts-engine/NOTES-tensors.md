# Tensor layout notes: llama.cpp GGUFs vs what ptts loads

Read from the GGUF key/value tables of `prithivMLmods/gradium-phonon-gguf` (ungated):
`phonon-40m-ar.Q4_K_M.gguf` and `phonon-40m-ar.mmproj-q8_0.gguf`. Parked: the token path avoids
all of this.

## What those files give us for free

- **Tokenizer.** `tokenizer.ggml.model = t5`, with `tokenizer.ggml.tokens`, `.scores` and
  `.token_type` complete. The Arabic tokenizer travels inside the weights file.
- **Config.** `pockettts.block_count` 9, `embedding_length` 512, `feed_forward_length` 2048,
  `attention.head_count` 8, `head_count_kv` 8, `key_length`/`value_length` 64,
  `rope.freq_base` 10000, `layer_norm_epsilon` 1e-5, `context_length` 8192.
  `general.languages = ['ar']`, `general.license = cc-by-nc-4.0`.
- **Voice.** The mmproj holds a tensor group named `voice`.
- **Mimi.** In the mmproj under `clip.gen.audio.*` (`projector_type = pockettts_gen`,
  `model_variant = phonon`, `eos_threshold` 4.0, `flow.time_rms_norm` true).

## What blocks loading them as they are

- The LM uses llama.cpp names: 93 tensors, prefixes `blk`, `token_embd`, `output_norm`.
- The mmproj uses `clip.*` and `a.*`, 123 tensors, in a second file.
- ptts reads one file and looks for `flow_lm.*` and `mimi.*` (confirmed in the official
  `gradium/phonon-31m-en` q4k: 44.8 MB of tensors, `flow_lm` 33.9 MB, `mimi` 10.9 MB).

A converter would rename and reshape about 216 tensors across two files into ptts's layout and
merge them into one GGUF. A wrong mapping loads cleanly and speaks noise, so it needs a synthesis
check, not just a successful load.

## Licence

The checkpoints are Gradium Phonon models, CC BY-NC 4.0: non-commercial use only, and they are
redistributed unchanged. Attribution is shown on the settings screen and in the app's info text,
with a link to https://creativecommons.org/licenses/by-nc/4.0/.
