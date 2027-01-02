# Third-party notices

## TinyASR

Copyright (c) TinyASR contributors. Licensed under GNU GPL v3.0 or later.
https://github.com/dkaraush/tinyasr

Vendored source: `third_party/tinyasr`, pinned at upstream commit
`39021c5372df3d311c9968583c60331e03ab097b` (2026-12-23) — see
`third_party/tinyasr.UPSTREAM` for machine-readable provenance. The prebuilt static
archives under `app/src/main/cpp/tinyasr/` are checked against
`third_party/tinyasr/SHA256SUMS`.

The bundled quantized models are from:
https://huggingface.co/TelegramMessenger/TinyASR

The bundled language pack `app/src/main/assets/models/en-ru-uk.tzf.gz` (sha256
`5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53`, matching its
`models.json` entry) and the bundled 700 KB punctuation/paragraph model
`app/src/main/assets/models/tinypar.tpar.gz` (sha256
`cc84c450dd4e4fd84932e09f1e4154cced22ce2026a2e949d26ceeca072a4d50`) are redistributed
unmodified under the same GPL-3.0-or-later terms.

Models were trained primarily on YODAS v3 (ESPnet, CC BY 3.0). See the dataset
card for per-source attribution.

## Silero VAD

Copyright (c) 2020-present Silero Team. Silero VAD is licensed under the MIT License;
the full text is vendored at `third_party/silero-vad/LICENSE` and included in source and
binary distributions.
https://github.com/snakers4/silero-vad

The bundled `app/src/main/assets/models/silero_vad.onnx.gz` (sha256
`4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13`) is the Silero VAD
model consumed by TinyASR.

## Instrument Serif

Instrument Serif is licensed under the SIL Open Font License 1.1.
https://github.com/Instrument/instrument-serif

See `third_party/instrument-serif/OFL.txt` for the full license text.

## Inter

Inter is licensed under the SIL Open Font License 1.1.
https://github.com/rsms/inter

See `third_party/inter/LICENSE.txt` for the full license text.

## makes-sense keyboard-36kb

`app/src/main/assets/autocorrect/student.bin` (36 KB packed model) and
`words.txt` come from https://huggingface.co/makes-sense/keyboard-36kb and
https://github.com/narasim-teja/makes-sense, licensed under the Apache License 2.0.
The Kotlin inference and word-fix rules under `app.murmur.voice.autocorrect` are a
port of that project's reference engine (`firmware/engine/model.c`,
`student/predict.py`). See `third_party/makes-sense/LICENSE` for the full license.

## AndroidX, Jetpack Compose, Kotlin, OkHttp

These components retain their respective Apache-2.0 and MIT licenses.
