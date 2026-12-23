# Third-party notices

Parakey is built with the following open components. The app repository does not
redistribute model weights; they are downloaded by the user with a checksum
check.

## NVIDIA Parakeet TDT-CTC 110M

- Source: https://huggingface.co/nvidia/parakeet-tdt_ctc-110m
- Licence: Creative Commons Attribution 4.0 International (CC-BY-4.0)
- Use here: English speech-to-text, CTC branch, int8 ONNX.
- The ONNX export is provided by
  [VocaHQ/sherpa-onnx-nemo-parakeet-tdt-ctc-110m-en-int8](https://huggingface.co/VocaHQ/sherpa-onnx-nemo-parakeet-tdt-ctc-110m-en-int8),
  derived from the FP32 export by
  [csukuangfj/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000](https://huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000).
- Changes: dynamic int8 weight quantisation. See the model card for details.

## AOSP LatinIME English dictionary

- Source: https://android.googlesource.com/platform/packages/inputmethods/LatinIME/ (en_US_wordlist.combined.gz)
- Licence: Apache-2.0
- Use: the English word/frequency list bundled as `app/src/main/res/raw/words.txt` after filtering to common words (frequency >= 70), removing fragments and non-word tokens, and deduplicating case. It powers offline suggestions and autocorrect.

## sherpa-onnx

- Source: https://github.com/k2-fsa/sherpa-onnx
- Licence: Apache-2.0
- Component: `sherpa-onnx-2.0.1.aar`, including `libsherpa-onnx-jni.so`, the
  C/C++ APIs and the Kotlin `OfflineRecognizer` wrapper. The unmodified AAR is
  kept in `app/libs/`.

## ONNX Runtime

- Source: https://github.com/microsoft/onnxruntime
- Licence: MIT
- Component: `libonnxruntime.so` bundled inside the sherpa-onnx AAR.

```
MIT License

Copyright (c) Microsoft Corporation

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Android SDK

- Android platform APIs and build tools are used under the Android SDK licence.

## English next-word frequencies

- Derived from the [Tatoeba English CC0 export](https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences_CC0.tsv.bz2) dated 2026-12-12, CC0 1.0.
- Source SHA-256: 5f618742ccf2485934b2f56573d6b4f61bc7a6ccc6e87e0c12ddb6a47f554cfa
- Rebuild with `python3 scripts/build-phrases.py /path/to/eng_sentences_CC0.tsv.bz2`.

The 8-bit next-word model in `app/src/main/res/raw/nextword.bin` uses the same
CC0 export and the LatinIME vocabulary above. To rebuild it from the project
root with PyTorch and NumPy, run
`python3 scripts/train-keyboard.py /path/to/eng_sentences_CC0.tsv.bz2`.
The Android app evaluates the model in Kotlin and does not bundle PyTorch.

## Additional LatinIME dictionaries

The optional Spanish, French, German and Brazilian Portuguese suggestion lists
come from [Android LatinIME dictionaries](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/dictionaries/)
under Apache-2.0. The source files are `es_wordlist.combined.gz`,
`fr_wordlist.combined.gz`, `de_wordlist.combined.gz` and
`pt_BR_wordlist.combined.gz`. To rebuild the filtered lists and accent-insensitive
keys, run `python3 scripts/languages.py /path/to/dictionaries`.

The spelling candidate index is an independent Kotlin implementation of
the symmetric delete approach described by [SymSpell](https://github.com/wolfgarbe/SymSpell).
No SymSpell code or dictionaries are bundled.

## Figtree

- Source: https://github.com/erikdkennedy/figtree
- Copyright 2022 The Figtree Project Authors
- Licence: SIL Open Font License 1.1 (https://openfontlicense.org)
- Use: the lettering on the keys and in the app. `app/src/main/res/font/parakey_text.ttf`
  and `parakey_medium.ttf` are two fixed weights (420 and 580) made from the
  variable font and trimmed to the characters the app needs.
