package local.tabletshare.ui

import android.app.Activity
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.*

@Composable fun InterconnectivityTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MiuixTheme(colors = if (dark) darkColorScheme() else lightColorScheme()) {
        val activity = LocalContext.current as? Activity
        val background = MiuixTheme.colorScheme.surface
        SideEffect {
            activity?.window?.apply {
                statusBarColor = background.toArgb()
                navigationBarColor = background.toArgb()
                decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }
        content()
    }
}

@Composable fun PageContent(bottom: Int = 24, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 16.dp, bottom = bottom.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@Composable fun PageTitle(title: String, back: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    SmallTopAppBar(title = title, color = MiuixTheme.colorScheme.surface,
        defaultWindowInsetsPadding = false,
        navigationIcon = { if (back != null) BackButton(onClick = back) },
        actions = actions)
}

@Composable fun BackButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, description: String = "返回") {
    val ink = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSecondaryVariant
    Button(onClick = onClick, enabled = enabled,
        modifier = modifier.semantics { contentDescription = description },
        minWidth = 48.dp, minHeight = 48.dp, insideMargin = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent)) {
        Canvas(Modifier.size(24.dp)) {
            val chevron = Path().apply { moveTo(size.width * .64f, size.height * .18f); lineTo(size.width * .32f, size.height * .5f); lineTo(size.width * .64f, size.height * .82f) }
            drawPath(chevron, ink, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable fun ChooseFilesButton(onClick: () -> Unit, enabled: Boolean = true) {
    val ink = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSecondaryVariant
    Button(onClick = onClick, enabled = enabled,
        modifier = Modifier.semantics { contentDescription = "更换文件" },
        minWidth = 48.dp, minHeight = 48.dp, insideMargin = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent)) {
        Canvas(Modifier.size(24.dp)) {
            val unit = size.width / 24f
            val folder = Path().apply {
                moveTo(3 * unit, 19 * unit)
                lineTo(3 * unit, 6 * unit)
                quadraticTo(3 * unit, 4 * unit, 5 * unit, 4 * unit)
                lineTo(9 * unit, 4 * unit)
                lineTo(12 * unit, 7 * unit)
                lineTo(18 * unit, 7 * unit)
                quadraticTo(20 * unit, 7 * unit, 20 * unit, 9 * unit)
                moveTo(3 * unit, 19 * unit)
                lineTo(7 * unit, 11 * unit)
                lineTo(22 * unit, 11 * unit)
                lineTo(18 * unit, 20 * unit)
                lineTo(5 * unit, 20 * unit)
                quadraticTo(3 * unit, 20 * unit, 3 * unit, 19 * unit)
            }
            drawPath(folder, ink, style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable fun AddPhoneAppButton(onClick: () -> Unit) {
    val ink = MiuixTheme.colorScheme.onSurface
    Button(onClick = onClick, modifier = Modifier.semantics { contentDescription = "添加应用" },
        minWidth = 48.dp, minHeight = 48.dp, insideMargin = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(color = Color.Transparent)) {
        Canvas(Modifier.size(24.dp)) {
            drawLine(ink, androidx.compose.ui.geometry.Offset(size.width * .2f, size.height * .5f),
                androidx.compose.ui.geometry.Offset(size.width * .8f, size.height * .5f), 2.dp.toPx(), StrokeCap.Round)
            drawLine(ink, androidx.compose.ui.geometry.Offset(size.width * .5f, size.height * .2f),
                androidx.compose.ui.geometry.Offset(size.width * .5f, size.height * .8f), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontSize = 14.sp, lineHeight = 21.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
}

@Composable fun ActionButton(text: String, primary: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, action: () -> Unit) {
    TextButton(text = text, onClick = action, enabled = enabled, modifier = modifier.heightIn(min = 52.dp), colors = if (primary) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors())
}

@Composable fun ActionRow(title: String, summary: String = "", modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null, action: () -> Unit) {
    Card(onClick = action, showIndication = true, modifier = modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                if (summary.isNotEmpty()) Note(summary)
            }
            if (trailing != null) trailing() else Text("›", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 24.sp)
        }
    }
}
