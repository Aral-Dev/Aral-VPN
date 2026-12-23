package com.aral.vpn.core

import android.content.Context
import java.util.Locale

/**
 * Direct bypass for Iranian apps and sites while the VPN is on.
 *
 * Two parts:
 *  1. [BYPASS_PACKAGES] plus installed packages ending in `.ir` are excluded
 *     from the tunnel with `addDisallowedApplication`, so Iranian banking,
 *     shopping, rideshare and local messenger apps keep working even with
 *     hard-coded IPs or certificate pinning. Only the explicit list and the
 *     explicit suffix are used — there is no name or keyword detection.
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

    /** Explicit list of packages excluded from the tunnel. Missing ones are skipped. */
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

    /** Explicit package suffix (Islamic Republic of Iran ccTLD). */
    private const val BYPASS_PACKAGE_SUFFIX = ".ir"

    private val EXPLICIT_PACKAGES: Set<String> =
        BYPASS_PACKAGES.map { it.lowercase(Locale.US) }.toSet()

    /**
     * True only when the package is in the explicit list or ends with [BYPASS_PACKAGE_SUFFIX].
     * No app-name or keyword guessing: the decision is deterministic and testable.
     */
    fun isExplicitBypassPackage(packageName: String): Boolean {
        val pkg = packageName.trim().lowercase(Locale.US)
        if (pkg.isEmpty()) return false
        return pkg in EXPLICIT_PACKAGES || pkg.endsWith(BYPASS_PACKAGE_SUFFIX)
    }

    /**
     * Every installed package that should skip the tunnel: the explicit list plus
     * installed packages ending in `.ir`. Blocking, call it from a worker thread.
     */
    fun disallowedPackages(context: Context): List<String> {
        val installed = runCatching {
            context.packageManager.getInstalledApplications(0).map { it.packageName }
        }.getOrNull()
            ?: return BYPASS_PACKAGES.filter { it != context.packageName }
        val out = LinkedHashSet<String>()
        for (pkg in installed) {
            if (pkg == context.packageName) continue
            if (isExplicitBypassPackage(pkg)) out += pkg
        }
        return out.toList()
    }
}
