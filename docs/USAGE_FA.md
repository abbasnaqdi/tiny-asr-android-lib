# TinyASR Android — راهنمای استفاده

این کتابخانه فقط پوستهٔ اندرویدی موتور TinyASR است: صدا یا مسیر فایل‌های مدل را می‌گیرد، روی دستگاه رونویسی زنده/فایل انجام می‌دهد و نتیجه را برمی‌گرداند. **دانلود، ذخیره‌سازی و مدیریت مدل‌ها در خود کتابخانه انجام نمی‌شود**؛ این کار در اپلیکیشن نمونه (`DefaultModelRepository`) انجام می‌شود و اپلیکیشن فایل‌های محلی را از طریق `ModelSource` به کتابخانه می‌دهد.

## ۱) فایل‌های آماده

در پوشهٔ `releases/` مخزن:

- APK سمپل: `https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-sample-1.3.0.apk`
- AAR یونیورسال: `https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.3.0.aar`
- JAR کلاس‌ها/کاتالوگ: `https://github.com/abbasnaqdi/tiny-asr-android-lib/raw/main/releases/tinyasr-android-1.3.0.jar`
- چک‌سام‌ها: `releases/SHA256SUMS`

## ۲) استفاده در کاتلین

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
        language = Language.PERSIAN,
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

تشخیص خودکار زبان (`Language.AUTO`) از TinyLID استفاده می‌کند: `resolve(Language.AUTO)` باید فایل‌های `tinylid.bin` و `silero_vad.onnx` را بدهد و سپس کتابخانه برای زبان تشخیص‌داده‌شده `resolve(detectedLanguage)` را صدا می‌زند.

## ۳) دانلود مدل‌ها در اپلیکیشن نمونه

اپلیکیشن نمونه از مخزن پین‌شدهٔ Hugging Face دانلود می‌کند:

- پایه: `https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/`
- فارسی: `fa.tzf.gz`
- انگلیسی: `en-ru-uk.tzf.gz`
- مدل‌های مشترک: `silero_vad.onnx.gz`، `tinylid.bin.gz`، `tinypar.tpar.gz`
- جدول کامل ۳۸ پک با لینک مستقیم در `docs/MODELS.md`

دانلود با SHA-256 دوگانه (فایل gz و فایل خام)، نصب اتمیک، ادامهٔ دانلود و پشتیبانی از assetهای باندل‌شده انجام می‌شود و همه در پکیج `com.tinyasr.sample.data.model` هستند.

## ۴) اپلیکیشن نمونه و کیبورد صوتی

- طراحی Material 3 Expressive با پالت گرم، دکمهٔ تم روشن/تاریک کنار تنظیمات، زبان رابط انگلیسی (پیش‌فرض) و فارسی، بالانویس بودن انگلیسی/فارسی در لیست زبان‌ها، کپی/اشتراک‌گذاری متن حین و بعد از ضبط، و توضیح/پیشنهاد برای هر تنظیم.
- کیبورد صوتی **TinyASR Voice** (`InputMethodService`): در تنظیمات برنامه دکمهٔ «فعال‌سازی کیبورد» و «انتخاب کیبورد» را بزنید (یا Settings → System → Keyboards → On-screen keyboard → TinyASR Voice)، سپس در هر فیلد متنی کیبورد را انتخاب کنید. میکروفون را بزنید و صحبت کنید؛ متن زنده در فیلد تایپ می‌شود و در حین شنیدن هم می‌توانید کپی کنید. برای سرعت بالا از یک موتور گرم با حالت Fast (beam=1 و کم‌مصرف) و Viewهای سبک استفاده می‌شود.
- پیش‌فرض‌ها بهترین حالت‌اند: پاراگراف‌بندی روشن، Low CPU خاموش، حالت متعادل، beam پیش‌فرض و رشته‌ها خودکار.

جزئیات بیشتر: `README.md`، `docs/ARCHITECTURE.md`، `docs/API.md`، `docs/MODELS.md`، `docs/TESTING.md`.
