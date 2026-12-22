package vn.xachandgo.adb.adb

import android.content.Context
import android.os.Build
import android.provider.Settings
import vn.xachandgo.adb.core.DeviceInfo
import java.util.Locale

data class AdbSetupReadiness(
    val devOptionsEnabled: Boolean = false,
    val wirelessDebuggingEnabled: Boolean? = null,
    val brandHintVi: String = "",
    val brandHintEn: String = ""
)

/**
 * Inspects local developer/wireless-debugging readiness without requiring ADB or root,
 * and builds OEM-accurate 1-line setup guidance.
 */
object AdbSetupInspector {

    fun inspect(context: Context, device: DeviceInfo): AdbSetupReadiness {
        val resolver = context.applicationContext.contentResolver
        val devEnabled = runCatching {
            Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)

        val wifiAdbEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val raw = Settings.Global.getInt(resolver, "adb_wifi_enabled", -1)
                if (raw == -1) null else raw == 1
            }.getOrNull()
        } else {
            null
        }

        val (hintVi, hintEn) = buildBrandHint(device, devEnabled)
        return AdbSetupReadiness(
            devOptionsEnabled = devEnabled,
            wirelessDebuggingEnabled = wifiAdbEnabled,
            brandHintVi = hintVi,
            brandHintEn = hintEn
        )
    }

    internal fun buildBrandHint(device: DeviceInfo, devEnabled: Boolean): Pair<String, String> {
        val brandId = "${device.manufacturer} ${device.brand}".lowercase(Locale.ROOT)
        if (!devEnabled) {
            return when {
                brandId.contains("xiaomi") || brandId.contains("redmi") || brandId.contains("poco") ->
                    "Mở Giới thiệu điện thoại → chạm liên tiếp 7 lần vào 'Phiên bản OS'." to
                        "Open About phone → tap 'OS version' 7 times."
                brandId.contains("samsung") ->
                    "Mở Thông tin điện thoại → Thông tin phần mềm → chạm 7 lần 'Số bản dựng'." to
                        "Open About phone → Software info → tap 'Build number' 7 times."
                brandId.contains("oppo") || brandId.contains("realme") || brandId.contains("oneplus") ->
                    "Mở Giới thiệu về thiết bị → Phiên bản → chạm 7 lần 'Số bản dựng'." to
                        "Open About device → Version → tap 'Build number' 7 times."
                brandId.contains("vivo") || brandId.contains("iqoo") ->
                    "Mở Giới thiệu về điện thoại → Thông tin phần mềm → chạm 7 lần 'Số phiên bản'." to
                        "Open About phone → Software info → tap 'Software version' 7 times."
                else ->
                    "Mở Giới thiệu điện thoại → chạm 7 lần vào 'Số bản dựng' để bật Tùy chọn nhà phát triển." to
                        "Open About phone → tap 'Build number' 7 times to unlock Developer options."
            }
        }
        return when {
            brandId.contains("xiaomi") || brandId.contains("redmi") || brandId.contains("poco") ->
                "Bật 'Gỡ lỗi không dây'. (Mẹo Xiaomi: nên bật thêm 'Gỡ lỗi USB - Cài đặt bảo mật')." to
                    "Turn on 'Wireless debugging'. (Xiaomi tip: also enable 'USB debugging (Security settings)')."
            brandId.contains("oppo") || brandId.contains("realme") || brandId.contains("oneplus") ->
                "Bật 'Gỡ lỗi không dây'. (Mẹo OPPO: nên bật 'Tắt giám sát quyền' ở cuối danh sách)." to
                    "Turn on 'Wireless debugging'. (OPPO tip: enable 'Disable permission monitoring' near bottom)."
            else ->
                "Bật 'Gỡ lỗi không dây', sau đó chọn 'Ghép đôi thiết bị bằng mã ghép đôi'." to
                    "Turn on 'Wireless debugging', then tap 'Pair device with pairing code'."
        }
    }
}
