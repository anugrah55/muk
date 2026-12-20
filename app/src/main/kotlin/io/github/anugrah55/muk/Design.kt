package io.github.anugrah55.muk

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Gutter = 22.dp

@Composable fun MukTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val paper = if (dark) Color.Black else Color.White
    val ink = if (dark) Color.White else Color.Black
    val muted = if (dark) Color(0xffaaaaaa) else Color(0xff585858)
    val line = if (dark) Color(0xff333333) else Color(0xffdedede)
    val subtle = if (dark) Color(0xff191919) else Color(0xfff3f3f3)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val colors = base.copy(
        primary = ink, onPrimary = paper, primaryContainer = subtle, onPrimaryContainer = ink,
        inversePrimary = paper, secondary = ink, onSecondary = paper, secondaryContainer = subtle,
        onSecondaryContainer = ink, tertiary = ink, onTertiary = paper, tertiaryContainer = subtle,
        onTertiaryContainer = ink, background = paper, onBackground = ink, surface = paper, onSurface = ink,
        surfaceTint = ink, surfaceVariant = subtle, onSurfaceVariant = muted, outline = muted,
        outlineVariant = line, error = ink, onError = paper, errorContainer = subtle, onErrorContainer = ink,
        inverseSurface = ink, inverseOnSurface = paper, surfaceContainer = subtle,
        surfaceContainerLow = subtle, surfaceContainerHigh = subtle, surfaceContainerHighest = line,
        surfaceContainerLowest = paper, surfaceDim = subtle, surfaceBright = paper
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable fun Brand(trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.muk_mark), ".muk", Modifier.size(56.dp))
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable fun StepCount(step: Int) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("0$step / 04", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(4) { i ->
                Box(Modifier.size(18.dp, 2.dp).background(if (i < step)
                    MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant))
            }
        }
    }
}

@Composable fun Eyebrow(label: String) {
    Text(label.uppercase(), color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 1.25.sp, lineHeight = 16.sp)
}

@Composable fun Hero(kicker: String, title: String, detail: String, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Eyebrow(kicker)
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 33.sp, lineHeight = 37.sp, letterSpacing = (-1.35).sp)
        if (detail.isNotEmpty()) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 16.sp, lineHeight = 23.sp)
        content()
    }
}

@Composable fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(Modifier.padding(bottom = 8.dp), thickness = 1.dp)
        content()
    }
}

@Composable fun Title(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = (-0.4).sp)
}

@Composable fun Detail(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, lineHeight = 21.sp)
}

@Composable fun WideButton(title: String, enabled: Boolean = true, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = enabled,
        shape = RoundedCornerShape(14.dp)) { Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable fun Toggle(title: String, value: Boolean, detail: String = "", onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            if (detail.isNotBlank()) Detail(detail)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}
