# Languages

Verified catalog derived from the 38 runtime model files at upstream commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` and pinned Hugging Face revision `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239` (see `tools/build_catalog.py`).

## Summary

- **38 ASR model packs**: 26 Zapformer (TZF7, `arch=1`, 320 ms chunks) and 12 Zipformer (11 TZF3–TZF6 plus `ar` TZF7, 320/640 ms chunks).
- **100 pack-language codes**, **94 distinct codes**, **73 base languages**.
- **TinyLID**: 79 output classes = 78 language codes + `other`; 74 codes map onto ASR variants; **4 LID-only languages have no ASR model: `ca`, `ne`, `sw`, `tl`**.
- Script/variant codes: `ar` + 11 dialects (`ar-EG`, `ar-Levantine`, `ar-Gulf`, `ar-IQ`, `ar-MA`, `ar-DZ`, `ar-TN`, `ar-LY`, `ar-SD`, `ar-YE`, `ar-MR`), `no-Bokmål`, `no-Nynorsk`, `sr` (Cyrillic), `sr_latn` (Latin), `uz-Latn`, `uz-Latin-Russian`, `uz-Cyrl`, `hi`, `hi-Deva`, `mr`, `mr-Deva`, `ja`, `ja-Hira`, `ja-Kana`, `zh-Hans`, `zh-Hant`, `ku-Kurmanji`, `ku-Sorani`.
- Shared codes: `en` appears in 5 packs; canonical default `en → en-ru-uk` (matches the published benchmark and official web demo). `fa` appears in `fa` and `en-fa` → default `fa`; `bn` appears in `bn` and `gu-bn-pa-si-or-as` → default `bn`. Advanced `packId` selects any specific pack.
- **Translation (optional, TinyTranslate):** 82 languages / 247 modular assets pinned to TinyTranslate commit `7a5531ca12c0712394664dd7dc9f94d888c9a6c5`, including `fa`/`fa-IR`, `en`/`en-US`/`en-GB`/`en-AU`/`en-CA`, `ar` + variants, `zh` + variants, `ru`, `uk`, `de`, `fr`, `es`, `tr`, `ja`, `ko`, `hi`, `ur`, and 60+ more. See `catalog/tinytranslate-catalog.json` and `docs/MODELS.md`; `fa↔en` is verified end-to-end on host + Android emulator.
- LID → ASR mapping: `ckb → ku-Sorani`, `kmr → ku-Kurmanji`, `no → no-Bokmål`, `zh → zh-Hans`, `uz → uz-Latn`; identity otherwise. LID cannot distinguish script variants; pick them explicitly.

## Verified real-inference validation (FLEURS, CC BY 4.0)

| Language | Pack | Result | LID |
| --- | --- | --- | --- |
| Persian `fa` | `fa` | «این سند بر اساس این درز اطلاعاتی است و به اختلاف مرزی مربوط می‌شود که در آن فلسطین خواستار» | fa 0.976 |
| English `en` | `en-ru-uk` | "However, due to the slow communication channels. Styles in the West could lag behind by 25 to 30 years." | en 0.929 |
| Chinese `zh-Hans` | `zh` | "这并不是告别，这是一个篇章的结束，也是新篇章的开始。" | zh 0.970 |
| Chinese `zh-Hant` | `zh` | "這並不是告別，這是一個篇章的結束，也是新篇章的開始。" | (variant) |
| Japanese `ja` | `ja` | "インターネットで敵対的環境構成について検索すると、おそらく現地企業の住所が出てくるでしょう。" | ja 0.984 |
| German `de` | `fr-de` | "Für die besten Aussichten auf Hongkong sollten sie die Insel verlassen und …" (clip truncated at 10 s) | de 0.595 |
| Arabic `ar` | `ar` | "تشكلت في المحيط الأطلسي ليوم عاشر عاصفة مسماة لموسم الأعاصير الأطلسية، العاصفة شبه الاستوائية جيري." | ar 0.934 |
| Hindi `hi` | `hi-mr-ur` | "कुछ अणुओं में अस्थिर केंद्रक होता है जिसका मतलब यह है कि उनमें थोड़े या बिना किसी झटके से टूटने की प्रवृत्ति होती है." | hi 0.960 |

Device validation also transcribes Persian and English (via LID) with the packaged x86_64 AAR on Android 14. The remaining packs are structurally validated (header parse, language/rules extraction, sizes and SHA-256; catalog/HF check), but were not all natively loaded/inferred here; `tools/fetch_test_assets.py` + `MultilingualHostTest` can validate any fetched pack on the host.

## Packs

| Pack | Codes | Format / arch | Chunk | Gzip MB | Raw MB |
| --- | --- | --- | --- | --- | --- |
| `am` | am | TZF7 zapformer | 320 ms | 36.73 | 41.18 |
| `ar` | ar, ar-EG, ar-Levantine, ar-Gulf, ar-IQ, ar-MA, ar-DZ, ar-TN, ar-LY, ar-SD, ar-YE, ar-MR | TZF7 zipformer | 640 ms | 31.29 | 47.73 |
| `be` | be | TZF7 zapformer | 320 ms | 36.77 | 41.18 |
| `bg-sr-hr-bs-sl-mk` | bg, sr, sr_latn, hr, bs, sl, mk | TZF7 zapformer | 320 ms | 36.79 | 41.18 |
| `bn` | bn | TZF7 zapformer | 320 ms | 35.83 | 40.12 |
| `el` | el | TZF7 zapformer | 320 ms | 35.85 | 40.11 |
| `en-es-it-pt` | en, es, it, pt | TZF3 zipformer | 320 ms | 32.20 | 36.92 |
| `en-fa` | en, fa | TZF3 zipformer | 320 ms | 30.11 | 34.62 |
| `en-km` | en, km | TZF3 zipformer | 320 ms | 30.13 | 34.62 |
| `en-ru-uk` | en, ru, uk | TZF3 zipformer | 320 ms | 33.40 | 38.26 |
| `fa` | fa | TZF7 zapformer | 320 ms | 35.82 | 40.11 |
| `fr-de` | fr, de | TZF5 zipformer | 640 ms | 32.27 | 37.01 |
| `gu-bn-pa-si-or-as` | gu, bn, pa, si, or, as | TZF7 zapformer | 320 ms | 38.29 | 42.79 |
| `he` | he | TZF7 zapformer | 320 ms | 37.80 | 42.25 |
| `hi-mr-ur` | hi, hi-Deva, mr, mr-Deva, ur | TZF6 zipformer | 640 ms | 31.85 | 42.92 |
| `hu-fi-et` | hu, fi, et | TZF7 zapformer | 320 ms | 37.77 | 42.24 |
| `id-ms` | id, ms | TZF4 zipformer | 640 ms | 31.31 | 37.02 |
| `ja` | ja, ja-Hira, ja-Kana | TZF7 zapformer | 320 ms | 38.76 | 43.30 |
| `ka-hy` | ka, hy | TZF7 zapformer | 320 ms | 36.81 | 41.18 |
| `kk-ky` | kk, ky | TZF7 zapformer | 320 ms | 37.77 | 42.25 |
| `ko` | ko | TZF7 zapformer | 320 ms | 37.77 | 42.24 |
| `ku` | ku-Kurmanji, ku-Sorani | TZF7 zapformer | 320 ms | 36.79 | 41.18 |
| `lt-lv` | lt, lv | TZF7 zapformer | 320 ms | 36.81 | 41.18 |
| `mn` | mn | TZF7 zapformer | 320 ms | 36.72 | 41.18 |
| `my` | my | TZF7 zapformer | 320 ms | 35.84 | 40.12 |
| `nl-sv-no-da-is-af` | nl, sv, no-Bokmål, no-Nynorsk, da, is, af | TZF7 zapformer | 320 ms | 38.28 | 42.77 |
| `pl-cs-sk` | pl, cs, sk | TZF6 zipformer | 640 ms | 31.81 | 39.70 |
| `ro-sq` | ro, sq | TZF7 zapformer | 320 ms | 36.81 | 41.18 |
| `ta-te-kn-ml` | ta, te, kn, ml | TZF7 zapformer | 320 ms | 38.75 | 43.32 |
| `tg` | tg | TZF7 zapformer | 320 ms | 36.74 | 41.18 |
| `th-lo` | th, lo | TZF7 zapformer | 320 ms | 36.80 | 41.18 |
| `tk` | tk | TZF7 zapformer | 320 ms | 36.78 | 41.18 |
| `tr-az` | tr, az | TZF4 zipformer | 640 ms | 31.31 | 37.02 |
| `tt-ba` | tt, ba | TZF7 zapformer | 320 ms | 37.75 | 42.25 |
| `uz` | en, uz-Latn, uz-Latin-Russian, uz-Cyrl | TZF3 zipformer | 320 ms | 34.19 | 39.15 |
| `vi` | vi | TZF7 zapformer | 320 ms | 36.79 | 41.18 |
| `yue` | yue | TZF7 zapformer | 320 ms | 39.73 | 44.36 |
| `zh` | zh-Hans, zh-Hant | TZF6 zipformer | 640 ms | 37.25 | 49.85 |

## Complete language table (94 canonical entries)

| Code | BCP-47 | Native name | Display name | Script | Pack | Units |
| --- | --- | --- | --- | --- | --- | --- |
| `am` | `am` | አማርኛ | Amharic | Ethi | `am` | word |
| `ar` | `ar` | العربية | Arabic | Arab | `ar` | word |
| `ar-EG` | `ar-EG` | العربية (مصر) | Arabic (Egyptian) | Arab | `ar` | word |
| `ar-Levantine` | `ar-Levantine` | العربية (الشام) | Arabic (Levantine) | Arab | `ar` | word |
| `ar-Gulf` | `ar-Gulf` | العربية (الخليج) | Arabic (Gulf) | Arab | `ar` | word |
| `ar-IQ` | `ar-IQ` | العربية (العراق) | Arabic (Iraqi) | Arab | `ar` | word |
| `ar-MA` | `ar-MA` | العربية (المغرب) | Arabic (Moroccan) | Arab | `ar` | word |
| `ar-DZ` | `ar-DZ` | العربية (الجزائر) | Arabic (Algerian) | Arab | `ar` | word |
| `ar-TN` | `ar-TN` | العربية (تونس) | Arabic (Tunisian) | Arab | `ar` | word |
| `ar-LY` | `ar-LY` | العربية (ليبيا) | Arabic (Libyan) | Arab | `ar` | word |
| `ar-SD` | `ar-SD` | العربية (السودان) | Arabic (Sudanese) | Arab | `ar` | word |
| `ar-YE` | `ar-YE` | العربية (اليمن) | Arabic (Yemeni) | Arab | `ar` | word |
| `ar-MR` | `ar-MR` | العربية (موريتانيا) | Arabic (Mauritanian) | Arab | `ar` | word |
| `be` | `be` | Беларуская | Belarusian | Cyrl | `be` | word |
| `bg` | `bg` | Български | Bulgarian | Cyrl | `bg-sr-hr-bs-sl-mk` | word |
| `sr` | `sr` | Српски | Serbian | Cyrl | `bg-sr-hr-bs-sl-mk` | word |
| `sr_latn` | `sr-Latn` | Srpski (latinica) | Serbian (Latin) | Latn | `bg-sr-hr-bs-sl-mk` | word |
| `hr` | `hr` | Hrvatski | Croatian | Latn | `bg-sr-hr-bs-sl-mk` | word |
| `bs` | `bs` | Bosanski | Bosnian | Latn | `bg-sr-hr-bs-sl-mk` | word |
| `sl` | `sl` | Slovenščina | Slovenian | Latn | `bg-sr-hr-bs-sl-mk` | word |
| `mk` | `mk` | Македонски | Macedonian | Cyrl | `bg-sr-hr-bs-sl-mk` | word |
| `bn` | `bn` | বাংলা | Bengali | Beng | `bn` | word |
| `el` | `el` | Ελληνικά | Greek | Grek | `el` | word |
| `en` | `en` | English | English | Latn | `en-ru-uk` | word |
| `es` | `es` | Español | Spanish | Latn | `en-es-it-pt` | word |
| `it` | `it` | Italiano | Italian | Latn | `en-es-it-pt` | word |
| `pt` | `pt` | Português | Portuguese | Latn | `en-es-it-pt` | word |
| `fa` | `fa` | فارسی | Persian | Arab | `fa` | word |
| `km` | `km` | ខ្មែរ | Khmer | Khmr | `en-km` | khmer |
| `ru` | `ru` | Русский | Russian | Cyrl | `en-ru-uk` | word |
| `uk` | `uk` | Українська | Ukrainian | Cyrl | `en-ru-uk` | word |
| `fr` | `fr` | Français | French | Latn | `fr-de` | word |
| `de` | `de` | Deutsch | German | Latn | `fr-de` | word |
| `gu` | `gu` | ગુજરાતી | Gujarati | Gujr | `gu-bn-pa-si-or-as` | word |
| `pa` | `pa` | ਪੰਜਾਬੀ | Punjabi | Guru | `gu-bn-pa-si-or-as` | word |
| `si` | `si` | සිංහල | Sinhala | Sinh | `gu-bn-pa-si-or-as` | word |
| `or` | `or` | ଓଡ଼ିଆ | Odia | Orya | `gu-bn-pa-si-or-as` | word |
| `as` | `as` | অসমীয়া | Assamese | Beng | `gu-bn-pa-si-or-as` | word |
| `he` | `he` | עברית | Hebrew | Hebr | `he` | word |
| `hi` | `hi` | हिन्दी | Hindi | Deva | `hi-mr-ur` | word |
| `hi-Deva` | `hi-Deva` | हिन्दी (केवल देवनागरी) | Hindi (Devanagari only) | Deva | `hi-mr-ur` | word |
| `mr` | `mr` | मराठी | Marathi | Deva | `hi-mr-ur` | word |
| `mr-Deva` | `mr-Deva` | मराठी (केवल देवनागरी) | Marathi (Devanagari only) | Deva | `hi-mr-ur` | word |
| `ur` | `ur` | اردو | Urdu | Arab | `hi-mr-ur` | word |
| `hu` | `hu` | Magyar | Hungarian | Latn | `hu-fi-et` | word |
| `fi` | `fi` | Suomi | Finnish | Latn | `hu-fi-et` | word |
| `et` | `et` | Eesti | Estonian | Latn | `hu-fi-et` | word |
| `id` | `id` | Bahasa Indonesia | Indonesian | Latn | `id-ms` | word |
| `ms` | `ms` | Bahasa Melayu | Malay | Latn | `id-ms` | word |
| `ja` | `ja` | 日本語 | Japanese | Jpan | `ja` | word |
| `ja-Hira` | `ja-Hira` | 日本語 (ひらがな) | Japanese (Hiragana) | Hira | `ja` | word |
| `ja-Kana` | `ja-Kana` | 日本語 (カタカナ) | Japanese (Katakana) | Kana | `ja` | word |
| `ka` | `ka` | ქართული | Georgian | Geor | `ka-hy` | word |
| `hy` | `hy` | Հայերեն | Armenian | Armn | `ka-hy` | word |
| `kk` | `kk` | Қазақша | Kazakh | Cyrl | `kk-ky` | word |
| `ky` | `ky` | Кыргызча | Kyrgyz | Cyrl | `kk-ky` | word |
| `ko` | `ko` | 한국어 | Korean | Hang | `ko` | char |
| `ku-Kurmanji` | `kmr` | Kurdî (Kurmancî) | Kurdish (Kurmanji) | Latn | `ku` | word |
| `ku-Sorani` | `ckb` | کوردی (سۆرانی) | Kurdish (Sorani) | Arab | `ku` | word |
| `lt` | `lt` | Lietuvių | Lithuanian | Latn | `lt-lv` | word |
| `lv` | `lv` | Latviešu | Latvian | Latn | `lt-lv` | word |
| `mn` | `mn` | Монгол | Mongolian | Cyrl | `mn` | word |
| `my` | `my` | မြန်မာ | Burmese | Mymr | `my` | word |
| `nl` | `nl` | Nederlands | Dutch | Latn | `nl-sv-no-da-is-af` | word |
| `sv` | `sv` | Svenska | Swedish | Latn | `nl-sv-no-da-is-af` | word |
| `no-Bokmål` | `nb` | Norsk (bokmål) | Norwegian (Bokmål) | Latn | `nl-sv-no-da-is-af` | word |
| `no-Nynorsk` | `nn` | Norsk (nynorsk) | Norwegian (Nynorsk) | Latn | `nl-sv-no-da-is-af` | word |
| `da` | `da` | Dansk | Danish | Latn | `nl-sv-no-da-is-af` | word |
| `is` | `is` | Íslenska | Icelandic | Latn | `nl-sv-no-da-is-af` | word |
| `af` | `af` | Afrikaans | Afrikaans | Latn | `nl-sv-no-da-is-af` | word |
| `pl` | `pl` | Polski | Polish | Latn | `pl-cs-sk` | word |
| `cs` | `cs` | Čeština | Czech | Latn | `pl-cs-sk` | word |
| `sk` | `sk` | Slovenčina | Slovak | Latn | `pl-cs-sk` | word |
| `ro` | `ro` | Română | Romanian | Latn | `ro-sq` | word |
| `sq` | `sq` | Shqip | Albanian | Latn | `ro-sq` | word |
| `ta` | `ta` | தமிழ் | Tamil | Taml | `ta-te-kn-ml` | word |
| `te` | `te` | తెలుగు | Telugu | Telu | `ta-te-kn-ml` | word |
| `kn` | `kn` | ಕನ್ನಡ | Kannada | Knda | `ta-te-kn-ml` | word |
| `ml` | `ml` | മലയാളം | Malayalam | Mlym | `ta-te-kn-ml` | word |
| `tg` | `tg` | Тоҷикӣ | Tajik | Cyrl | `tg` | word |
| `th` | `th` | ไทย | Thai | Thai | `th-lo` | word |
| `lo` | `lo` | ລາວ | Lao | Laoo | `th-lo` | word |
| `tk` | `tk` | Türkmençe | Turkmen | Latn | `tk` | word |
| `tr` | `tr` | Türkçe | Turkish | Latn | `tr-az` | word |
| `az` | `az` | Azərbaycan dili | Azerbaijani | Latn | `tr-az` | word |
| `tt` | `tt` | Татарча | Tatar | Cyrl | `tt-ba` | word |
| `ba` | `ba` | Башҡортса | Bashkir | Cyrl | `tt-ba` | word |
| `uz-Latn` | `uz-Latn` | Oʻzbekcha (lotin) | Uzbek (Latin) | Latn | `uz` | word |
| `uz-Latin-Russian` | `uz-Latn-x-mixed` | Oʻzbekcha (aralash) | Uzbek (Mixed Latin–Russian) | Latn | `uz` | word |
| `uz-Cyrl` | `uz-Cyrl` | Ўзбекча (кирилл) | Uzbek (Cyrillic) | Cyrl | `uz` | word |
| `vi` | `vi` | Tiếng Việt | Vietnamese | Latn | `vi` | word |
| `yue` | `yue` | 廣東話 | Cantonese | Hant | `yue` | word |
| `zh-Hans` | `zh-Hans` | 中文 (简体) | Chinese (Simplified) | Hans | `zh` | char |
| `zh-Hant` | `zh-Hant` | 中文 (繁體) | Chinese (Traditional) | Hant | `zh` | char |

Shared-code entries not shown above (selectable with `packId`): `en` in `en-es-it-pt`, `en-fa`, `en-km`, `uz`; `fa` in `en-fa`; `bn` in `gu-bn-pa-si-or-as`.

## TinyLID classes (79)

Supported by ASR: `af`, `am`, `ar`, `as`, `az`, `ba`, `be`, `bg`, `bn`, `bs`, `ckb`, `cs`, `da`, `de`, `el`, `en`, `es`, `et`, `fa`, `fi`, `fr`, `gu`, `he`, `hi`, `hr`, `hu`, `hy`, `id`, `is`, `it`, `ja`, `ka`, `kk`, `km`, `kmr`, `kn`, `ko`, `ky`, `lo`, `lt`, `lv`, `mk`, `ml`, `mn`, `mr`, `ms`, `my`, `nl`, `no`, `or`, `pa`, `pl`, `pt`, `ro`, `ru`, `si`, `sk`, `sl`, `sq`, `sr`, `sv`, `ta`, `te`, `tg`, `th`, `tk`, `tr`, `tt`, `uk`, `ur`, `uz`, `vi`, `yue`, `zh`.

LID-only (explicit `UnsupportedDetectedLanguage`): `ca`, `ne`, `sw`, `tl`, plus `other`.

Special mappings: `ckb → ku-Sorani`, `kmr → ku-Kurmanji`, `no → no-Bokmål`, `uz → uz-Latn`, `zh → zh-Hans`.
