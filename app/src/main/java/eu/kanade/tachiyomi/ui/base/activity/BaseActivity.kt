package eu.kanade.tachiyomi.ui.base.activity

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.ui.base.delegate.SecureActivityDelegate
import eu.kanade.tachiyomi.ui.base.delegate.SecureActivityDelegateImpl
import eu.kanade.tachiyomi.ui.base.delegate.ThemingDelegate
import eu.kanade.tachiyomi.ui.base.delegate.ThemingDelegateImpl
import eu.kanade.tachiyomi.util.system.prepareTabletUiContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

open class BaseActivity :
    AppCompatActivity(),
    SecureActivityDelegate by SecureActivityDelegateImpl(),
    ThemingDelegate by ThemingDelegateImpl() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase.prepareTabletUiContext())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Komiho: E-Ink 模式下 Mihon 侧窗口强制浅色。Compose 侧已在 TachiyomiTheme 收敛，
        // 这里补 XML/窗口层：否则系统深色时阅读器的窗口底色与系统栏图标仍是深色一套，
        // 白底页面上会出现白色状态栏图标/深色窗口闪一下。必须在 super.onCreate 之前设置。
        if (Injekt.get<UiPreferences>().isEinkModeActive) {
            delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_NO
        }
        applyAppTheme(this)
        super.onCreate(savedInstanceState)
    }
}
