package com.aral.vpn.core

import android.content.Context
import java.util.Locale

/**
 * Direct bypass for Iranian apps and sites while the VPN is on.
 *
 * Two parts:
 *  1. [BYPASS_PACKAGES] plus every installed app that [isIranianApp] recognises
 *     are excluded from the tunnel with `addDisallowedApplication`, so Iranian
 *     banking, shopping, rideshare and local messenger apps keep working even
 *     with hard-coded IPs or certificate pinning.
 *  2. [DOMAIN_SUFFIXES] lists Iranian domains; ARAL's Xray routing sends them
 *     straight out (see AralConfigManager) so they resolve with the local DNS.
 */
object IranBypass {

    /** Iranian TLD and well-known Iranian domains routed directly. */
    val DOMAIN_SUFFIXES: List<String> = listOf(
        "domain:.ir",
        "domain:digikala.com",
        "domain:digistyle.com",
        "domain:digipay.com",
        "domain:divarcdn.com",
        "domain:sheypoor.com",
        "domain:torob.com",
        "domain:basalam.com",
        "domain:mrbilit.com",
        "domain:jabama.com",
        "domain:otaghak.com",
        "domain:snapptrip.com",
        "domain:snapp.taxi",
        "domain:snapp.cab",
        "domain:snappmarket.com",
        "domain:snapppay.com",
        "domain:okala.com",
        "domain:banimode.com",
        "domain:khanoumi.com",
        "domain:azki.com",
        "domain:bimito.com",
        "domain:aparat.com",
        "domain:filimo.com",
        "domain:telewebion.com",
        "domain:eitaa.com",
        "domain:bale.ai",
        "domain:igap.net",
        "domain:gap.im",
        "domain:fidibo.com",
        "domain:taaghche.com",
        "domain:varzesh3.com",
        "domain:tarafdari.com",
        "domain:digiato.com",
        "domain:bankmelli.com",
        "domain:mellatbank.com",
        "domain:sb24.com",
        "domain:samanepay.com",
        "domain:behpardakht.com",
        "domain:asanpardakht.net",
        "domain:pasargadbank.com",
        "domain:blubank.com",
        "domain:zarinpal.com",
        "domain:toman.cash",
        "domain:tetherland.com",
        "domain:parsonline.com",
        "domain:arvancloud.com",
        "domain:parspack.com",
        "domain:abrha.net",
        "domain:neshan.org",
        "domain:sibapp.com",
        "domain:sibche.com",
        "domain:iranserver.com",
        "domain:kavenegar.com"
    )

    /** Packages known to be Iranian apps. Missing ones are skipped silently. */
    val BYPASS_PACKAGES: List<String> = listOf(
        // Superapps, rideshare, delivery and shopping
        "cab.snapp.passenger",
        "cab.snapp.driver",
        "taxi.tap30.passenger",
        "taxi.tap30.driver",
        "com.digikala",
        "ir.divar",
        "ir.torob",
        "com.sheypoor.mobile",
        "com.basalam.app",
        "ir.alibaba",
        "com.okala.customer",
        "com.snappfood.app",
        "ir.snapppay.app",
        "ir.tapsifood",
        "ir.alopeyk.customer",
        // Banking, payment gateways, wallets and exchanges
        "ir.bsi.mobilebank",
        "com.bankmellat.mobilebank",
        "ir.bmi.bam",
        "ir.saman.mobilebank",
        "ir.pasargad.mobilebank",
        "com.tejaratbank.mobile",
        "ir.refahbank.mobile",
        "ir.sepahbank.mobile",
        "ir.keshavarzi.mobile",
        "ir.maskanbank.mobile",
        "com.blubank.app",
        "com.saman.blubank",
        "ir.bankino.app",
        "ir.wepod.app",
        "com.bpm.asanpardakht",
        "ir.ap.asanpardakht",
        "com.sibche.aspardproject.app",
        "ir.shaparak.app",
        "ir.top.app",
        "com.mydigipay.app.android",
        "ir.zarinpal.app",
        "ir.nobitex.app",
        "ir.wallex.app",
        "ir.bitpin.app",
        "ir.ramzinex.app",
        "com.abantether.app",
        "ir.ompfinex.app",
        // Messengers, media, education, maps and app stores
        "ir.rubika.messenger",
        "app.rbmain.a",
        "ir.eitaa.messenger",
        "ir.nasim",
        "ir.splus",
        "im.gap.app",
        "net.igap.messenger",
        "ir.medu.shad",
        "com.aparat.app",
        "com.filimo.app",
        "ir.namava.app",
        "ir.filmnet.app",
        "com.telewebion",
        "com.farsitel.bazaar",
        "ir.mservices.market",
        "org.neshan.android",
        "ir.balad.app",
        "ir.shatel.myshatel",
        "ir.asiatech.myasiatech",
        // Carriers
        "ir.mci.ecareapp",
        "com.mtnirancell.myirancell",
        "ir.rightel.myrightel"
    )

    private val KNOWN_PACKAGES: Set<String> = (BYPASS_PACKAGES + listOf(
        "ir.melli.mobilebank",
        "ir.sadad.bam",
        "ir.parsian.mobilebank",
        "ir.ayandeh.bank",
        "ir.shahr.mobilebank",
        "ir.sinabank.mobile",
        "ir.gardeshgari.bank",
        "ir.karafarin.mobilebank",
        "ir.dey.mobilebank",
        "ir.enbank.mobile",
        "ir.postbank.mobile",
        "ir.ttbank.mobile",
        "ir.rqbank.mobile",
        "ir.mehriran.bank",
        "com.saderat.mobilebank",
        "ir.tavan.app",
        "ir.mobinnet.app",
        "ir.tci.my",
        "com.flytoday.app",
        "ir.mrbilit.app",
        "ir.jabama.app",
        "ir.otaghak.app",
        "ir.snappbox.app",
        "ir.snappmarket.app",
        "com.snapppay.app",
        "ir.miare.client",
        "ir.tipax.app",
        "ir.post.parcel",
        "ir.ghabzino.app",
        "ir.hamrahcard.app",
        "ir.sekke.app",
        "com.takhfifan.app",
        "ir.technolife.app",
        "ir.emalls.app",
        "ir.zoomit.app",
        "ir.digiato.app",
        "ir.varzesh3.app",
        "ir.tarafdari.app",
        "ir.fidibo.app",
        "com.taaghche.app",
        "com.banimode.app",
        "com.khanoumi.app",
        "com.azki.app",
        "com.bimito.app",
        "ir.paziresh24.app",
        "ir.doctoreto.app",
        "ir.darmankade.app",
        "ir.eitaa.web",
        "ir.soroush.messenger",
        "im.bale.app",
        "ir.bale.messenger",
        "ir.myket.app",
        "ir.cafebazaar.app",
        "ir.sakha.app",
        "ir.gov.my",
        "ir.adleiran.app",
        "ir.sjam.app",
        "ir.rayan.app",
        "ir.pod.app",
        "ir.rubika.app",
        "ir.shatel.mobile"
    )).map { it.lowercase(Locale.US) }.toSet()

    /** Global apps that must never be treated as Iranian. */
    private val EXCLUDED_PACKAGES: Set<String> = setOf(
        "com.aral.vpn",
        "org.telegram.messenger",
        "com.whatsapp",
        "com.instagram.android",
        "com.google.android.youtube",
        "com.twitter.android",
        "com.zhiliaoapp.musically",
        "com.snapchat.android",
        "com.facebook.katana",
        "com.discord",
        "com.spotify.music",
        "com.netflix.mediaclient",
        "com.openai.chatgpt"
    )

    private val PERSIAN_SCRIPT_REGEX =
        Regex("[\\u0600-\\u06FF\\u0750-\\u077F\\uFB50-\\uFDFF\\uFE70-\\uFEFF]")

    private val IR_PACKAGE_PREFIXES: List<String> = listOf(
        "ir.",
        "com.ir.",
        "cab.snapp.",
        "taxi.tap30.",
        "app.rbmain.",
        "im.gap.",
        "net.igap.",
        "org.neshan."
    )

    private val PERSIAN_KEYWORDS: List<String> = listOf(
        "اسنپ", "تپسی", "دیجی", "دیوار", "ترب", "شیپور", "باسلام", "اکالا", "بانک",
        "همراه بانک", "موبایل بانک", "ملت", "ملی", "سپه", "صادرات", "تجارت", "رفاه",
        "کشاورزی", "مسکن", "پاسارگاد", "سامان", "پارسیان", "آینده", "بلو", "بلوبانک",
        "بانکینو", "ویپاد", "شاپرک", "آپ", "آسان پرداخت", "سکه", "همراه کارت", "زرین پال",
        "نوبیتکس", "والکس", "بیت پین", "رمزینکس", "تتر", "روبیکا", "ایتا", "بله", "سروش",
        "آی‌گپ", "آیگپ", "گپ", "شاد", "آپارات", "فیلیمو", "نماوا", "فیلم نت", "تلوبیون",
        "بازار", "مایکت", "نشان", "بلد", "همراه اول", "ایرانسل", "رایتل", "شاتل", "مخابرات",
        "آسیاتک", "مبین نت", "علی بابا", "مستر بلیط", "جاباما", "اتاقک", "فلایتودی",
        "تخفیفان", "ازکی", "بیمیتو", "خانومی", "بانی مد", "طاقچه", "فیدیبو", "ورزش سه",
        "ورزش۳", "زومیت", "دیجیاتو", "تیپاکس", "پست", "قبضینو", "سجام", "ثنا", "عدالت",
        "دولت", "سخا", "ایران", "فارسی", "تهران", "پارس", "شهروند", "تعاونی",
        "پذیرش", "دکترتو", "درمانکده", "الوپیک", "میاره", "تکنولایف", "ایمالز"
    ).map { normalizePersian(it) }

    private val ENGLISH_KEYWORDS: Set<String> = setOf(
        "snapp", "snappfood", "snappmarket", "snapppay", "snappbox", "snappcab", "snappdoctor",
        "tapsi", "tap30", "digikala", "digipay", "digistyle", "divar", "torob", "sheypoor",
        "basalam", "okala", "banimode", "khanoumi", "azki", "bimito", "takhfifan", "technolife",
        "emalls", "zoomit", "digiato", "mrbilit", "jabama", "otaghak", "flytoday", "alibaba",
        "mellat", "melli", "sepah", "saderat", "tejarat", "refah", "keshavarzi", "maskan",
        "pasargad", "parsian", "ayandeh", "shahr", "gardeshgari", "karafarin", "enbank",
        "postbank", "mehriran", "blubank", "bankino", "wepod", "shaparak",
        "asanpardakht", "hamrahcard", "sekke", "zarinpal", "nobitex", "wallex", "bitpin",
        "ramzinex", "abantether", "ompfinex", "rubika", "eitaa", "bale", "soroush", "igap",
        "aparat", "filimo", "namava", "filmnet", "telewebion", "cafebazaar", "myket",
        "neshan", "balad", "irancell", "myirancell", "rightel", "myrightel",
        "shatel", "asiatech", "mobinnet", "mokhaberat", "varzesh3", "tarafdari", "fidibo",
        "taaghche", "paziresh24", "doctoreto", "darmankade", "tipax", "ghabzino", "alopeyk",
        "miare", "sajam", "sakha", "adleiran", "shad", "iran", "iranian", "persian", "farsi",
        "tehran", "sibapp", "sibche", "netbarg"
    )

    private val TOKEN_SPLIT_REGEX = Regex("[^a-z0-9]+")

    fun normalizePersian(text: String): String = text
        .replace('ي', 'ی')
        .replace('ى', 'ی')
        .replace('ك', 'ک')
        .replace('\u200C', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()

    /** True when the package or its label looks like an Iranian app. */
    fun isIranianApp(packageName: String, label: String): Boolean {
        val pkg = packageName.trim().lowercase(Locale.US)
        if (pkg.isEmpty() || pkg in EXCLUDED_PACKAGES) return false
        if (pkg in KNOWN_PACKAGES) return true
        if (IR_PACKAGE_PREFIXES.any { pkg.startsWith(it) } || pkg.endsWith(".ir")) return true

        val cleanLabel = label.trim()
        if (cleanLabel.isEmpty()) return false

        if (PERSIAN_SCRIPT_REGEX.containsMatchIn(cleanLabel)) {
            val norm = normalizePersian(cleanLabel)
            if (PERSIAN_KEYWORDS.any { norm.contains(it) }) return true
            if (!isGenericSystemLabel(norm) &&
                !pkg.startsWith("com.android.") && !pkg.startsWith("com.google.") &&
                !pkg.startsWith("com.samsung.") && !pkg.startsWith("com.miui.") &&
                !pkg.startsWith("com.xiaomi.") && !pkg.startsWith("com.huawei.") &&
                !pkg.startsWith("android.")
            ) {
                return true
            }
        }

        val labelTokens = cleanLabel.lowercase(Locale.US)
            .split(TOKEN_SPLIT_REGEX)
            .filter { it.length >= 3 }
        if (labelTokens.any { it in ENGLISH_KEYWORDS }) return true

        val compactLabel = cleanLabel.lowercase(Locale.US).replace(TOKEN_SPLIT_REGEX, "")
        if (compactLabel.contains("digikala") || compactLabel.contains("blubank") ||
            compactLabel.contains("hamrahbank") || compactLabel.contains("mobilebank") ||
            compactLabel.contains("asanpardakht") || compactLabel.contains("bankmellat") ||
            compactLabel.contains("bankmelli") || compactLabel.contains("irancell") ||
            compactLabel.contains("zarinpal") || compactLabel.contains("cafebazaar") ||
            compactLabel.contains("varzesh3") || compactLabel.contains("paziresh24") ||
            compactLabel.contains("snappfood")
        ) {
            return true
        }

        val pkgTokens = pkg.split(TOKEN_SPLIT_REGEX).filter { it.length >= 4 }
        if (pkgTokens.any { it in ENGLISH_KEYWORDS }) return true

        return false
    }

    private fun isGenericSystemLabel(norm: String): Boolean =
        norm in setOf(
            "تنظیمات", "تلفن", "مخاطبین", "پیام‌ها", "پیامها", "دوربین", "گالری", "تقویم",
            "ساعت", "ماشین حساب", "فایل‌ها", "فایلها", "موسیقی", "یادداشت", "ضبط صدا",
            "آب و هوا", "مرورگر", "فروشگاه", "پخش کننده", "رادیو", "قطب نما"
        )

    /**
     * Every package that should skip the tunnel: the built-in list plus any
     * installed app that looks Iranian. Blocking, call it from a worker thread.
     */
    fun disallowedPackages(context: Context): List<String> {
        val out = LinkedHashSet<String>(BYPASS_PACKAGES)
        runCatching {
            val pm = context.packageManager
            val apps = pm.getInstalledApplications(0)
            for (app in apps) {
                val pkg = app.packageName
                if (pkg in out) continue
                if (pkg == context.packageName) continue
                val label = runCatching { pm.getApplicationLabel(app).toString() }.getOrDefault("")
                if (isIranianApp(pkg, label)) out += pkg
            }
        }
        return out.toList()
    }
}
