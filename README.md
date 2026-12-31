# نذرنامه

دفتر نذر برای گوشی اندروید. راست‌به‌چپ، با قلم وزیر. یادآوری روی خود گوشی زمان‌بندی می‌شود. گوگل درایو و تقویم اختیاری‌اند و فقط با دکمهٔ شما باز می‌شوند.

فایل نصب داخل گیت نیست. هر پوش به `main` ورک‌فلوی GitHub Actions یک APK دیباگ می‌سازد و همان فایل را روی ریلیز `apk` می‌گذارد (فایل قبلی جایگزین می‌شود). دانلود: [Releases](https://github.com/iaminahmadi/appbygrok/releases/tag/apk) و فایل `nazrnameh.apk`. شناسهٔ کلاینت وب را می‌توانید به‌صورت Secret با نام `NAZR_WEB_CLIENT_ID` بگذارید؛ بدون آن هم APK ساخته می‌شود ولی ورود گوگل کار نمی‌کند.

## ساختن

اندروید استودیو با JDK 17 و Android SDK (compileSdk 37، build-tools 36). Gradle پوشهٔ `gradle/wrapper` نسخهٔ ۹.۶ را می‌گیرد.

```bash
cp local.properties.example local.properties
```

در `local.properties` مسیر SDK و شناسهٔ کلاینت وب را بگذارید، بعد پروژه را باز کنید و Run بزنید. `local.properties` وارد گیت نمی‌شود.

## ورود گوگل

1. در [Google Cloud Console](https://console.cloud.google.com/) یک پروژه بسازید.
2. Google Drive API و Google Calendar API را روشن کنید.
3. صفحهٔ رضایت OAuth را پر کنید. اگر برنامه در حالت Testing است، ایمیل خودتان را به‌عنوان کاربر آزمایشی اضافه کنید.
4. یک OAuth Client از نوع **Web application** بسازید. شناسه‌اش را در `NAZR_WEB_CLIENT_ID` بگذارید و دوباره بسازید.
5. برای Credential Manager روی اندروید، SHA-1 امضای دیباگ را هم به‌صورت کلاینت Android (همان package `ir.ahmadi.nazrnameh`) ثبت کنید.

دکمه‌ها:

- **ورود** فقط ایمیل حساب را می‌گیرد.
- **اجازه** دامنه‌های `drive.file` و `calendar.app.created` را می‌خواهد.
- **ارسال** پوشهٔ «نذرنامه» و فایل `nazr.json` را روی درایو می‌نویسد. رویداد تقویم فقط اگر کلید «تقویم گوگل» روشن باشد ساخته می‌شود.
- **دریافت** همان فایل را برمی‌گرداند و یادآوری‌ها را دوباره تنظیم می‌کند.

تقویم با منطقهٔ زمانی `Asia/Tehran` است. بعد از روشن شدن گوشی، `BootReceiver` آلارم‌ها را از نو می‌چیند. اگر اجازهٔ آلارم دقیق داده نشده باشد، آلارم تقریبی (`setAndAllowWhileIdle`) استفاده می‌شود.

## داده

همهٔ نذرها در `files/nazr.json` روی گوشی است. درایو فقط همان پرونده را می‌بیند (`drive.file`)، نه بقیهٔ فایل‌های شما.

قلم وزیر با مجوز OFL در `third_party/Vazir-OFL.txt`.
