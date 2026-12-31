# راهنمای سریع استفاده (فارسی)

کتابخانه روی دستگاه (on-device) و کاملاً آفلاین کار می‌کند؛ فقط برای دانلود مدل‌ها (در صورت نبود مدل
داخل APK) به شبکه نیاز دارد. حداقل اندروید ۸ (API 26) و ABIهای `arm64-v8a`، `armeabi-v7a` و
`x86_64` پشتیبانی می‌شوند. مجوز `INTERNET` را اگر دانلود مدل لازم است و `RECORD_AUDIO` را برای
ضبط زنده به Manifest برنامه اضافه کنید؛ کتابخانه خودش مجوزی اعلام یا درخواست نمی‌کند.

## ۱) ساخت خروجی‌ها با یک اسکریپت

```bash
./build.sh                         # بیلد کامل: کاتالوگ، نیتیو ۳ ABI، تست‌ها، AAR و نسخه‌های توزیع
./build.sh --skip-tests            # سریع‌تر
./build.sh --skip-bundled          # فقط AAR پایه + تقسیم‌شده بر اساس CPU
./build.sh --skip-native           # استفاده از .soهای موجود
```

خروجی‌ها در `dist/1.1.0/` ساخته می‌شوند و جدول اندازه‌های واقعی در `docs/ARTIFACT_SIZES.md`
به‌روزرسانی می‌شود:

| فایل | توضیح | اندازه |
| --- | --- | --- |
| `tinyasr-android-1.1.0.aar` | یونیورسال، بدون مدل (۳ ABI) | 2.53 MB |
| `tinyasr-android-1.1.0-arm64-v8a.aar` | فقط arm64-v8a | 1.12 MB |
| `tinyasr-android-1.1.0-armeabi-v7a.aar` | فقط armeabi-v7a | 1.01 MB |
| `tinyasr-android-1.1.0-x86_64.aar` | فقط x86_64 | 1.26 MB |
| `tinyasr-android-1.1.0-fa.aar` | مدل فارسی + VAD + tinypar داخل خودش | 41.00 MB |
| `tinyasr-android-1.1.0-en.aar` | مدل انگلیسی (`en-ru-uk`) + VAD + tinypar | 38.58 MB |
| `tinyasr-android-1.1.0-auto-en-fa.aar` | تشخیص خودکار زبان بین فارسی/انگلیسی (TinyLID + هر دو مدل) | 78.28 MB |

AARهای دارای مدل، فایل‌های رسمی `.gz` را در `assets/models/` دارند؛ کتابخانه هنگام `prepare()`
اول آن‌ها را به‌صورت آفلاین (با بررسی SHA-256) نصب می‌کند و بعد سراغ شبکه می‌رود. AAR پایه مدل ندارد
و از Hugging Face (نسخه پین‌شده) دانلود می‌کند یا مدل را از فایل/URL خودتان می‌گیرد.

## ۲) استفاده سریع در کاتلین

```kotlin
val config = TinyAsrConfig(
    language = Language.PERSIAN,
    beamWidth = 4,
    paragraphing = true,
    networkAllowed = false,     // یا مدل را از modelFiles بدهید
    // recognitionMode = RecognitionMode.Accurate برای دقت بیشتر، Fast برای سرعت بیشتر
)
val asr = TinyAsr.create(context, config)
asr.prepare { progress -> /* درصد دانلود/آماده‌سازی */ }
val result = asr.transcribe(audioUri)   // نتیجه: result.text و result.words
println(result.text)
asr.close()
```

تشخیص خودکار زبان:

```kotlin
val asr = TinyAsr.create(context, Language.AUTO)
```

فایل یا URL مدل دلخواه:

```kotlin
// فایل محلی (خام .tzf یا .gz رسمی)
val local = TinyAsr.create(context, TinyAsrConfig(
    language = Language.PERSIAN,
    networkAllowed = false,
    modelFiles = mapOf(
        "fa" to File("/sdcard/Download/fa.tzf"),
        "vad" to File("/sdcard/Download/silero_vad.onnx"),
    ),
))

// دانلود از URL دلخواه (SHA-256 با کاتالوگ بررسی می‌شود)
asr.modelManager.installFromUrl("fa", "https://mirror.example/fa.tzf.gz") { p -> }
```

### سرعت یا دقت بیشتر

TinyASR برای هر زبان فقط یک مدل وزنی دارد (مدل سریع/دقیق جداگانه ندارد)؛ اما می‌توانید با
`recognitionMode` تعادل سرعت/دقت را عوض کنید: `RecognitionMode.Fast` (beam=1 و حالت کم‌مصرف)،
`Balanced` (پیش‌فرض، beam=4) و `Accurate` (beam=8؛ کندتر و دقیق‌تر). `beamWidth` صریح بر پیش‌فرض
اولویت دارد. برای باتری هم `powerMode = PowerMode.LowPower` یا `Automatic` (تشخیص خودکار حالت
ذخیره باتری اندروید) در دسترس است.

## ۳) ضبط زنده (میکروفون)

```kotlin
val asr = TinyAsr.create(context, Language.AUTO)
val session = asr.startListening()
session.events.collect { e ->
    when (e) {
        is AsrEvent.Partial -> showPartial(e.text)
        is AsrEvent.LanguageDetected -> showLanguage(e.language)
        is AsrEvent.Completed -> showFinal(e.result.text)
        is AsrEvent.Error -> showError(e.error)
        else -> Unit
    }
}
// در جای دیگر: session.stop()  (پایان نرم و ارسال Completed)  یا  session.cancel()
```

مجوز `RECORD_AUDIO` را خود برنامه باید بگیرد (مثل نمونه با `ActivityResultContracts.RequestPermission`).
اگر مجوز نباشد `startListening()` خطای `TinyAsrException.PermissionRequired` می‌دهد.

## ۴) فایل صوتی

```kotlin
val result = asr.transcribe(File("/sdcard/Download/audio.wav"))
// Uri اندرویدی یا InputStream هم پشتیبانی می‌شود؛ پسوند/کدک‌های AAC، MP3، Opus، FLAC و ... با
// MediaExtractor/MediaCodec خود دستگاه دیکود می‌شوند.
```

## ۵) تغییر زبان وسط کار، انتخاب هوشمند مدل و باتری

```kotlin
// تغییر زبان کلی موتور (در صورت نبود مدل دانلود/آماده می‌کند)
val info = asr.switchLanguage(Language.ENGLISH)

// تغییر زبان وسط ضبط زنده؛ جملهٔ فعلی Commit می‌شود، مدل عوض می‌شود و ضبط ادامه دارد
val live = asr.startListening()
live.events.collect { e -> if (e is AsrEvent.LanguageChanged) show(e.language) }
live.switchLanguage(Language.PERSIAN)

// پیش‌بررسی وضعیت مدل یک زبان قبل از کار
when (val r = asr.modelManager.resolve(Language.ENGLISH)) {
    is ModelResolution.Ready -> {}
    is ModelResolution.Bundled -> {}
    is ModelResolution.NeedsDownload -> {}
    is ModelResolution.Ambiguous -> {} // با packId یا AmbiguityPolicy.PreferDefault انتخاب کنید
    else -> {}
}
asr.unload()   // آزادکردن مدل از RAM بین استفاده‌ها (باتری/حافظه)
```

اگر برای یک زبان چند مدل نصب باشد، کتابخانه خطای `AmbiguousModel` با فهرست پک‌ها می‌دهد؛ با
`packId` (در کانفیگ یا `TranscribeOptions.packId` / `ListeningOptions.packId` / `switchLanguage`) یکی را
انتخاب کنید یا `ambiguityPolicy = AmbiguityPolicy.PreferDefault` بگذارید. برای باتری، `PowerMode.LowPower`
(یا `Automatic` که در حالت Battery Saver اندروید خودکار LowPower می‌شود) یک ترد و حالت low-CPU را فعال می‌کند.

## ۶) زبان‌ها و مدل‌ها

- کاتالوگ کامل: ۳۸ پک، ۱۰۰ کد زبانی (۹۴ کد یکتا، ۷۳ زبان پایه) +
  `Language.catalog()` یا `asr.modelManager.catalog`.
- زبان‌ها به‌صورت پویا: `Language.of("uz-Cyrl")` یا `Language("fa")`.
- مدل فارسی: پک `fa`؛ انگلیسی: `en-ru-uk`؛ تشخیص خودکار: TinyLID (۷۸ زبان؛ اگر زبان شناسایی‌شده مدل
  ASR نداشته باشد مثل `ca`) خطای صریح `UnsupportedDetectedLanguage` برمی‌گردد.
- تمام استثناها زیرکلاس‌های `TinyAsrException` با کد ثابت (`UNSUPPORTED_LANGUAGE`،
  `MODEL_MISSING`، `PERMISSION_REQUIRED`، …) هستند.

## ۷) مستندات کامل

`README.md`، `docs/API.md`، `docs/HOW_IT_WORKS.md`، `docs/BUILDING.md`،
`docs/MODELS.md`، `docs/LANGUAGES.md`، `docs/TESTING.md`، `docs/ARTIFACT_SIZES.md`،
`docs/PUBLISHING.md`، `docs/VERIFICATION.md`.
