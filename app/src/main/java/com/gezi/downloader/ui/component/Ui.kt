package com.gezi.downloader.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import com.gezi.downloader.core.PanFileEntry
import com.gezi.downloader.ui.theme.*
import com.gezi.downloader.util.SoundFx


@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.titleLarge, color = geziColors.textPrimary)
}

@Composable
fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.titleSmall, color = geziColors.textPrimary)
}

@Composable
fun BodyLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium, color = geziColors.textPrimary)
}

@Composable
fun SecondaryText(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text, modifier = modifier, style = MaterialTheme.typography.bodySmall,
        color = geziColors.textSecondary, maxLines = maxLines, overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun TertiaryText(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text, modifier = modifier, style = MaterialTheme.typography.labelSmall,
        color = geziColors.textTertiary, maxLines = maxLines, overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun MonoText(text: String, modifier: Modifier = Modifier, color: Color = geziColors.textSecondary, size: Int = 12) {
    Text(
        text, modifier = modifier,
        style = TextStyle(fontFamily = MonoFontFamily, fontSize = size.sp),
        color = color, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}


@Composable
fun GeZiCard(
    modifier: Modifier = Modifier,
    padding: Dp = 18.dp,
    color: Color = geziColors.surface,
    borderColor: Color = geziColors.border,
    radius: Dp = GeZiDimen.cardRadius,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        color = color,
        shape = RoundedCornerShape(radius),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun SettingsCardHeader(
    title: String,
    icon: ImageVector? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = geziColors.textTertiary)
            Spacer(Modifier.width(10.dp))
        }
        Text(
            title, style = MaterialTheme.typography.titleSmall,
            color = geziColors.textPrimary, modifier = Modifier.weight(1f)
        )
        trailing()
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.width(3.dp).height(13.dp).clip(RoundedCornerShape(1.5.dp))
                .background(geziColors.textPrimary.copy(alpha = 0.22f))
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            color = geziColors.textSecondary
        )
    }
}

@Composable
fun SettingsCardContainer(
    title: String,
    icon: ImageVector? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    GeZiCard(Modifier.fillMaxWidth()) {
        SettingsCardHeader(title, icon, trailing)
        content()
    }
}

@Composable
fun SettingsRow(
    label: String,
    hint: String = "",
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    BoxWithConstraints(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        val compact = maxWidth < 520.dp
        if (compact) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = geziColors.textPrimary
                )
                Spacer(Modifier.height(8.dp))
                content()
                if (hint.isNotEmpty()) {
                    TertiaryText(hint, Modifier.padding(top = 6.dp))
                }
            }
        } else {
            Row(Modifier.fillMaxWidth()) {
                Text(
                    label,
                    modifier = Modifier.width(132.dp).padding(top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = geziColors.textPrimary
                )
                Column(Modifier.weight(1f)) {
                    content()
                    if (hint.isNotEmpty()) {
                        TertiaryText(hint, Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun DividerLine(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(geziColors.border.copy(alpha = 0.6f)))
}


@Composable
fun Segmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    thumbColor: Color = geziColors.surface,
    contentPadding: Dp = 14.dp
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .background(geziColors.surfaceSunken)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, text ->
            val selected = index == selectedIndex
            val bg by animateColorAsState(
                if (selected) thumbColor else Color.Transparent,
                animationSpec = tween(180), label = "segBg"
            )
            val fg by animateColorAsState(
                if (selected) geziColors.textPrimary else geziColors.textSecondary,
                animationSpec = tween(180), label = "segFg"
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                    .background(bg)
                    .clickable {
                        SoundFx.click()
                        onSelect(index)
                    }
                    .padding(horizontal = contentPadding, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text, fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = fg, maxLines = 1
                )
            }
        }
    }
}


@Composable
private fun Modifier.pressFeedback(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.955f else 1f,
        animationSpec = tween(90),
        label = "pressScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun SolidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null
) {
    val bg = if (enabled) geziColors.solidBtnBg else geziColors.surfaceSunken
    val fg = if (enabled) geziColors.solidBtnFg else geziColors.textTertiary
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressFeedback(interaction)
            .height(GeZiDimen.controlHeight)
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .background(bg)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = LocalIndication.current
            ) {
                SoundFx.click()
                onClick()
            }
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = fg)
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    contentPadding: Dp = 14.dp
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressFeedback(interaction)
            .height(GeZiDimen.controlHeight)
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .background(geziColors.surface)
            .border(1.dp, geziColors.border, RoundedCornerShape(GeZiDimen.buttonRadius))
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = LocalIndication.current
            ) {
                SoundFx.click()
                onClick()
            }
            .padding(horizontal = contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(15.dp), tint = geziColors.textSecondary)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            color = if (enabled) geziColors.textPrimary else geziColors.textTertiary,
            fontSize = 13.sp, maxLines = 1
        )
    }
}

@Composable
fun GhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = geziColors.textSecondary
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .pressFeedback(interaction)
            .height(GeZiDimen.controlHeight)
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = LocalIndication.current
            ) {
                SoundFx.click()
                onClick()
            }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (enabled) tint else geziColors.textTertiary, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
fun DangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .pressFeedback(interaction)
            .height(GeZiDimen.controlHeight)
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .background(geziColors.dangerLight)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current
            ) {
                SoundFx.click()
                onClick()
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = geziColors.danger, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun IconActionButton(
    icon: ImageVector,
    onClick: () -> Unit,
    contentDescription: String? = null,
    tint: Color = geziColors.textTertiary,
    size: Dp = 38.dp
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressFeedback(interaction)
            .size(size)
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current
            ) {
                SoundFx.click()
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, Modifier.size(18.dp), tint = tint)
    }
}


@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    height: Dp = GeZiDimen.controlHeight
) {
    Box(
        modifier = modifier
            .heightIn(min = height)
            .clip(RoundedCornerShape(GeZiDimen.inputRadius))
            .background(geziColors.surfaceSunken)
            .border(1.dp, geziColors.border, RoundedCornerShape(GeZiDimen.inputRadius))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) {
            Text(placeholder, color = geziColors.textTertiary, fontSize = 13.sp, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = TextStyle(
                fontFamily = AppFontFamily, fontSize = 13.sp,
                color = geziColors.textPrimary
            ),
            cursorBrush = SolidColor(geziColors.primary),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun SelectChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = geziColors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
            .background(if (selected) colors.textPrimary else colors.surfaceSunken)
            .border(1.dp, if (selected) colors.textPrimary else colors.border, RoundedCornerShape(GeZiDimen.badgeRadius))
            .clickable {
                SoundFx.click()
                onClick()
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            color = if (selected) colors.surface else colors.textSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
fun GeZiCheckBox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .clickable {
                SoundFx.click()
                onCheckedChange(!checked)
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(17.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(
                    animateColorAsState(
                        if (checked) geziColors.textPrimary else Color.Transparent,
                        animationSpec = tween(160), label = "checkBg"
                    ).value
                )
                .border(1.dp, if (checked) geziColors.textPrimary else geziColors.borderStrong, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(Icons.Filled.Check, null, Modifier.size(12.dp), tint = geziColors.surface)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 13.sp, color = geziColors.textPrimary)
    }
}

@Composable
fun GeZiSelect(
    value: String,
    options: List<String>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = width ?: 260.dp)
                .height(GeZiDimen.controlHeight)
                .clip(RoundedCornerShape(GeZiDimen.inputRadius))
                .background(geziColors.surface)
                .border(1.dp, geziColors.border, RoundedCornerShape(GeZiDimen.inputRadius))
                .clickable { expanded = true }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                value, modifier = Modifier.weight(1f), fontSize = 13.sp,
                color = geziColors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp), tint = geziColors.textTertiary)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(geziColors.dialogBg)
        ) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(option, fontSize = 13.sp, color = geziColors.textPrimary) },
                    onClick = {
                        expanded = false
                        onSelect(index)
                    }
                )
            }
        }
    }
}


@Composable
fun Avatar(name: String, size: Dp = 28.dp) {
    val colors = geziColors
    val tint = remember(name, colors.isDark) {
        val seed = name.ifEmpty { "鸽子" }
        colors.avatarTints[(seed.hashCode().let { if (it == Int.MIN_VALUE) 0 else kotlin.math.abs(it) }) % colors.avatarTints.size]
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(geziColors.surfaceSunken),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.take(1).ifEmpty { "鸽" },
            color = tint, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun CapacityBar(used: Long, total: Long, modifier: Modifier = Modifier) {
    val ratio = if (total <= 0) 0f else (used.toFloat() / total).coerceIn(0f, 1f)
    val color = when {
        ratio >= 0.9f -> geziColors.capacityHigh
        ratio >= 0.7f -> geziColors.capacityMid
        else -> geziColors.capacityLow
    }
    Box(modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(geziColors.surfaceSunken)) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(ratio).clip(RoundedCornerShape(2.dp)).background(color)
        )
    }
}

@Composable
fun EmptyState(
    title: String,
    hint: String = "",
    icon: ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(34.dp), tint = geziColors.borderStrong)
            Spacer(Modifier.height(12.dp))
        }
        Text(title, fontSize = 13.sp, color = geziColors.textSecondary)
        if (hint.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            TertiaryText(hint)
        }
    }
}

@Composable
fun TipCard(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GeZiDimen.cardRadius))
            .background(geziColors.primaryLight)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier.padding(top = 5.dp).size(6.dp).clip(CircleShape).background(geziColors.primary)
        )
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 12.sp, color = geziColors.textSecondary, lineHeight = 18.sp)
    }
}


@Composable
fun FileRow(
    file: PanFileEntry,
    selected: Boolean,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onDownload: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(17.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (selected) geziColors.textPrimary else Color.Transparent)
                .border(
                    1.dp,
                    if (selected) geziColors.textPrimary else geziColors.borderStrong,
                    RoundedCornerShape(4.dp)
                )
                .clickable { onToggle() },
            contentAlignment = Alignment.Center
        ) {
            if (selected) Icon(Icons.Filled.Check, null, Modifier.size(12.dp), tint = geziColors.surface)
        }
        Spacer(Modifier.width(10.dp))
        Icon(
            if (file.isDir) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
            null, Modifier.size(18.dp),
            tint = if (file.isDir) geziColors.warning else geziColors.textTertiary
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                file.name, fontSize = 13.sp, color = geziColors.textPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (!file.isDir) {
                TertiaryText(formatSize(file.size), Modifier.padding(top = 2.dp))
            } else {
                TertiaryText("文件夹 · 勾选可下载", Modifier.padding(top = 2.dp))
            }
        }
        IconActionButton(
            Icons.Filled.Download, onDownload,
            contentDescription = if (file.isDir) "下载文件夹" else "下载", size = 32.dp
        )
        if (file.isDir) {
            Icon(Icons.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = geziColors.textTertiary)
        }
    }
}

@Composable
fun ThinProgress(progress: Float, modifier: Modifier = Modifier, color: Color = geziColors.primary) {
    val target = progress.coerceIn(0f, 1f)
    val animated by animateFloatAsState(target, animationSpec = tween(420), label = "progress")
    val barColor by animateColorAsState(color, animationSpec = tween(320), label = "progressColor")
    Box(
        modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
            .background(geziColors.surfaceSunken)
    ) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(animated)
                .clip(RoundedCornerShape(2.dp)).background(barColor)
        )
    }
}

@Composable
fun GeZiLogo(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.gezi.downloader.R.drawable.app_logo),
        contentDescription = "鸽子下载",
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f))
            .background(Color.White)
            .border(1.dp, geziColors.border.copy(alpha = 0.7f), RoundedCornerShape(size * 0.24f))
    )
}

fun formatTaskSize(bytes: Long): String {
    if (bytes <= 0) return "—"
    val base = com.gezi.downloader.AppContext.settingsStore.sizeBase
    val decimal = base == 1
    val withI = base == 2
    val step = if (decimal) 1000.0 else 1024.0
    val units = if (decimal) arrayOf("B", "KB", "MB", "GB", "TB")
    else if (withI) arrayOf("B", "KiB", "MiB", "GiB", "TiB")
    else arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= step && index < units.size - 1) {
        value /= step
        index++
    }
    return if (index == 0) "${bytes} B" else String.format(Locale.US, "%.2f %s", value, units[index])
}

fun formatTaskSpeed(bytesPerSecond: Long): String =
    if (bytesPerSecond <= 0) "—" else "${formatTaskSize(bytesPerSecond)}/s"

fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "—"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.size - 1) {
        value /= 1024
        index++
    }
    return if (index == 0) "${bytes} B" else String.format("%.2f %s", value, units[index])
}

fun formatSpeed(bytesPerSecond: Long): String {
    if (bytesPerSecond <= 0) return "—"
    return "${formatSize(bytesPerSecond)}/s"
}

fun panLabel(kind: com.gezi.downloader.core.PanKind): String = when (kind) {
    com.gezi.downloader.core.PanKind.Quark -> "夸克网盘"
    com.gezi.downloader.core.PanKind.Uc -> "UC 网盘"
    com.gezi.downloader.core.PanKind.Aliyun -> "阿里云盘"
    com.gezi.downloader.core.PanKind.Xunlei -> "迅雷云盘"
    com.gezi.downloader.core.PanKind.GitHub -> "GitHub"
    com.gezi.downloader.core.PanKind.Direct -> "直链"
    com.gezi.downloader.core.PanKind.Ftp -> "FTP"
    com.gezi.downloader.core.PanKind.Sftp -> "SFTP"
}

fun panShortLabel(kind: com.gezi.downloader.core.PanKind): String = when (kind) {
    com.gezi.downloader.core.PanKind.Quark -> "夸克"
    com.gezi.downloader.core.PanKind.Uc -> "UC"
    com.gezi.downloader.core.PanKind.Aliyun -> "阿里"
    com.gezi.downloader.core.PanKind.Xunlei -> "迅雷"
    com.gezi.downloader.core.PanKind.GitHub -> "GitHub"
    com.gezi.downloader.core.PanKind.Direct -> "直链"
    com.gezi.downloader.core.PanKind.Ftp -> "FTP"
    com.gezi.downloader.core.PanKind.Sftp -> "SFTP"
}

@Composable
fun GeZiDialog(
    title: String,
    onDismiss: () -> Unit,
    width: Dp = 560.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val maxContentHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.68f).dp
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = geziColors.dialogBg,
            shape = RoundedCornerShape(GeZiDimen.cardRadius),
            border = BorderStroke(1.dp, geziColors.border),
            modifier = Modifier.widthIn(max = width).fillMaxWidth()
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title, style = MaterialTheme.typography.titleSmall,
                        color = geziColors.textPrimary, modifier = Modifier.weight(1f)
                    )
                    IconActionButton(
                        Icons.Filled.Close,
                        onDismiss, contentDescription = "关闭", size = 30.dp
                    )
                }
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = maxContentHeight)
                        .verticalScroll(rememberScrollState())
                ) {
                    content()
                }
            }
        }
    }
}
