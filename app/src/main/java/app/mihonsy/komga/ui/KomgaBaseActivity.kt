package app.mihonsy.komga.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import app.mihonsy.komga.data.withAppLanguage
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.R
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Komiho 全部界面 Activity 的基类。
 *
 * 在 attachBaseContext 时按「应用语言」（KomgaPreferences.appLanguage）包装
 * base context，使语言切换对 ComponentActivity 即时生效——ComponentActivity
 * 不像 AppCompatActivity 那样自动应用 AppCompatDelegate 的 per-app locale，
 * 这是此前「语言选项没生效」的根因。
 *
 * 空语言（""）表示跟随系统，不包装。
 *
 * 注：[withAppLanguage] 已下沉到 `komga-data`，这样 source / 数据层也能用它
 * 本地化自己的提示（否则那些提示只会跟随系统语言）。
 */
open class KomgaBaseActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.withAppLanguage())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Komiho: E-Ink 模式下 Komga 壳也套固定浅色的 XML 主题（与 Mihon 侧
        // BaseActivity 同口径）。Compose 配色由 KomihoTheme 负责，这里补的是窗口底色、
        // 系统栏图标、转场这些 XML 层 —— 否则系统深色时壳的窗口仍是 night 资源，
        // 与强制浅色的 Compose 内容不一致。模式关闭时完全走原主题。
        if (Injekt.get<UiPreferences>().isEinkModeActive) {
            setTheme(R.style.Theme_Tachiyomi_Eink)
        }
        super.onCreate(savedInstanceState)
    }
}
