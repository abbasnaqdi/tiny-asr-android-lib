# TinyASR Android — راهنمای استفاده

این کتابخانه دو موتور روی‌دستگاه را به‌صورت **فقط موتور (engine-only)** در اختیار اپلیکیشن می‌گذارد:

1. **TinyASR** برای تشخیص گفتار چندزبانه (۳۸ پک، ۹۴ کد زبان، ۷۳ زبان پایه + تشخیص زبان خودکار TinyLID).
2. **TinyTranslate** (اختیاری) برای ترجمهٔ متن روی‌دستگاه بین ۸۲ زبان (از جمله فارسی ↔ انگلیسی) با بسته‌های
   ماژولار `.ttpack` و مجوز Apache-2.0.

دانلود، ذخیره‌سازی، بررسی SHA-256 و مدیریت فایل‌ها در کتابخانه انجام نمی‌شود؛ همه در اپلیکیشن نمونه
(`DefaultModelRepository`) است و کتابخانه فقط فایل‌های محلی را از طریق `ModelSource` / `TranslateModelSource`
می‌گیرد. کتابخانه هیچ مجوز اینترنت یا کد شبکه ندارد.

## ۱) فایل‌های آماده (نسخهٔ 1.4.0)

در پوشهٔ `releases/` مخزن:

- APK سمپل: `https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-sample-1.4.0.apk`
- AAR یونیورسال: `https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.4.0.aar`
- JAR کلاس‌ها/کاتالوگ‌ها: `https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.4.0.jar`
- چک‌سام‌ها: `releases/SHA256SUMS`

## ۲) استفاده در کاتلین — تشخیص گفتار

```kotlin
// اپلیکیشن شما فایل‌های محلی را برمی‌گرداند (دانلود/ذخیره‌سازی با خود اپ است)
val source = object : ModelSource {
    override suspend fun resolve(language: Language): ModelFiles? {
        val dir = File(context.filesDir, "models")
        if (language == Language.AUTO) return ModelFiles(
            packId = "tinylid",
            vad = File(dir, "silero_vad.onnx"),
            detector = File(dir, "tinylid.bin"),
        )
        val info = loadTinyAsrCatalog().findLanguage(language.code) ?: return null
        val pack = loadTinyAsrCatalog().pack(info.packId)
        return ModelFiles(
            packId = pack.id,
            asr = File(dir, pack.file),
            vad = File(dir, "silero_vad.onnx"),
            paragraph = File(dir, "tinypar.tpar").takeIf { it.isFile },
        )
    }
}

val asr = TinyAsr.create(
    context,
    TinyAsrConfig(
        language = Language.PERSIAN, // یا Language.AUTO
        modelSource = source,
        recognitionMode = RecognitionMode.Balanced, // Fast / Balanced / Accurate
        paragraphing = true,
        lowCpuMode = false,
    ),
)
asr.prepare { progress -> /* Loading / Ready */ }
val result = asr.transcribe(audioUri) // یا File / InputStream
println(result.text)
asr.close()
```

تشخیص خودکار زبان (`Language.AUTO`) از TinyLID استفاده می‌کند: `resolve(Language.AUTO)` باید فایل‌های
`tinylid.bin` و `silero_vad.onnx` را بدهد و سپس کتابخانه برای زبان تشخیص‌داده‌شده `resolve(detectedLanguage)` را
صدا می‌زند. آستانه‌های تشخیص زنده سریع‌تر/منعطف‌تر شده‌اند (۰٫۵ ثانیه@۰٫۷۲، ۱ ثانیه@۰٫۶۵، ۲ ثانیه@۰٫۶۰ و
۵ ثانیه@۰٫۵۵) و در پایان ضبط هم تشخیص قطعی انجام می‌شود؛ در کیبورد زبان تشخیص‌داده‌شده به‌صورت
`Auto · فارسی` نمایش داده می‌شود و چیدمان فارسی/انگلیسی خودکار عوض می‌شود.

## ۳) استفادهٔ اختیاری از ترجمه (TinyTranslate)

```kotlin
val translatorSource = object : TranslateModelSource {
    override suspend fun resolve(source: Language, target: Language): TranslateFiles? {
        // پنج فایل محلی: core + source + source_in + target + target_out
        val d = File(context.filesDir, "models")
        fun need(id: String) = /** مسیر فایل نصب‌شدهٔ tt_... **/ File(d, id)
        return TranslateFiles(
            core = File(d, "core.ttpack"),
            source = File(d, "${source.code}.ttpack"),
            sourceInput = File(d, "${source.code}_in.ttpack"),
            target = File(d, "${target.code}.ttpack"),
            targetOutput = File(d, "${target.code}_out.ttpack"),
        )
    }
}
val translator = TinyTranslate.create(
    context,
    TranslateConfig(
        sourceLanguage = Language.PERSIAN,
        targetLanguage = Language.ENGLISH,
        modelSource = translatorSource,
    ),
)
val english = translator.translate(result.text) // پیش‌فرض beam=4 (بالاترین دقت)
translator.switchPair(Language.ENGLISH, Language.PERSIAN)
translator.unload()
translator.close()
```

- زبان‌های پشتیبانی‌شده: ۸۲ زبان کاتالوگ TinyTranslate؛ `loadTinyTranslateCatalog()` کاتالوگ ثابت
  (۸۲ زبان، ۲۴۷ دارایی) را برمی‌گرداند.
- هر جهت ترجمه ۵ بسته لازم دارد: `core` + `<src>` + `<src>_in` + `<tgt>` + `<tgt>_out`؛ برای `fa→en` یا
  `en→fa` حدود ۴۴٫۵ مگابایت فشرده و برای هر دو جهت حدود ۵۹ مگابایت.
- گزینه‌های `TranslateOptions`: `beamWidth` (۰/پیش‌فرض ۴، ۱ سریع‌ترین حریصانه، ۲..۸ پرتو)، `isHtml` برای
  حفظ تگ‌های HTML، `ctrlMask` برای جنسیت/رسمی‌بودن/جمع/گویش، `lengthPenalty` و `maxTokensPerChunk`.
- خطاها با همان `TinyAsrException` گزارش می‌شوند: `ModelMissing`، `ModelIncompatible`، `UnsupportedLanguage`،
  `InvalidInput`، `Inference`، `EngineClosed`.

## ۴) دانلود مدل‌ها در اپلیکیشن نمونه

- تشخیص گفتار از مخزن پین‌شدهٔ Hugging Face:
  `https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/`
  (فارسی `fa.tzf.gz`، انگلیسی `en-ru-uk.tzf.gz`، مشترک‌ها `silero_vad.onnx.gz`، `tinylid.bin.gz`،
  `tinypar.tpar.gz`؛ جدول کامل ۳۸ پک در `docs/MODELS.md`).
- ترجمه از مخزن گیت‌هاب TinyTranslate در کامیت پین‌شدهٔ
  `7a5531ca12c0712394664dd7dc9f94d888c9a6c5` (هیچ مخزن Hugging Face برای این مدل وجود ندارد):
  `https://raw.githubusercontent.com/dkaraush/tinytranslate/7a5531ca12c0712394664dd7dc9f94d888c9a6c5/models/`
  شامل `core.ttpack.gz` و برای هر زبان `<lang>.ttpack.gz`، `<lang>_in.ttpack.gz`، `<lang>_out.ttpack.gz`.
  شناسهٔ دارایی‌های ترجمه در اپ با پیشوند `tt_` ذخیره می‌شوند تا با شناسهٔ پک‌های تشخیص گفتار (مثل `fa`)
  تداخل نکنند.
- همهٔ دانلودها تأیید دوگانهٔ SHA-256 (فشرده و خام)، نصب اتمیک، رسید `.meta` با نسخهٔ همان کاتالوگ، ادامهٔ
  دانلود و پشتیبانی asset باندل‌شده (برای گفتار) دارند.

## ۵) اپلیکیشن نمونه، ترجمه و کیبورد Gboard-مانند

- **رابط کاربری کاملاً Jetpack Compose با سبک Gboard/Google Material:** پس‌زمینهٔ روشن/خاکستری تمیز، آبی
  گوگل `#1A73E8` (دارک `#8AB4F8`)، آیکون‌های بزرگ‌تر (۲۴dp در دکمه‌های ۴۸dp)، دکمه‌های قرصی‌شکل، تایپوگرافی
  بزرگ‌تر، شیت‌های سریع سفارشی `FastSheet` با انیمیشن ۱۷۰ میلی‌ثانیه‌ای به‌جای ModalBottomSheet کند. زبان
  رابط انگلیسی (پیش‌فرض) و فارسی (RTL) و تم روشن/تاریک/سیستم همگی ذخیره می‌شوند.
- **ذخیره‌سازی تنظیمات:** همهٔ تنظیمات تشخیص (پاراگراف‌بندی، Low CPU، beam، threads، حالت دقت)، تنظیمات ترجمه
  (فعال/غیرفعال، زبان مقصد)، زبان کیبورد، ردیف اعداد و ترجمهٔ کیبورد (فعال/مقصد) در SharedPreferences ذخیره
  می‌شوند و بعد از بستن/باز کردن یا آپدیت باقی می‌مانند.
- **ترجمهٔ اختیاری در برنامهٔ اصلی:** Settings → **Translate transcripts** (پیش‌فرض خاموش) + انتخاب زبان
  مقصد از بین ۸۲ زبان با جستجو. پس از پایان رونویسی فایل یا ضبط، متن با TinyTranslate (beam 4) ترجمه و در
  کارت ترجمه با دکمهٔ کپی جداگانه نمایش داده می‌شود.
- **کیبورد صوتی TinyASR Voice** (`InputMethodService`، کاملاً Compose):
  1. برنامه → Settings → Voice typing keyboard → **Enable keyboard**.
  2. **Choose keyboard** (یا دکمهٔ انتخاب کیبورد در هر فیلد متنی) و انتخاب TinyASR Voice.
  3. چیدمان Gboard-مانند: کلیدهای بزرگ ۵۰dp، ردیف اعداد ۱ تا ۰ در بالا (پیش‌فرض روشن، قابل تغییر در تنظیمات
     کیبورد و برنامه)، انگلیسی QWERTY با Shift/Caps Lock، چیدمان کامل فارسی، صفحات اعداد و نمادها، Space با
     برچسب زبان، Enter و کلید آبی میکروفون.
  4. **Backspace در حین ضبط هم کار می‌کند:** ضبط فعال/ترجمه را لغو می‌کند، متن composing را نهایی می‌کند و
     حرف را پاک می‌کند؛ نگه‌داشتن Backspace پاک‌کردن پشت‌سرهم را تکرار می‌کند. تایپ دستی، Space و Enter هم
     ضبط فعال را لغو و ویرایش را فوری می‌کنند.
  5. انتخابگر زبان تشخیص گفتار برای **همهٔ ۹۴ کد زبان کاتالوگ + Auto** با جستجو و ذخیره‌سازی.
  6. **ترجمهٔ گفتار:** دکمهٔ ترجمه (`A文`) در نوار ابزار را روشن کنید؛ زبان مقصد به‌صورت پیش‌فرض خودکار
     (مقابل زبان مبدأ: فارسی↔انگلیسی) است و از انتخابگر **همهٔ ۸۲ زبان + خودکار** قابل تغییر و ذخیره است.
     پس از صحبت و توقف، متن ترجمه‌شده (beam 4) در همان فیلد فعال جایگزین متن composing می‌شود. هیچ متن برند
     یا پیش‌نمایش تکراری در کیبورد نمایش داده نمی‌شود.
  7. نوار ابزار شامل وضعیت موقت (در حالت آماده پنهان است)، کپی/پاک‌کردن، زبان صوت، دکمهٔ ترجمه/مقصد،
     تنظیمات کیبورد (ردیف اعداد، ترجمه، زبان/مقصد) و بستن است.
- پیش‌فرض‌ها بهترین حالت‌اند: پاراگراف‌بندی روشن، Low CPU خاموش، حالت متعادل، beam پیش‌فرض، ترجمه beam 4 و
  رشته‌ها خودکار.

## ۶) آزمایش‌ها و محدودیت‌ها

- دستورهای ساخت/تست/پوشش: `docs/BUILDING.md` و `docs/TESTING.md`.
- هدف پوشش ۱۰۰٪ هنوز محقق نشده و شکاف‌ها صادقانه در `docs/TESTING.md` ثبت شده‌اند؛ دروازهٔ رگرسیون پوشش سبز است.
- JitPack برای این مخزن عمومی هنوز ۴۰۱ برمی‌گرداند؛ از فایل‌های مستقیم `releases/` یا Maven لوکال استفاده کنید.
- ARM (`arm64-v8a`, `armeabi-v7a`) کامپایل و با ELF بررسی شده ولی اجرای واقعی روی سخت‌افزار ARM تست نشده؛
  اجرای واقعی روی امولاتور API 34 x86_64 انجام شده است.
