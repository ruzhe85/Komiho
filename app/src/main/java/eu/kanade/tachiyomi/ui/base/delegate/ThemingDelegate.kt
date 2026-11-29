package eu.kanade.tachiyomi.ui.base.delegate

import android.app.Activity
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.domain.ui.model.AppTheme
import eu.kanade.tachiyomi.R
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

interface ThemingDelegate {
    fun applyAppTheme(activity: Activity)

    companion object {
        fun getThemeResIds(appTheme: AppTheme, isAmoled: Boolean): List<Int> {
            return buildList(2) {
                add(themeResources.getOrDefault(appTheme, R.style.Theme_Tachiyomi))
                if (isAmoled) add(R.style.ThemeOverlay_Tachiyomi_Amoled)
            }
        }

        /**
         * Komiho: 按当前设置解析**实际生效**的 XML 主题。
         *
         * E-Ink 模式下外观是定死的（皮肤固定 [AppTheme.EINK_PURE]、强制浅色、无 AMOLED），
         * 与 Compose 侧 `TachiyomiTheme` 的口径一致；用户的皮肤/明暗偏好原样保留，
         * 模式关闭后自动回到原值，不会因为这条链路被改写。
         */
        fun getThemeResIds(uiPreferences: UiPreferences): List<Int> {
            if (uiPreferences.isEinkModeActive) {
                return listOf(R.style.Theme_Tachiyomi_Eink)
            }
            return getThemeResIds(uiPreferences.appTheme.get(), uiPreferences.themeDarkAmoled.get())
        }
    }
}

class ThemingDelegateImpl : ThemingDelegate {
    override fun applyAppTheme(activity: Activity) {
        val uiPreferences = Injekt.get<UiPreferences>()
        ThemingDelegate.getThemeResIds(uiPreferences).forEach(activity::setTheme)
    }
}

private val themeResources: Map<AppTheme, Int> = mapOf(
    AppTheme.MONET to R.style.Theme_Tachiyomi_Monet,
    AppTheme.CATPPUCCIN to R.style.Theme_Tachiyomi_Catppuccin,
    AppTheme.GREEN_APPLE to R.style.Theme_Tachiyomi_GreenApple,
    AppTheme.LAVENDER to R.style.Theme_Tachiyomi_Lavender,
    AppTheme.MIDNIGHT_DUSK to R.style.Theme_Tachiyomi_MidnightDusk,
    AppTheme.MONOCHROME to R.style.Theme_Tachiyomi_Monochrome,
    // Komiho: EINK_PURE 不在这里映射 —— E-Ink 主题只在「E-Ink 模式」内由
    // getThemeResIds(uiPreferences) 分支启用。这样模式关闭后手动选 EINK_PURE 皮肤时，
    // XML 主题仍与改动前一致（回退默认），不会出现「Compose 深色 + XML 固定浅色」的分叉。
    AppTheme.NORD to R.style.Theme_Tachiyomi_Nord,
    AppTheme.STRAWBERRY_DAIQUIRI to R.style.Theme_Tachiyomi_StrawberryDaiquiri,
    AppTheme.TAKO to R.style.Theme_Tachiyomi_Tako,
    AppTheme.TEALTURQUOISE to R.style.Theme_Tachiyomi_TealTurquoise,
    AppTheme.YINYANG to R.style.Theme_Tachiyomi_YinYang,
    AppTheme.YOTSUBA to R.style.Theme_Tachiyomi_Yotsuba,
    AppTheme.TIDAL_WAVE to R.style.Theme_Tachiyomi_TidalWave,
)
