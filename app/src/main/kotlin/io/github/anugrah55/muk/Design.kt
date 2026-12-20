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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ink = Color(0xff211c32)
val Lilac = Color(0xffcebaff)
val Lime = Color(0xffcefe74)
val Grape = Color(0xff6541d5)
val Gutter = 20.dp

@Composable fun MukTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Lilac, onPrimary = Ink, background = Color(0xff14121d),
        onBackground = Color(0xfff8f6ff), surface = Color(0xff211e2c), onSurface = Color(0xfffaf8ff),
        surfaceVariant = Color(0xff302b41), onSurfaceVariant = Color(0xffc4bed1),
        secondaryContainer = Color(0xff3e3558), onSecondaryContainer = Color(0xffe9dfff),
        outline = Color(0xff938ca5)
    ) else lightColorScheme(
        primary = Grape, onPrimary = Color.White, background = Color(0xfff6f5fb),
        onBackground = Ink, surface = Color.White, onSurface = Ink,
        surfaceVariant = Color(0xffece9f5), onSurfaceVariant = Color(0xff5e596d),
        secondaryContainer = Color(0xffebe5ff), onSecondaryContainer = Color(0xff45279c),
        outline = Color(0xff817a91)
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable fun Brand(label: String = "Muk", trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.muk_mark), null, Modifier.size(42.dp)
            .clip(RoundedCornerShape(15.dp)).background(Ink))
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 26.sp, letterSpacing = (-1).sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable fun Hero(kicker: String, title: String, detail: String, content: @Composable ColumnScope.() -> Unit = {}) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
        .background(Brush.linearGradient(listOf(Ink, Color(0xff38265c)))).padding(23.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).background(Lime, RoundedCornerShape(50)))
            Text(kicker.uppercase(), color = Lime, fontSize = 11.sp, lineHeight = 15.sp,
                letterSpacing = 1.8.sp, fontWeight = FontWeight.Bold)
        }
        Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 30.sp,
            letterSpacing = (-1).sp, lineHeight = 35.sp)
        Text(detail, color = Color(0xffe1daef), fontSize = 15.sp, lineHeight = 22.sp)
        content()
    }
}

@Composable fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable fun Title(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp, letterSpacing = (-0.4).sp)
}

@Composable fun Detail(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable fun WideButton(title: String, enabled: Boolean = true, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled,
        shape = RoundedCornerShape(17.dp)) { Text(title, fontSize = 16.sp) }
}

@Composable fun Toggle(title: String, value: Boolean, detail: String = "", onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            if (detail.isNotBlank()) Detail(detail)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}
