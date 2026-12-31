# TinyASR Model Files and Download URLs

All model files are downloaded by the **sample app** (`DefaultModelRepository` in the sample module), not by the library. The library only receives local `File` paths through `ModelSource`/`ModelFiles`.

- Pinned upstream repository: `https://github.com/dkaraush/tinyasr` @ `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`
- Pinned model repository: `TelegramMessenger/TinyASR` @ `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239`
- Base URL: `https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/`
- Every download is verified twice: SHA-256 of the `.gz` and SHA-256 + size of the decompressed runtime file.

## Shared components

| Asset | Runtime file | Download URL | Raw size |
| --- | --- | --- | --- |
| `vad` | `silero_vad.onnx` | [silero_vad.onnx.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/silero_vad.onnx.gz) | 2,204,103 |
| `tinylid` | `tinylid.bin` | [tinylid.bin.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tinylid.bin.gz) | 4,443,098 |
| `tinypar` | `tinypar.tpar` | [tinypar.tpar.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tinypar.tpar.gz) | 809,036 |

## Language / model packs

| Pack | Languages | Runtime file | Download URL | Raw size |
| --- | --- | --- | --- | --- |
| `am` | am | `am.tzf` | [am.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/am.tzf.gz) | 41,182,851 |
| `ar` | ar, ar-EG, ar-Levantine, ar-Gulf, ar-IQ, ar-MA, ar-DZ, ar-TN, ar-LY, ar-SD, ar-YE, ar-MR | `ar.tzf` | [ar.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/ar.tzf.gz) | 47,732,701 |
| `be` | be | `be.tzf` | [be.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/be.tzf.gz) | 41,182,431 |
| `bg-sr-hr-bs-sl-mk` | bg, sr, sr_latn, hr, bs, sl, mk | `bg-sr-hr-bs-sl-mk.tzf` | [bg-sr-hr-bs-sl-mk.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/bg-sr-hr-bs-sl-mk.tzf.gz) | 41,178,617 |
| `bn` | bn | `bn.tzf` | [bn.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/bn.tzf.gz) | 40,115,488 |
| `el` | el | `el.tzf` | [el.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/el.tzf.gz) | 40,113,843 |
| `en-es-it-pt` | en, es, it, pt | `en-es-it-pt.tzf` | [en-es-it-pt.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-es-it-pt.tzf.gz) | 36,923,569 |
| `en-fa` | en, fa | `en-fa.tzf` | [en-fa.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-fa.tzf.gz) | 34,619,127 |
| `en-km` | en, km | `en-km.tzf` | [en-km.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-km.tzf.gz) | 34,618,350 |
| `en-ru-uk` | en, ru, uk | `en-ru-uk.tzf` | [en-ru-uk.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-ru-uk.tzf.gz) | 38,257,705 |
| `fa` | fa | `fa.tzf` | [fa.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/fa.tzf.gz) | 40,114,515 |
| `fr-de` | fr, de | `fr-de.tzf` | [fr-de.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/fr-de.tzf.gz) | 37,013,290 |
| `gu-bn-pa-si-or-as` | gu, bn, pa, si, or, as | `gu-bn-pa-si-or-as.tzf` | [gu-bn-pa-si-or-as.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/gu-bn-pa-si-or-as.tzf.gz) | 42,788,832 |
| `he` | he | `he.tzf` | [he.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/he.tzf.gz) | 42,249,722 |
| `hi-mr-ur` | hi, hi-Deva, mr, mr-Deva, ur | `hi-mr-ur.tzf` | [hi-mr-ur.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/hi-mr-ur.tzf.gz) | 42,916,681 |
| `hu-fi-et` | hu, fi, et | `hu-fi-et.tzf` | [hu-fi-et.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/hu-fi-et.tzf.gz) | 42,240,304 |
| `id-ms` | id, ms | `id-ms.tzf` | [id-ms.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/id-ms.tzf.gz) | 37,020,915 |
| `ja` | ja, ja-Hira, ja-Kana | `ja.tzf` | [ja.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/ja.tzf.gz) | 43,302,166 |
| `ka-hy` | ka, hy | `ka-hy.tzf` | [ka-hy.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/ka-hy.tzf.gz) | 41,183,471 |
| `kk-ky` | kk, ky | `kk-ky.tzf` | [kk-ky.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/kk-ky.tzf.gz) | 42,249,763 |
| `ko` | ko | `ko.tzf` | [ko.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/ko.tzf.gz) | 42,241,406 |
| `ku` | ku-Kurmanji, ku-Sorani | `ku.tzf` | [ku.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/ku.tzf.gz) | 41,178,347 |
| `lt-lv` | lt, lv | `lt-lv.tzf` | [lt-lv.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/lt-lv.tzf.gz) | 41,175,992 |
| `mn` | mn | `mn.tzf` | [mn.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/mn.tzf.gz) | 41,184,009 |
| `my` | my | `my.tzf` | [my.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/my.tzf.gz) | 40,117,529 |
| `nl-sv-no-da-is-af` | nl, sv, no-Bokmål, no-Nynorsk, da, is, af | `nl-sv-no-da-is-af.tzf` | [nl-sv-no-da-is-af.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/nl-sv-no-da-is-af.tzf.gz) | 42,774,575 |
| `pl-cs-sk` | pl, cs, sk | `pl-cs-sk.tzf` | [pl-cs-sk.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/pl-cs-sk.tzf.gz) | 39,697,123 |
| `ro-sq` | ro, sq | `ro-sq.tzf` | [ro-sq.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/ro-sq.tzf.gz) | 41,175,750 |
| `ta-te-kn-ml` | ta, te, kn, ml | `ta-te-kn-ml.tzf` | [ta-te-kn-ml.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/ta-te-kn-ml.tzf.gz) | 43,324,246 |
| `tg` | tg | `tg.tzf` | [tg.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tg.tzf.gz) | 41,182,427 |
| `th-lo` | th, lo | `th-lo.tzf` | [th-lo.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/th-lo.tzf.gz) | 41,183,271 |
| `tk` | tk | `tk.tzf` | [tk.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tk.tzf.gz) | 41,178,490 |
| `tr-az` | tr, az | `tr-az.tzf` | [tr-az.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tr-az.tzf.gz) | 37,020,527 |
| `tt-ba` | tt, ba | `tt-ba.tzf` | [tt-ba.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tt-ba.tzf.gz) | 42,248,672 |
| `uz` | en, uz-Latn, uz-Latin-Russian, uz-Cyrl | `uz.tzf` | [uz.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/uz.tzf.gz) | 39,151,265 |
| `vi` | vi | `vi.tzf` | [vi.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/vi.tzf.gz) | 41,179,177 |
| `yue` | yue | `yue.tzf` | [yue.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/yue.tzf.gz) | 44,359,429 |
| `zh` | zh-Hans, zh-Hant | `zh.tzf` | [zh.tzf.gz](https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/zh.tzf.gz) | 49,852,403 |

Examples: Persian `fa.tzf.gz` = https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/fa.tzf.gz · English `en-ru-uk.tzf.gz` = https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/en-ru-uk.tzf.gz · VAD `silero_vad.onnx.gz` = https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/silero_vad.onnx.gz · LID `tinylid.bin.gz` = https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tinylid.bin.gz · paragraph `tinypar.tpar.gz` = https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/tinypar.tpar.gz

## Where downloads are stored (sample app)

- Default directory: `context.filesDir / "models"` (private app storage).
- Installed files are written atomically with `.meta` receipts in `modelDirectory`.
- Requests are resumed with HTTP `Range`, deduplicated per asset, and checked for free space (8 MiB slack).
- Bundled AAR variants ship the official `.gz` files in `assets/models/`; the sample repository installs them offline with the same SHA-256 checks before trying the network.
- The library module contains **no downloader, no storage manager and no network permission**; see `docs/ARCHITECTURE.md`.
