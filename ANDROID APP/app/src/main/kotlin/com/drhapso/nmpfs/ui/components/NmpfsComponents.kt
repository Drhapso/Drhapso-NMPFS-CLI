package com.drhapso.nmpfs.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drhapso.nmpfs.data.MediaMode
import com.drhapso.nmpfs.data.TrackStatus
import com.drhapso.nmpfs.ui.theme.AmberContainer
import com.drhapso.nmpfs.ui.theme.AmberOnPrimary
import com.drhapso.nmpfs.ui.theme.AmberPrimary
import com.drhapso.nmpfs.ui.theme.ErrorContainer
import com.drhapso.nmpfs.ui.theme.ErrorRed
import com.drhapso.nmpfs.ui.theme.ObsidianBorder
import com.drhapso.nmpfs.ui.theme.ObsidianNavBg
import com.drhapso.nmpfs.ui.theme.ObsidianSurface
import com.drhapso.nmpfs.ui.theme.ObsidianSurfaceElevated
import com.drhapso.nmpfs.ui.theme.ObsidianTrackBg
import com.drhapso.nmpfs.ui.theme.QueueChipBg
import com.drhapso.nmpfs.ui.theme.SuccessContainer
import com.drhapso.nmpfs.ui.theme.SuccessGreen
import com.drhapso.nmpfs.ui.theme.TextPrimary
import com.drhapso.nmpfs.ui.theme.TextSecondary

object NmpfsUiDefaults {
    val CardShape = RoundedCornerShape(18.dp)
    val PillShape = RoundedCornerShape(28.dp)
    val ChipShape = RoundedCornerShape(20.dp)
    val HairlineBorder = BorderStroke(1.dp, ObsidianBorder)
}

@Composable
fun ObsidianCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = 16.dp,
    border: BorderStroke = NmpfsUiDefaults.HairlineBorder,
    containerColor: Color = ObsidianSurface,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = NmpfsUiDefaults.CardShape,
        color = containerColor,
        border = border,
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}

@Composable
fun EngineStatusPill(
    label: String,
    isOk: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val dotColor by animateColorAsState(
        targetValue = if (isOk) SuccessGreen else AmberPrimary,
        animationSpec = tween(250),
        label = "statusDotColor",
    )
    Surface(
        modifier = modifier
            .then(
                if (onClick != null) Modifier.clip(NmpfsUiDefaults.PillShape).clickable(onClick = onClick)
                else Modifier
            ),
        shape = NmpfsUiDefaults.PillShape,
        color = ObsidianSurface,
        border = NmpfsUiDefaults.HairlineBorder,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .drawBehind { drawCircle(color = dotColor) }
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun SegmentedModeSelector(
    selectedMode: MediaMode,
    onModeSelected: (MediaMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = NmpfsUiDefaults.PillShape,
        color = ObsidianSurface,
        border = NmpfsUiDefaults.HairlineBorder,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MediaMode.entries.forEach { mode ->
                val isSelected = mode == selectedMode
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) AmberPrimary else Color.Transparent,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "modeBg_${mode.name}",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) AmberOnPrimary else TextSecondary,
                    animationSpec = tween(180),
                    label = "modeFg_${mode.name}",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(NmpfsUiDefaults.PillShape)
                        .drawBehind { drawRect(color = bgColor) }
                        .clickable(
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onModeSelected(mode) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                    )
                }
            }
        }
    }
}

@Composable
fun AnimatedLinearBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 7.dp,
    trackColor: Color = ObsidianTrackBg,
    indicatorColor: Color = AmberPrimary,
) {
    val animated by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "linearProgress",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .drawBehind {
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(color = trackColor, cornerRadius = radius)
                val filledWidth = size.width * animated
                if (filledWidth > 0f) {
                    drawRoundRect(
                        color = indicatorColor,
                        size = Size(filledWidth.coerceAtLeast(size.height), size.height),
                        cornerRadius = radius,
                    )
                }
            }
    )
}

@Composable
fun TrackStatusBadge(
    status: TrackStatus,
    progressProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    when (status) {
        TrackStatus.COMPLETED -> {
            Surface(
                modifier = modifier,
                shape = NmpfsUiDefaults.PillShape,
                color = SuccessContainer,
                border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.4f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(SuccessGreen),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color(0xFF061B0E),
                            modifier = Modifier.size(10.dp),
                        )
                    }
                    Text(
                        text = "OK",
                        style = MaterialTheme.typography.labelSmall,
                        color = SuccessGreen,
                    )
                }
            }
        }
        TrackStatus.DOWNLOADING -> {
            val pct = progressProvider().coerceIn(0f, 100f)
            val animatedFraction by animateFloatAsState(
                targetValue = pct / 100f,
                animationSpec = tween(220),
                label = "ringProgress",
            )
            Surface(
                modifier = modifier,
                shape = NmpfsUiDefaults.PillShape,
                color = AmberContainer,
                border = BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.45f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(13.dp)
                            .drawBehind {
                                val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                drawCircle(color = ObsidianTrackBg, style = stroke)
                                drawArc(
                                    color = AmberPrimary,
                                    startAngle = -90f,
                                    sweepAngle = 360f * animatedFraction,
                                    useCenter = false,
                                    style = stroke,
                                    topLeft = Offset.Zero,
                                    size = size,
                                )
                            }
                    )
                    Text(
                        text = "${pct.toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberPrimary,
                    )
                }
            }
        }
        TrackStatus.PARTIAL -> {
            Surface(
                modifier = modifier,
                shape = NmpfsUiDefaults.PillShape,
                color = AmberContainer,
                border = BorderStroke(1.dp, AmberPrimary.copy(alpha = 0.4f)),
            ) {
                Text(
                    text = "PARCIAL",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        TrackStatus.FAILED -> {
            Surface(
                modifier = modifier,
                shape = NmpfsUiDefaults.PillShape,
                color = ErrorContainer,
                border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = "ERROR",
                    style = MaterialTheme.typography.labelSmall,
                    color = ErrorRed,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        TrackStatus.SKIPPED -> {
            Surface(
                modifier = modifier,
                shape = NmpfsUiDefaults.PillShape,
                color = QueueChipBg,
            ) {
                Text(
                    text = "OMITIDA",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
        TrackStatus.PENDING -> {
            Surface(
                modifier = modifier,
                shape = NmpfsUiDefaults.PillShape,
                color = QueueChipBg,
            ) {
                Text(
                    text = "COLA",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
fun AmberChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) AmberPrimary else ObsidianSurfaceElevated,
        animationSpec = tween(180),
        label = "chipBg_$label",
    )
    val fgColor by animateColorAsState(
        targetValue = if (selected) AmberOnPrimary else TextPrimary,
        animationSpec = tween(180),
        label = "chipFg_$label",
    )
    Box(
        modifier = modifier
            .height(36.dp)
            .clip(NmpfsUiDefaults.ChipShape)
            .then(
                if (!selected) Modifier.border(1.dp, ObsidianBorder, NmpfsUiDefaults.ChipShape)
                else Modifier
            )
            .drawBehind { drawRect(color = bgColor) }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fgColor,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun NmpfsSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AmberPrimary,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = ObsidianTrackBg,
                uncheckedBorderColor = ObsidianBorder,
            ),
        )
    }
}

@Composable
fun ConnectionRow(
    title: String,
    subtitle: String,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (isActive) SuccessGreen else ObsidianBorder)
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun ObsidianBottomBar(
    selectedTab: Int,
    queueBadgeCount: Int,
    queueIsRunning: Boolean,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    data class NavEntry(val label: String, val icon: ImageVector)
    val items = remember {
        listOf(
            NavEntry("Descargar", Icons.Default.Download),
            NavEntry("Explorar", Icons.Default.Explore),
            NavEntry("Biblioteca", Icons.Default.LibraryMusic),
            NavEntry("Cola", Icons.AutoMirrored.Filled.QueueMusic),
            NavEntry("Ajustes", Icons.Default.Settings),
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = ObsidianNavBg,
    ) {
        Column {
            HorizontalDivider(thickness = 1.dp, color = ObsidianBorder.copy(alpha = 0.7f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { idx, entry ->
                    val isSelected = idx == selectedTab
                    val pillColor by animateColorAsState(
                        targetValue = if (isSelected) AmberContainer else Color.Transparent,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "navPill_$idx",
                    )
                    val tint by animateColorAsState(
                        targetValue = if (isSelected) AmberPrimary else TextSecondary,
                        animationSpec = tween(180),
                        label = "navTint_$idx",
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(
                                role = Role.Tab,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onTabSelected(idx) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(44.dp)
                                .height(30.dp)
                                .clip(NmpfsUiDefaults.PillShape)
                                .drawBehind { drawRect(color = pillColor) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = entry.icon,
                                contentDescription = entry.label,
                                tint = tint,
                                modifier = Modifier.size(20.dp),
                            )
                            if (idx == 3 && queueBadgeCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(end = 6.dp, top = 4.dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (queueIsRunning) AmberPrimary else ErrorRed)
                                )
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = entry.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
