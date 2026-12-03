# ARAL VPN — اندروید (کلاینت V2Ray / Xray)

کلاینت مدرن VPN مبتنی بر هسته **Xray** برای اندروید، با رابط کاربری فارسی، تم تیرهٔ مشکی/سفید و Jetpack Compose.

## ✨ قابلیت‌های نسخهٔ 2.5.0

- **ساب عمومی**: گروه همیشگی «ساب عمومی» در تب کانفیگ‌ها که فهرست کانفیگ‌های مخزن [`Aral-Dev/Aral-config-free`](https://github.com/Aral-Dev/Aral-config-free) را از GitHub می‌خواند و مثل بقیهٔ ساب‌ها کشویی، قابل پینگ و قابل انتخاب است.
- **نمودار زندهٔ وضعیت اتصال** در صفحهٔ خانه (جای کارت تست پینگ سایت‌ها): منحنی نرم دانلود/آپلود با نقطهٔ نفس‌کشنده.
- **تست پینگ سایت‌ها در تنظیمات** (Google, Cloudflare, YouTube, Gemini, Apple, Samsung).
- **پینگ پایدارتر**: موج‌های سه‌تایی، سه تلاش با تأخیر فزاینده، رزرو پورت لوکال برای هر تست و نمایش پیشرفت؛ نتیجه از کانفیگ اول تا آخر یکسان است.
- **فونت DM Serif Display** برای متن‌های لاتین (جای Bodoni Moda)؛ فارسی با فونت سیستم.
- **آیکون اداپتیو (Adaptive Icon)** با حاشیهٔ امن، مناسب لانچرهای گرد و اسکوئرکل.

## ✨ قابلیت‌های نسخهٔ 2.4.0

- **رفع باگ پینگ گروهی اشتراک‌ها**: هر تست تأخیر پورت SOCKS اختصاصی خودش را می‌گیرد + تلاش مجدد خودکار.
- **لغو تست پینگ** در «تست همه»، سربرگ هر اشتراک و «انتخاب سریع‌ترین سرور».
- **آیکون اسکچ ARAL** برای برنامه.

## ✨ قابلیت‌های نسخهٔ 2.3.0

- **انتخاب خودکار سریع‌ترین سرور**: پینگ واقعی همهٔ کانفیگ‌ها (۴ تایی هم‌زمان) و انتخاب کم‌ترین تأخیر با یک ضربه.
- **پروکسی تفکیکی برنامه‌ها (Split Tunneling)**: یا فقط برنامه‌های انتخابی از VPN عبور کنند، یا همه به‌جز آن‌ها.
- **اطلاعات مصرف و انقضای اشتراک**: هدر `subscription-userinfo` پنل خوانده می‌شود و نوار مصرف + روزهای باقی‌مانده نمایش داده می‌شود.
- **به‌روزرسانی خودکار روزانهٔ اشتراک‌ها** (قابل خاموش کردن در تنظیمات).
- **اشتراک‌گذاری کانفیگ با QR و لینک**: لینک اشتراک برای کانفیگ‌های پنل هم ساخته می‌شود (قبلاً فقط کانفیگ‌های ایمپورت‌شده لینک داشتند).
- **کاشی Quick Settings**: اتصال/قطع VPN با یک ضربه از پنل اعلان‌ها.
- **نوتیفیکیشن اتصال** نام سرور را هم نشان می‌دهد.
- **بهبود عملکرد**: به‌روزرسانی اعلان بدون فراخوانی مکرر `startForeground`، کامپایل Kotlin داخل دیمن Gradle (مصرف حافظهٔ کمتر و بیلد سریع‌تر) و رفع باگ‌های پارس/خروجی کانفیگ.

---

## معماری کلی

```
aral-vpn/
├── settings.gradle.kts / build.gradle.kts / gradle.properties
├── gradle/wrapper/gradle-wrapper.properties      (Gradle 8.6)
└── app/
    ├── build.gradle.kts                          (AGP 8.4.x, Kotlin 1.9.24, Compose BOM 2024.05.00)
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/                                  (strings فارسی + values-en انگلیسی، لوگو، آیکون نوتیفیکیشن)
        └── java/com/aral/vpn/
            ├── MainActivity.kt                   (ورود Compose + فلو مجوز VPN و نوتیفیکیشن)
            ├── AralApp.kt                        (Application + نوتیفیکیشن چنل)
            ├── core/
            │   ├── ConfigParser.kt               (پارس لینک‌ها: vmess/vless/trojan/ss/ssr/hysteria2/tuic/juicity/socks/http)
            │   ├── XrayConfigBuilder.kt          (ساخت کانفیگ کامل JSON هستهٔ Xray)
            │   ├── XrayCoreEngine.kt             (شیم بایندینگ gomobile — تنها نقطهٔ تماس با هسته)
            │   ├── TcpingService.kt              (tcping کوروتینی + تست همه با همزمانی)
            │   ├── SubscriptionManager.kt        (دریافت سابسکریپشن کاربر با UA v2rayNG)
            │   ├── PanelSyncManager.kt           (دریافت کانفیگ‌های پنل ARAL)
            │   ├── ProfileRepository.kt          (لیست یکپارچهٔ پروفایل‌ها)
            │   ├── SettingsStore.kt              (DataStore + JSON)
            │   └── Format.kt                     (فرمت سرعت/زمان/پینگ)
            ├── service/
            │   ├── AralVpnService.kt             (VpnService فورگراند + نوتیفای تایمر/سرعت + اکشن قطع)
            │   ├── TunPump.kt                    (پل TUN → SOCKS محلی — نقطهٔ تعویض tun2socks)
            │   └── BootReceiver.kt               (اتصال خودکار پس از بوت)
            ├── ui/
            │   ├── AralRoot.kt                   (Scaffold + نوار پایین ۴ تب + Crossfade)
            │   ├── theme/ (Theme/Color/Type)     (تم تیره فقط: پس‌زمینه 0A0A0B، سطح 141416)
            │   ├── components/ (ConnectButton + ConfigCard و …)
            │   └── screens/ (Home/Configs/Subscriptions/Settings)
            └── viewmodel/AralViewModel.kt        (StateFlow، ماشین حالت اتصال، تایم‌اوت ۱۵ ثانیه)
```

## جریان کانفیگ‌ها

- **کانفیگ‌های پنل**: از `GET {PANEL_URL}/api/app/configs?token={APP_TOKEN}` دریافت می‌شوند.
  **فقط** با نام بازگشتیِ پنل (همیشه `Aral N`) نمایش داده می‌شوند. لینک خام، آدرس، پورت و هر هویت دیگری سرور
  برای پروفایل‌های پنل نگهداری یا رندر **نمی‌شود** (`rawLink = null`).
- **سابسکریپشن‌ها و کانفیگ‌های دستیِ خودِ کاربر**: مثل v2rayNG، کاربر لینک‌های خودش را می‌بیند (طبیعی است).

## ساخت پروژه

1. **Android Studio** جدید (Koala/Jellyfish به بعد) + **JDK 17**.
2. پوشه را باز کنید (File → Open) و اجازه دهید Gradle سینک شود.
3. `Run ▶` یا برای خروجی نهایی: `Build → Generate Signed App Bundle / APK`.

از خط فرمان:

```bash
./gradlew :app:assembleRelease   # یا assembleDebug
```

> اگر فایل `gradlew` در بسته نبود: در Android Studio منوی File → Sync، یا
> `gradle wrapper --gradle-version 8.6` را یک‌بار اجرا کنید تا wrapper ساخته شود.

### وابستگی هستهٔ Xray (مهم)

فایل `app/libs/libv2ray.aar` (هستهٔ Xray، حدود ۶۰ مگابایت) در گیت نگهداری نمی‌شود. اسکریپت بیلد در اولین اجرا آن را
به‌صورت خودکار از ریلیز رسمی `2dust/AndroidLibXrayLite` (`v26.12.2`) دانلود می‌کند. اگر شبکه اجازه نداد، فایل را دستی
در همان مسیر `app/libs/libv2ray.aar` بگذارید. نسخه‌های دیگر هم کار می‌کنند؛ فقط نام متدها را با `core/AralCoreManager.kt`
تطبیق دهید.

روش قدیمی (وابستگی Maven) برای مرجع:

```kotlin
repositories { maven("https://jitpack.io") }
implementation("com.github.2dust:AndroidLibXrayLite:v1.8.10")
```

**اگر JitPack آن را resolve نکرد** (بسته به وضعیت build های JitPack ممکن است):

1. مخزن `github.com/2dust/AndroidLibXrayLite` را کلون کنید و طبق راهنمای خودِ مخزن AAR بسازید
   (نیازمند Go + gomobile + NDK است؛ خروجی معمولاً `app/libs/libv2ray.aar` نام دارد).
2. AAR را در `app/libs/` بگذارید.
3. در `app/build.gradle.kts` این خط را جایگزین کنید:

```kotlin
implementation(files("libs/libv2ray.aar"))
```

**بررسی نام متدهای بایندینگ:** تمام فراخوانی‌های هسته در یک فایل جمع شده است:
`core/XrayCoreEngine.kt`. اگر نام متدها در نسخهٔ AAR شما متفاوت بود (مثلاً
`setConfigureFile` به‌جای `setConfigure`، یا `getIsRunning()` به‌جای `isRunning`)،
فقط همان ۱–۲ خط را در آن فایل اصلاح کنید؛ بقیهٔ برنامه تغییری نمی‌خواهد.

## تنظیم اتصال به پنل

1. تب **تنظیمات** → فیلدهای «آدرس پنل» و «توکن اپلیکیشن» را پر کنید و ذخیره کنید.
   - آدرس پنل مثلاً: `https://panel.example.com`
   - توکن همان `APP_TOKEN` است که پنل برای API اپ برمی‌گرداند/تعیین می‌کند.
2. تب **سابسکریپشن** → دکمهٔ «همگام‌سازی از پنل» → کانفیگ‌ها به‌صورت `Aral 1`، `Aral 2`، … ظاهر می‌شوند.
3. تب **سرورها** → تست پینگ (تکی/همه) و انتخاب سرور.
4. تب **خانه** → دکمهٔ بزرگ اتصال؛ بار اول مجوز VPN + (اندروید ۱۳+) مجوز نوتیفیکیشن گرفته می‌شود و انتخاب کاربر به‌خاطر سپرده می‌شود.

## امضای خروجی (Signed APK)

1. `Build → Generate Signed App Bundle / APK → APK`
2. Keystore بسازید یا انتخاب کنید، نوع `release` را برگزینید.
3. خروجی در `app/release/` ساخته می‌شود.

## نکات فنی

- **TUN**: MTU 8500، آدرس `26.26.26.1/24`، مسیر `0.0.0.0/0` و `::/0`، DNS ریموت قابل تنظیم.
- **مسیر داده (data path)**: `service/TunPump.kt` یک پل ساده و آزمایشی بین TUN و inbound سوکس محلی Xray است.
  برای ورود به فاز تولید، بدنهٔ `TunPump.start()` را با فراخوانی یک ماژول `tun2socks` نیتیو
  (پیشنهاد: [hev-socks5-tunnel](https://github.com/hev/hev-socks5-tunnel)) جایگزین کنید؛
  TUN FD، پورت سوکس و تابع `protect` آمادهٔ تحویل به آن ماژول هستند و بقیهٔ برنامه بدون تغییر می‌ماند.
- **پروتکل‌ها**: هستهٔ Xray از `vless/vmess/trojan/ss/socks/http` پشتیبانی می‌کند؛
  لینک‌های `hysteria2/tuic/juicity` پارس و ذخیره می‌شوند ولی هنگام اتصال با پیام شفاف رد می‌شوند
  (هستهٔ Xray این پروتکل‌ها را ندارد).
- **آیکون/لوگو**: در `mipmap-xxxhdpi` و `drawable-nodpi/aral_logo.png`.
