package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Minimize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.WinPalette

@Composable
fun WindowsAppGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        // Classic Windows mini film/window icon in blue
        drawRect(
            color = WinPalette.TitleBarIconBlue,
            topLeft = Offset(0f, h * 0.1f),
            size = Size(w, h * 0.8f)
        )
        drawRect(
            color = Color.White,
            topLeft = Offset(w * 0.14f, h * 0.24f),
            size = Size(w * 0.30f, h * 0.22f)
        )
        drawRect(
            color = Color.White,
            topLeft = Offset(w * 0.54f, h * 0.24f),
            size = Size(w * 0.32f, h * 0.52f)
        )
        drawRect(
            color = Color.White,
            topLeft = Offset(w * 0.14f, h * 0.54f),
            size = Size(w * 0.30f, h * 0.22f)
        )
    }
}

@Composable
fun WindowsTitleBar(
    title: String,
    onMinimizeToMini: () -> Unit,
    onToggleFloat: () -> Unit,
    onCloseOrExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(WinPalette.TitleBarBg)
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WindowsAppGlyph()
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            color = WinPalette.TitleBarText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        CaptionButton(
            tag = "title_minimize_btn",
            contentDescription = stringResource(R.string.cd_minimize_to_mini),
            onClick = onMinimizeToMini
        ) {
            Icon(
                imageVector = Icons.Default.Minimize,
                contentDescription = null,
                tint = WinPalette.TitleBarText,
                modifier = Modifier.size(15.dp)
            )
        }
        CaptionButton(
            tag = "title_float_btn",
            contentDescription = stringResource(R.string.cd_open_floating_window),
            onClick = onToggleFloat
        ) {
            Icon(
                imageVector = Icons.Default.CropSquare,
                contentDescription = null,
                tint = WinPalette.TitleBarText,
                modifier = Modifier.size(14.dp)
            )
        }
        CaptionButton(
            tag = "title_close_btn",
            contentDescription = stringResource(R.string.cd_close_window),
            isClose = true,
            onClick = onCloseOrExit
        ) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = null,
                tint = WinPalette.TitleBarText,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun CaptionButton(
    tag: String,
    contentDescription: String,
    isClose: Boolean = false,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val bg = when {
        pressed && isClose -> Color(0xFFE81123)
        pressed -> Color(0xFFE5E5E5)
        else -> Color.Transparent
    }
    Box(
        modifier = Modifier
            .testTag(tag)
            .width(44.dp)
            .fillMaxHeight()
            .background(bg)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = contentDescription,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
fun WindowsButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "",
    enabled: Boolean = true,
    isPrimary: Boolean = false,
    accentColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val bg = when {
        !enabled -> Color(0xFFECECEC)
        pressed -> WinPalette.ButtonPressedBg
        isPrimary -> WinPalette.ButtonBg
        else -> WinPalette.ButtonBg
    }
    val borderColor = when {
        !enabled -> Color(0xFFCCCCCC)
        pressed || isPrimary -> WinPalette.AccentBlue
        else -> WinPalette.ButtonBorder
    }
    val borderWidth = if (isPrimary || pressed) 1.5.dp else 1.dp

    Surface(
        modifier = modifier
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .defaultMinSize(minHeight = 36.dp)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        color = bg,
        shape = RoundedCornerShape(1.dp),
        border = BorderStroke(borderWidth, borderColor)
    ) {
        Box(
            modifier = Modifier.padding(contentPadding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = when {
                    !enabled -> WinPalette.TextDisabled
                    accentColor != null -> accentColor
                    else -> WinPalette.TextPrimary
                },
                fontSize = 13.sp,
                fontWeight = if (isPrimary) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun WindowsRadioButton(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    Row(
        modifier = modifier
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .defaultMinSize(minHeight = 34.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) WinPalette.AccentBlue else Color(0xFF555555),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(WinPalette.AccentBlue)
                )
            }
        }
        if (label.isNotEmpty()) {
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                color = WinPalette.TextPrimary,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
fun WindowsCheckbox(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    testTag: String = ""
) {
    Row(
        modifier = modifier
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .defaultMinSize(minHeight = 34.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 2.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .background(
                    color = when {
                        !enabled -> Color(0xFFE6E6E6)
                        checked -> WinPalette.AccentBlue
                        else -> Color.White
                    },
                    shape = RoundedCornerShape(1.dp)
                )
                .border(
                    width = 1.dp,
                    color = when {
                        !enabled -> Color(0xFFB5B5B5)
                        checked -> WinPalette.AccentBlue
                        else -> Color(0xFF555555)
                    },
                    shape = RoundedCornerShape(1.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        if (label.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                color = if (enabled) WinPalette.TextPrimary else WinPalette.TextDisabled,
                fontSize = 13.sp,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
fun WindowsNumericUpDown(
    value: Int,
    onValueChange: (Int) -> Unit,
    range: IntRange = 0..9999,
    enabled: Boolean = true,
    width: Dp = 74.dp,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    Row(
        modifier = modifier
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .width(width)
            .height(28.dp)
            .background(if (enabled) WinPalette.InputBg else Color(0xFFF3F3F3))
            .border(1.dp, if (enabled) WinPalette.InputBorder else Color(0xFFD0D0D0)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = value.toString(),
            onValueChange = { raw ->
                val digits = raw.filter { it.isDigit() }
                if (digits.isEmpty()) {
                    onValueChange(range.first)
                } else {
                    digits.toIntOrNull()?.let { parsed ->
                        onValueChange(parsed.coerceIn(range))
                    }
                }
            },
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(
                color = if (enabled) WinPalette.TextPrimary else WinPalette.TextDisabled,
                fontSize = 13.sp
            ),
            cursorBrush = SolidColor(WinPalette.AccentBlue),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 6.dp)
        )
        Column(
            modifier = Modifier
                .width(19.dp)
                .fillMaxHeight()
                .border(width = 0.5.dp, color = Color(0xFFD0D0D0))
                .background(Color(0xFFEDEDED))
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(enabled = enabled) {
                        onValueChange((value + 1).coerceIn(range))
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowUp,
                    contentDescription = stringResource(R.string.cd_increment),
                    tint = if (enabled) WinPalette.TextPrimary else WinPalette.TextDisabled,
                    modifier = Modifier.size(13.dp)
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(Color(0xFFC8C8C8))
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clickable(enabled = enabled) {
                        onValueChange((value - 1).coerceIn(range))
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_decrement),
                    tint = if (enabled) WinPalette.TextPrimary else WinPalette.TextDisabled,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
fun WindowsDropdownBox(
    selectedLabel: String,
    options: List<String>,
    onSelect: (Int) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    width: Dp = 92.dp,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .width(width)
                .height(28.dp)
                .background(if (enabled) WinPalette.InputBg else Color(0xFFEFEFEF))
                .border(1.dp, if (enabled) WinPalette.InputBorder else Color(0xFFD0D0D0))
                .clickable(enabled = enabled) { onExpandedChange(true) }
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = selectedLabel,
                color = if (enabled) WinPalette.TextPrimary else WinPalette.TextDisabled,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = if (enabled) WinPalette.TextSecondary else WinPalette.TextDisabled,
                modifier = Modifier.size(16.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.background(Color.White)
        ) {
            options.forEachIndexed { idx, opt ->
                DropdownMenuItem(
                    text = { Text(opt, fontSize = 13.sp, color = WinPalette.TextPrimary) },
                    onClick = {
                        onSelect(idx)
                        onExpandedChange(false)
                    }
                )
            }
        }
    }
}

@Composable
fun WindowsGroupBox(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .border(1.dp, WinPalette.GroupBoxBorder, RoundedCornerShape(1.dp))
                .padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
            content = content
        )
        Text(
            text = " $title ",
            color = WinPalette.TextPrimary,
            fontSize = 12.5.sp,
            modifier = Modifier
                .offset(x = 8.dp, y = 0.dp)
                .background(WinPalette.ClientBg)
        )
    }
}

@Composable
fun WindowsTrackBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "",
    leftLabel: String = stringResource(R.string.trackbar_slow),
    centerLabel: String = stringResource(R.string.trackbar_normal),
    rightLabel: String = stringResource(R.string.trackbar_fast),
    tickCount: Int = 10
) {
    val clamped = value.coerceIn(0f, 1f)
    val safeTicks = tickCount.coerceIn(2, 24)
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
                .fillMaxWidth()
                .height(34.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val padPx = 12.dp.toPx()
                        val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                        val ratio = ((offset.x - padPx) / usable).coerceIn(0f, 1f)
                        onValueChange(ratio)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val padPx = 12.dp.toPx()
                        val usable = (size.width - padPx * 2f).coerceAtLeast(1f)
                        val ratio = ((change.position.x - padPx) / usable).coerceIn(0f, 1f)
                        onValueChange(ratio)
                    }
                }
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val padPx = 12.dp.toPx()
                val usableWidth = (size.width - padPx * 2f).coerceAtLeast(1f)
                val centerY = size.height / 2f

                // Top & bottom tick marks matching Windows TrackBar
                for (i in 0..safeTicks) {
                    val tx = padPx + (usableWidth * i / safeTicks)
                    drawLine(
                        color = Color(0xFFB5B5B5),
                        start = Offset(tx, centerY - 12.dp.toPx()),
                        end = Offset(tx, centerY - 7.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = Color(0xFFB5B5B5),
                        start = Offset(tx, centerY + 7.dp.toPx()),
                        end = Offset(tx, centerY + 12.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // Track groove
                drawRect(
                    color = Color(0xFFE7E7E7),
                    topLeft = Offset(padPx, centerY - 2.dp.toPx()),
                    size = Size(usableWidth, 4.dp.toPx())
                )
                drawRect(
                    color = Color(0xFFD0D0D0),
                    topLeft = Offset(padPx, centerY - 2.dp.toPx()),
                    size = Size(usableWidth, 1.dp.toPx())
                )

                // Classic blue Windows 10 rectangular TrackBar thumb
                val thumbW = 9.dp.toPx()
                val thumbH = 18.dp.toPx()
                val thumbX = padPx + usableWidth * clamped - thumbW / 2f
                drawRect(
                    color = WinPalette.AccentBlue,
                    topLeft = Offset(thumbX, centerY - thumbH / 2f),
                    size = Size(thumbW, thumbH)
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(leftLabel, fontSize = 11.5.sp, color = WinPalette.TextPrimary)
            Text(centerLabel, fontSize = 11.5.sp, color = WinPalette.TextPrimary)
            Text(rightLabel, fontSize = 11.5.sp, color = WinPalette.TextPrimary)
        }
    }
}

@Composable
fun WindowsTextBox(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    placeholder: String = "",
    testTag: String = ""
) {
    Box(
        modifier = modifier
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier)
            .background(WinPalette.InputBg)
            .border(1.dp, WinPalette.InputBorder)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty() && placeholder.isNotEmpty()) {
            Text(
                text = placeholder,
                color = WinPalette.TextDisabled,
                fontSize = 13.sp
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            readOnly = readOnly,
            singleLine = singleLine,
            textStyle = TextStyle(color = WinPalette.TextPrimary, fontSize = 13.sp),
            cursorBrush = SolidColor(WinPalette.AccentBlue),
            modifier = Modifier.fillMaxWidth()
        )
    }
}
