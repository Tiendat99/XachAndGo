package vn.xachandgo.adb.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import java.lang.reflect.Method
import java.util.Locale

enum class RomRegion { CN, GLOBAL, CARRIER, UNKNOWN }

data class DeviceInfo(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val sdkInt: Int,
    val firstApiLevel: Int,
    val romRegion: RomRegion,
    val isTablet: Boolean,
    val hasGms: Boolean,
    val isGmsSystemApp: Boolean
) {
    /** Android 10 (API 29) corresponds to devices launched from ~2020 onward. */
    val isYear2020OrNewer: Boolean get() = firstApiLevel >= 29 && sdkInt >= 29
}

object DeviceInspector {

    private val CARRIER_CODES = setOf(
        "KR", "US", "JP",
        "KOO", "SKC", "KTC", "LUC",
        "VZW", "ATT", "TMO", "SPR", "USC",
        "DCM", "SBM", "KDI"
    )

    fun inspect(context: Context): DeviceInfo {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val brand = Build.BRAND.orEmpty().trim()
        val model = Build.MODEL.orEmpty().trim()
        val sdkInt = Build.VERSION.SDK_INT
        val isTablet = context.resources.configuration.smallestScreenWidthDp >= 600

        val gmsInfo = runCatching {
            context.packageManager.getApplicationInfo("com.google.android.gms", 0)
        }.getOrNull()

        val hasGms = gmsInfo != null
        val isGmsSystemApp = gmsInfo != null &&
            ((gmsInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                (gmsInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)

        return inspectFromProps(
            manufacturer = manufacturer,
            brand = brand,
            model = model,
            sdkInt = sdkInt,
            isTablet = isTablet,
            hasGms = hasGms,
            isGmsSystemApp = isGmsSystemApp,
            propReader = ::getSystemProp
        )
    }

    internal fun inspectFromProps(
        manufacturer: String,
        brand: String,
        model: String,
        sdkInt: Int,
        isTablet: Boolean,
        hasGms: Boolean,
        isGmsSystemApp: Boolean,
        propReader: (String) -> String
    ): DeviceInfo {
        val firstApiLevel = propReader("ro.product.first_api_level")
            .trim()
            .toIntOrNull()
            ?.takeIf { it > 0 }
            ?: sdkInt

        val romRegion = detectRegion(manufacturer, brand, propReader)

        return DeviceInfo(
            manufacturer = manufacturer,
            brand = brand,
            model = model,
            sdkInt = sdkInt,
            firstApiLevel = firstApiLevel,
            romRegion = romRegion,
            isTablet = isTablet,
            hasGms = hasGms,
            isGmsSystemApp = isGmsSystemApp
        )
    }

    internal fun detectRegion(
        manufacturer: String,
        brand: String = "",
        propReader: (String) -> String = ::getSystemProp
    ): RomRegion {
        val id = "${manufacturer.lowercase(Locale.ROOT)} ${brand.lowercase(Locale.ROOT)}"
        val miuiRegion = propReader("ro.miui.region").uppercase(Locale.ROOT)
        val miuiBuildRegion = propReader("ro.miui.build.region").uppercase(Locale.ROOT)
        val hwc = propReader("ro.boot.hwc").uppercase(Locale.ROOT)
        val oppoRegion = propReader("persist.sys.oppo.region").uppercase(Locale.ROOT)
        val oplusRegion = propReader("ro.oplus.region").uppercase(Locale.ROOT)
        val oplusMark = propReader("ro.oplus.regionmark").uppercase(Locale.ROOT)
        val vendorOplusMark = propReader("ro.vendor.oplus.regionmark").uppercase(Locale.ROOT)
        val persistOplusRegion = propReader("persist.sys.oplus.region").uppercase(Locale.ROOT)
        val localeRegion = propReader("ro.product.locale.region").uppercase(Locale.ROOT)
        val vivoCountry = propReader("ro.vivo.product.overseas").lowercase(Locale.ROOT)
        val cscCountry = propReader("ro.csc.countryiso_code").uppercase(Locale.ROOT)
        val cscSales = propReader("ro.csc.sales_code").uppercase(Locale.ROOT)

        if (miuiRegion == "CN" || miuiBuildRegion == "CN" || hwc == "CN" ||
            oppoRegion == "CN" || oplusRegion == "CN" || oplusMark == "CN" ||
            vendorOplusMark == "CN" || persistOplusRegion == "CN"
        ) {
            return RomRegion.CN
        }

        if (id.contains("vivo") || id.contains("iqoo")) {
            if (vivoCountry == "no") return RomRegion.CN
            if (vivoCountry == "yes") return RomRegion.GLOBAL
            if (localeRegion == "CN") return RomRegion.CN
        }

        if (id.contains("samsung")) {
            if (cscCountry in CARRIER_CODES || cscSales in CARRIER_CODES) {
                return RomRegion.CARRIER
            }
            return RomRegion.GLOBAL
        }

        if (id.contains("lenovo")) {
            val zuiVersion = propReader("ro.zui.version")
            val lenovoRegion = propReader("ro.lenovo.region").uppercase(Locale.ROOT)
            val zuiRegion = propReader("persist.sys.zui.region").uppercase(Locale.ROOT)
            if (lenovoRegion == "CN" || zuiRegion == "CN" ||
                (zuiVersion.isNotBlank() && localeRegion == "CN")
            ) {
                return RomRegion.CN
            }
            return RomRegion.GLOBAL
        }

        if (id.contains("honor")) {
            val mscCountry = propReader("msc.config.country").uppercase(Locale.ROOT)
            val hwOptb = propReader("ro.config.hw_optb")
            if (mscCountry == "CN" || hwOptb == "156" || localeRegion == "CN") {
                return RomRegion.CN
            }
            return RomRegion.GLOBAL
        }

        if (id.contains("zte") || id.contains("nubia") || id.contains("redmagic")) {
            val nubiaRom = propReader("ro.build.nubia.rom.code").uppercase(Locale.ROOT)
            if (localeRegion == "CN" || nubiaRom.contains("CN")) {
                return RomRegion.CN
            }
            return RomRegion.GLOBAL
        }

        if (id.contains("huawei")) {
            val mscCountry = propReader("msc.config.country").uppercase(Locale.ROOT)
            val hwOptb = propReader("ro.config.hw_optb")
            val hwCountry = propReader("ro.config.hw_country").uppercase(Locale.ROOT)
            val hwVendorCountry = propReader("ro.hw.country").uppercase(Locale.ROOT)
            val hwCotaRegion = propReader("ro.product.COTA_REGION").uppercase(Locale.ROOT)
            if (mscCountry == "CN" || hwOptb == "156" || localeRegion == "CN" ||
                hwCountry == "CN" || hwVendorCountry == "CN" || hwCotaRegion == "CN"
            ) {
                return RomRegion.CN
            }
            return RomRegion.GLOBAL
        }

        if (id.contains("meizu")) {
            val meizuRegion = propReader("ro.meizu.region").uppercase(Locale.ROOT)
            val flymeRegion = propReader("ro.flyme.region").uppercase(Locale.ROOT)
            val mscCountry = propReader("msc.config.country").uppercase(Locale.ROOT)
            val hwOptb = propReader("ro.config.hw_optb")
            if (meizuRegion == "CN" || flymeRegion == "CN" ||
                mscCountry == "CN" || hwOptb == "156" || localeRegion == "CN"
            ) {
                return RomRegion.CN
            }
            return RomRegion.GLOBAL
        }

        return RomRegion.GLOBAL
    }

    private val systemPropGetMethod: Method? by lazy {
        runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            clazz.getMethod("get", String::class.java, String::class.java)
        }.getOrNull()
    }

    private fun getSystemProp(key: String): String = runCatching {
        val method = systemPropGetMethod ?: return@runCatching ""
        method.invoke(null, key, "") as? String ?: ""
    }.getOrDefault("")
}
