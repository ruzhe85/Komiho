package eu.kanade.presentation.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences.StatusItem
import java.util.Date
import kotlinx.coroutines.delay

/**
 * Komiho: 阅读器状态行（页码 / 电量 / 时间）。
 *
 * [items] 的顺序就是显示顺序（从左到右），由设置页的 chip 选择顺序决定；空列表不渲染。
 */
@Composable
fun ReaderPageIndicator(
    currentPage: Int,
    totalPages: Int,
    items: List<StatusItem>,
    modifier: Modifier = Modifier,
    // Komiho: E-Ink 阅读背景恒为白，原来的「浅灰字 + 深灰描边」在白底上几乎不可读，
    // 改为白底黑字的描边小牌（issue #20）。
    einkMode: Boolean = false,
) {
    val pagesLoaded = currentPage > 0 && totalPages > 0
    val clock = if (StatusItem.CLOCK in items) rememberClockText() else null
    val battery = if (StatusItem.BATTERY in items) rememberBatteryLevel() else null
    val pageText = if (StatusItem.PAGE_NUMBER in items && pagesLoaded) {
        "$currentPage / $totalPages"
    } else {
        null
    }
    val text = items.mapNotNull { item ->
        when (item) {
            StatusItem.PAGE_NUMBER -> pageText
            StatusItem.BATTERY -> battery?.let { "$it%" }
            StatusItem.CLOCK -> clock
        }
    }.joinToString("  ")

    if (text.isEmpty()) return

    if (einkMode) {
        // 外层只承接调用方的位置/边距（含 navigationBarsPadding），白底小牌只包住文字本身。
        Box(contentAlignment = Alignment.Center, modifier = modifier) {
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = MaterialTheme.typography.bodySmall.fontSize,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(4.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        return
    }

    val style = TextStyle(
        color = Color(235, 235, 235),
        fontSize = MaterialTheme.typography.bodySmall.fontSize,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
    )
    val strokeStyle = style.copy(
        color = Color(45, 45, 45),
        drawStyle = Stroke(width = 4f),
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = strokeStyle,
        )
        Text(
            text = text,
            style = style,
        )
    }
}

/**
 * 当前时间文本（跟随系统 12/24 小时制），**每分钟刷新一次**（对齐到整分）。
 *
 * 只在页码指示器可见期间组合；由于调用方仅在菜单隐藏时渲染，这段时间内每分钟一次的
 * 小面积重绘在墨水屏上也是可接受的。
 */
@Composable
private fun rememberClockText(): String {
    val context = LocalContext.current
    // 跟随系统的 12/24 小时制与语言（中文多为 24 小时制，英文 12 小时制会带 AM/PM）。
    val formatter = remember(context) { DateFormat.getTimeFormat(context) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - (System.currentTimeMillis() % 60_000L))
            now = System.currentTimeMillis()
        }
    }
    return formatter.format(Date(now))
}

/**
 * 电池电量百分比。`ACTION_BATTERY_CHANGED` 是 sticky 广播：注册时立刻回调当前值，
 * 之后随系统变化更新；只在指示器可见期间注册，离开组合即注销。
 */
@Composable
private fun rememberBatteryLevel(): Int? {
    val context = LocalContext.current
    var level by remember { mutableIntStateOf(-1) }
    DisposableEffect(context) {
        val applyLevel: (Intent?) -> Unit = { intent ->
            val rawLevel = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (rawLevel >= 0 && scale > 0) {
                level = (rawLevel * 100 / scale).coerceIn(0, 100)
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = applyLevel(intent)
        }
        // registerReceiver 返回 sticky Intent：多数 ROM 会同步回调 onReceive，
        // 个别 ROM 不会 —— 用返回值兜底一次，避免首次打开没有电量。
        val sticky = ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        if (level < 0) applyLevel(sticky)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
    return level.takeIf { it >= 0 }
}

@PreviewLightDark
@Composable
private fun ReaderPageIndicatorPreview() {
    TachiyomiPreviewTheme {
        Surface {
            ReaderPageIndicator(
                currentPage = 10,
                totalPages = 69,
                items = listOf(StatusItem.PAGE_NUMBER),
            )
        }
    }
}
