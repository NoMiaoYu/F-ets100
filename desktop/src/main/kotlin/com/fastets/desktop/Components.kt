package com.fastets.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.TabRow as MiuixTabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults as MiuixTabRowDefaults
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class NoticeTone { Success, Warning, Error, Info }

@Composable
fun appBackground(): Color =
    if (LocalSkin.current == Skin.Miuix) MiuixTheme.colorScheme.background
    else MaterialTheme.colorScheme.background

@Composable
fun appSurface(): Color =
    if (LocalSkin.current == Skin.Miuix) MiuixTheme.colorScheme.surface
    else MaterialTheme.colorScheme.surface

@Composable
fun appPrimary(): Color =
    if (LocalSkin.current == Skin.Miuix) MiuixTheme.colorScheme.primary
    else MaterialTheme.colorScheme.primary

@Composable
fun appOnSurface(): Color =
    if (LocalSkin.current == Skin.Miuix) MiuixTheme.colorScheme.onSurface
    else MaterialTheme.colorScheme.onSurface

@Composable
fun appMuted(): Color =
    if (LocalSkin.current == Skin.Miuix) MiuixTheme.colorScheme.onSurfaceVariantSummary
    else MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun AppLargeTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp)) {
        AppText(title, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            AppText(subtitle, fontSize = 13.sp, color = appMuted())
        }
    }
}

@Composable
fun AppText(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 14.sp,
    fontWeight: FontWeight? = null,
    color: Color = appOnSurface(),
    maxLines: Int = Int.MAX_VALUE
) {
    if (LocalSkin.current == Skin.Miuix) {
        MiuixText(
            text = text,
            modifier = modifier,
            fontSize = fontSize,
            fontWeight = fontWeight,
            color = color,
            maxLines = maxLines
        )
    } else {
        Text(
            text = text,
            modifier = modifier,
            fontSize = fontSize,
            fontWeight = fontWeight,
            color = color,
            maxLines = maxLines
        )
    }
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    val click = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    val depth = Modifier
        .fillMaxWidth()
        .shadow(
            elevation = if (selected) 8.dp else 3.dp,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.14f),
            spotColor = Color.Black.copy(alpha = 0.22f)
        )
        .border(1.dp, appMuted().copy(alpha = 0.14f), shape)
    val fill = depth.then(click)
    if (LocalSkin.current == Skin.Miuix) {
        val colors = if (selected) {
            MiuixCardDefaults.defaultColors(appPrimary().copy(alpha = 0.08f), appOnSurface())
        } else {
            MiuixCardDefaults.defaultColors()
        }
        MiuixCard(modifier = modifier.then(fill), colors = colors) {
            Column(Modifier.padding(contentPadding), content = content)
        }
    } else {
        val cardColor = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        }
        Card(
            modifier = modifier.then(fill),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = cardColor)
        ) {
            Column(Modifier.padding(contentPadding), content = content)
        }
    }
}

@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true
) {
    if (LocalSkin.current == Skin.Miuix) {
        if (primary) {
            top.yukonga.miuix.kmp.basic.Button(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled
            ) { MiuixText(text) }
        } else {
            MiuixTextButton(text = text, onClick = onClick, modifier = modifier, enabled = enabled)
        }
    } else {
        if (primary) {
            Button(onClick = onClick, modifier = modifier, enabled = enabled) { Text(text) }
        } else {
            OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled) { Text(text) }
        }
    }
}

@Composable
fun AppSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    if (LocalSkin.current == Skin.Miuix) {
        MiuixSwitch(checked = checked, onCheckedChange = onCheckedChange)
    } else {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    Column(modifier) {
        AppText(label, fontSize = 12.sp, color = appMuted())
        Spacer(Modifier.height(6.dp))
        val visual = if (password) PasswordVisualTransformation() else VisualTransformation.None
        if (LocalSkin.current == Skin.Miuix) {
            MiuixTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                maxLines = 1,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                visualTransformation = visual
            )
        } else {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = visual,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                shape = RoundedCornerShape(16.dp)
            )
        }
    }
}

@Composable
fun AppSettingRow(
    title: String,
    summary: String? = null,
    trailing: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            AppText(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (!summary.isNullOrBlank()) {
                AppText(summary, fontSize = 11.sp, color = appMuted())
            }
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

@Composable
fun AppNotice(
    tone: NoticeTone,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null
) {
    val dark = LocalDarkTheme.current
    val background = when (LocalSkin.current) {
        Skin.Miuix -> when (tone) {
            NoticeTone.Success -> if (dark) Color(0xFF163A24) else Color(0xFFE8F8ED)
            NoticeTone.Warning -> if (dark) Color(0xFF3A2C12) else Color(0xFFFFF4E5)
            NoticeTone.Error -> if (dark) Color(0xFF3A1A1A) else Color(0xFFFFEBEA)
            NoticeTone.Info -> if (dark) Color(0xFF1C2A4A) else Color(0xFFEAF0FF)
        }
        Skin.Material -> when (tone) {
            NoticeTone.Success -> MaterialTheme.colorScheme.secondaryContainer
            NoticeTone.Warning -> MaterialTheme.colorScheme.tertiaryContainer
            NoticeTone.Error -> MaterialTheme.colorScheme.errorContainer
            NoticeTone.Info -> MaterialTheme.colorScheme.primaryContainer
        }
    }
    val contentColor = when (LocalSkin.current) {
        Skin.Miuix -> when (tone) {
            NoticeTone.Success -> if (dark) Color(0xFF8BE6A5) else Color(0xFF1E7B3C)
            NoticeTone.Warning -> if (dark) Color(0xFFF5C56B) else Color(0xFF8A5A00)
            NoticeTone.Error -> if (dark) Color(0xFFFF9B95) else Color(0xFFC62828)
            NoticeTone.Info -> if (dark) Color(0xFF9DB8FF) else Color(0xFF2B64D9)
        }
        Skin.Material -> MaterialTheme.colorScheme.contentColorFor(background)
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        color = background,
        contentColor = contentColor,
        shape = RoundedCornerShape(24.dp)
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            AppText(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = contentColor)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                AppText(subtitle, fontSize = 12.sp, color = contentColor.copy(alpha = 0.72f))
            }
        }
    }
}

@Composable
fun AppTag(text: String, accent: Boolean = false) {
    val background = if (accent) appPrimary().copy(alpha = 0.12f) else appMuted().copy(alpha = 0.12f)
    val color = if (accent) appPrimary() else appMuted()
    Box(
        modifier = Modifier
            .background(background, RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 3.dp)
    ) {
        AppText(text, fontSize = 11.sp, color = color)
    }
}

@Composable
fun AppDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(appMuted().copy(alpha = 0.14f))
    )
}

@Composable
fun AppProgress(progress: Int) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(appMuted().copy(alpha = 0.15f), RoundedCornerShape(50))
    ) {
        Box(
            Modifier
                .fillMaxWidth((progress.coerceIn(0, 100)) / 100f)
                .height(6.dp)
                .background(appPrimary(), RoundedCornerShape(50))
        )
    }
}

@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier
) {
    if (LocalSkin.current == Skin.Miuix) {
        MiuixSlider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            valueRange = valueRange
        )
    } else {
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            valueRange = valueRange
        )
    }
}

@Composable
fun AppTabRow(labels: List<String>, selectedIndex: Int, onSelected: (Int) -> Unit) {
    if (LocalSkin.current == Skin.Miuix) {
        val colors = MiuixTabRowDefaults.tabRowColors(
            backgroundColor = Color.Transparent,
            contentColor = appMuted(),
            selectedBackgroundColor = appPrimary().copy(alpha = 0.14f),
            selectedContentColor = appPrimary()
        )
        MiuixTabRow(
            tabs = labels,
            selectedTabIndex = selectedIndex,
            onTabSelected = onSelected,
            colors = colors
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            labels.forEachIndexed { index, label ->
                FilterChip(
                    selected = selectedIndex == index,
                    onClick = { onSelected(index) },
                    label = { Text(label) }
                )
            }
        }
    }
}

@Composable
fun AppDot(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).background(color, RoundedCornerShape(50)))
}
