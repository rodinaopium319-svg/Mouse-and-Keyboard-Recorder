package com.example.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.R
import com.example.data.model.KeyActionType
import com.example.data.model.KeyboardCommand
import com.example.data.model.MacroRecording
import com.example.engine.KeyboardKeyMapper
import com.example.ui.components.WindowsButton
import com.example.ui.components.WindowsCheckbox
import com.example.ui.components.WindowsDropdownBox
import com.example.ui.components.WindowsNumericUpDown
import com.example.ui.components.WindowsRadioButton
import com.example.ui.components.WindowsTextBox
import com.example.ui.localizedLabel
import com.example.ui.theme.WinPalette
import java.util.UUID

@Composable
fun RecordingEditorScreen(
    recording: MacroRecording,
    onUpdateCommands: (List<KeyboardCommand>) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    var commands by remember(recording.id, recording.commands) { mutableStateOf(recording.commands) }
    var selectedIds by remember(recording.id) { mutableStateOf<Set<String>>(emptySet()) }
    var editingCommand by remember { mutableStateOf<KeyboardCommand?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showBatchDelayDialog by remember { mutableStateOf(false) }

    fun commit(newList: List<KeyboardCommand>) {
        var ts = 0L
        val recalculated = newList.map { cmd ->
            ts += cmd.delayBeforeMs.coerceAtLeast(0L)
            cmd.copy(timestampMs = ts)
        }
        commands = recalculated
        onUpdateCommands(recalculated)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WinPalette.ClientBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(WinPalette.TitleBarBg)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WindowsButton(
                text = stringResource(R.string.action_back),
                onClick = onBack,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                testTag = "editor_back_btn"
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.editor_title_format, recording.name),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = WinPalette.TitleBarText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(
                        R.string.editor_subtitle_format,
                        commands.size,
                        commands.sumOf { it.delayBeforeMs }
                    ),
                    fontSize = 11.sp,
                    color = WinPalette.TextSecondary
                )
            }
        }
        HorizontalDivider(color = WinPalette.MenuBorder)

        // Editor Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WindowsButton(
                text = stringResource(R.string.editor_add_command),
                onClick = { showAddDialog = true },
                isPrimary = true,
                testTag = "editor_add_btn",
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
            WindowsButton(
                text = if (selectedIds.size == commands.size && commands.isNotEmpty()) {
                    stringResource(R.string.editor_deselect_all)
                } else {
                    stringResource(R.string.editor_select_all)
                },
                onClick = {
                    selectedIds = if (selectedIds.size == commands.size) emptySet()
                    else commands.map { it.id }.toSet()
                },
                enabled = commands.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
            WindowsButton(
                text = stringResource(R.string.editor_copy_selected, selectedIds.size),
                onClick = {
                    val clones = commands.filter { it.id in selectedIds }
                        .map { it.copy(id = UUID.randomUUID().toString()) }
                    commit(commands + clones)
                    selectedIds = emptySet()
                },
                enabled = selectedIds.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
            WindowsButton(
                text = stringResource(R.string.editor_set_delay, selectedIds.size),
                onClick = { showBatchDelayDialog = true },
                enabled = selectedIds.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
            WindowsButton(
                text = stringResource(R.string.editor_delete_selected, selectedIds.size),
                onClick = {
                    commit(commands.filterNot { it.id in selectedIds })
                    selectedIds = emptySet()
                },
                enabled = selectedIds.isNotEmpty(),
                accentColor = WinPalette.RecordRed,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        // Commands Table
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .padding(bottom = 8.dp)
                .background(Color.White)
                .border(1.dp, WinPalette.TableOuterBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(WinPalette.TableHeaderBg)
                    .border(0.5.dp, WinPalette.TableHeaderBorder)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(R.string.editor_col_sel), fontSize = 11.5.sp, modifier = Modifier.width(30.dp), color = WinPalette.TextPrimary)
                Text("#", fontSize = 11.5.sp, modifier = Modifier.width(28.dp), color = WinPalette.TextPrimary)
                Text(stringResource(R.string.editor_col_key_text), fontSize = 11.5.sp, modifier = Modifier.weight(1f), color = WinPalette.TextPrimary)
                Text(stringResource(R.string.editor_col_delay), fontSize = 11.5.sp, modifier = Modifier.width(62.dp), color = WinPalette.TextPrimary)
                Text(stringResource(R.string.editor_col_actions), fontSize = 11.5.sp, modifier = Modifier.width(126.dp), color = WinPalette.TextPrimary)
            }

            if (commands.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.editor_empty_msg),
                        fontSize = 12.5.sp,
                        color = WinPalette.TextDisabled
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(commands, key = { _, item -> item.id }) { index, cmd ->
                        val checked = cmd.id in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (checked) WinPalette.ButtonHoverBg else Color.White)
                                .border(0.5.dp, Color(0xFFEEEEEE))
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.width(30.dp)) {
                                WindowsCheckbox(
                                    checked = checked,
                                    label = "",
                                    onCheckedChange = { isChk ->
                                        selectedIds = if (isChk) selectedIds + cmd.id else selectedIds - cmd.id
                                    }
                                )
                            }
                            Text(
                                text = "${index + 1}",
                                fontSize = 11.5.sp,
                                color = WinPalette.TextSecondary,
                                modifier = Modifier.width(28.dp)
                            )
                            Column(modifier = Modifier.weight(1f).padding(end = 4.dp)) {
                                val title = when (cmd.type) {
                                    KeyActionType.TEXT_CHAR -> stringResource(R.string.editor_row_type, cmd.textValue)
                                    KeyActionType.SPECIAL_KEY -> stringResource(R.string.editor_row_key, cmd.keyLabel)
                                    KeyActionType.SHORTCUT -> stringResource(R.string.editor_row_shortcut, cmd.keyLabel)
                                    KeyActionType.DELAY -> stringResource(R.string.editor_row_wait_delay)
                                }
                                Text(
                                    text = title,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = WinPalette.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.editor_row_timestamp, cmd.timestampMs, cmd.type.localizedLabel()),
                                    fontSize = 10.5.sp,
                                    color = WinPalette.TextSecondary
                                )
                            }
                            Text(
                                text = stringResource(R.string.editor_row_delay_ms, cmd.delayBeforeMs),
                                fontSize = 11.5.sp,
                                color = WinPalette.AccentBlue,
                                modifier = Modifier.width(62.dp)
                            )
                            Row(
                                modifier = Modifier.width(126.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SmallEditorIconBtn(
                                    icon = Icons.Default.ArrowUpward,
                                    desc = stringResource(R.string.cd_move_up),
                                    enabled = index > 0
                                ) {
                                    val mutable = commands.toMutableList()
                                    val item = mutable.removeAt(index)
                                    mutable.add(index - 1, item)
                                    commit(mutable)
                                }
                                SmallEditorIconBtn(
                                    icon = Icons.Default.ArrowDownward,
                                    desc = stringResource(R.string.cd_move_down),
                                    enabled = index < commands.lastIndex
                                ) {
                                    val mutable = commands.toMutableList()
                                    val item = mutable.removeAt(index)
                                    mutable.add(index + 1, item)
                                    commit(mutable)
                                }
                                SmallEditorIconBtn(
                                    icon = Icons.Default.Edit,
                                    desc = stringResource(R.string.action_edit)
                                ) {
                                    editingCommand = cmd
                                }
                                SmallEditorIconBtn(
                                    icon = Icons.Default.ContentCopy,
                                    desc = stringResource(R.string.action_duplicate)
                                ) {
                                    val mutable = commands.toMutableList()
                                    mutable.add(index + 1, cmd.copy(id = UUID.randomUUID().toString()))
                                    commit(mutable)
                                }
                                SmallEditorIconBtn(
                                    icon = Icons.Default.Delete,
                                    desc = stringResource(R.string.action_delete),
                                    tint = WinPalette.RecordRed
                                ) {
                                    commit(commands.filterNot { it.id == cmd.id })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingCommand?.let { cmd ->
        CommandEditDialog(
            initial = cmd,
            onDismiss = { editingCommand = null },
            onSave = { updated ->
                commit(commands.map { if (it.id == updated.id) updated else it })
                editingCommand = null
            }
        )
    }

    if (showAddDialog) {
        AddCommandDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { newCmds ->
                commit(commands + newCmds)
                showAddDialog = false
            }
        )
    }

    if (showBatchDelayDialog) {
        var batchDelay by remember { mutableStateOf(100) }
        Dialog(onDismissRequest = { showBatchDelayDialog = false }) {
            Surface(
                color = WinPalette.ClientBg,
                border = BorderStroke(1.dp, WinPalette.TableOuterBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.editor_batch_delay_title, selectedIds.size), fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.overlay_delay_ms_label), fontSize = 13.sp)
                        WindowsNumericUpDown(value = batchDelay, onValueChange = { batchDelay = it }, range = 0..60000, width = 90.dp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WindowsButton(stringResource(R.string.action_apply), onClick = {
                            commit(commands.map { if (it.id in selectedIds) it.copy(delayBeforeMs = batchDelay.toLong()) else it })
                            showBatchDelayDialog = false
                        }, isPrimary = true)
                        WindowsButton(stringResource(R.string.action_cancel), onClick = { showBatchDelayDialog = false })
                    }
                }
            }
        }
    }
}

@Composable
private fun SmallEditorIconBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    desc: String,
    enabled: Boolean = true,
    tint: Color = WinPalette.TextPrimary,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(23.dp)
            .background(if (enabled) WinPalette.ButtonBg else Color(0xFFF3F3F3), RoundedCornerShape(1.dp))
            .border(1.dp, if (enabled) WinPalette.ButtonBorder else Color(0xFFDDDDDD))
            .clickable(enabled = enabled, onClickLabel = desc, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = desc,
            tint = if (enabled) tint else WinPalette.TextDisabled,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun CommandEditDialog(
    initial: KeyboardCommand,
    onDismiss: () -> Unit,
    onSave: (KeyboardCommand) -> Unit
) {
    var textValue by remember { mutableStateOf(initial.textValue) }
    var delayMs by remember { mutableStateOf(initial.delayBeforeMs.toInt()) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = WinPalette.ClientBg,
            border = BorderStroke(1.dp, WinPalette.TableOuterBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.editor_edit_command_title, initial.type.localizedLabel()), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (initial.type == KeyActionType.TEXT_CHAR) {
                    Text(stringResource(R.string.editor_label_text_char), fontSize = 12.5.sp)
                    WindowsTextBox(
                        value = textValue,
                        onValueChange = { textValue = it },
                        modifier = Modifier.fillMaxWidth().height(34.dp)
                    )
                } else {
                    Text(stringResource(R.string.editor_row_key, initial.keyLabel), fontSize = 13.sp, color = WinPalette.AccentBlue)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.editor_label_delay_before), fontSize = 12.5.sp)
                    WindowsNumericUpDown(value = delayMs, onValueChange = { delayMs = it }, range = 0..60000, width = 88.dp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WindowsButton(
                        text = stringResource(R.string.action_save),
                        isPrimary = true,
                        onClick = {
                            onSave(
                                initial.copy(
                                    textValue = textValue,
                                    keyLabel = if (initial.type == KeyActionType.TEXT_CHAR) textValue.ifEmpty { " " } else initial.keyLabel,
                                    delayBeforeMs = delayMs.toLong()
                                )
                            )
                        }
                    )
                    WindowsButton(stringResource(R.string.action_cancel), onClick = onDismiss)
                }
            }
        }
    }
}

private data class SpecialKeyOption(
    val keyCode: Int,
    val canonicalLabel: String,
    val displayLabel: String,
    val textValue: String,
    val modifiers: Int = 0
)

@Composable
private fun AddCommandDialog(
    onDismiss: () -> Unit,
    onAdd: (List<KeyboardCommand>) -> Unit
) {
    var mode by remember { mutableStateOf(KeyActionType.TEXT_CHAR) }
    var textInput by remember { mutableStateOf("") }
    var delayMs by remember { mutableStateOf(80) }
    var specialExpanded by remember { mutableStateOf(false) }

    val specialKeys = listOf(
        SpecialKeyOption(KeyEvent.KEYCODE_ENTER, "Enter (Send)", stringResource(R.string.special_key_enter_send), "\n"),
        SpecialKeyOption(KeyEvent.KEYCODE_ENTER, "Shift + Enter (Newline)", stringResource(R.string.special_key_shift_enter), "\n", KeyboardKeyMapper.MOD_SHIFT),
        SpecialKeyOption(KeyEvent.KEYCODE_SPACE, "Space", stringResource(R.string.special_key_space), " "),
        SpecialKeyOption(KeyEvent.KEYCODE_TAB, "Tab", stringResource(R.string.special_key_tab), "\t"),
        SpecialKeyOption(KeyEvent.KEYCODE_DEL, "Backspace", stringResource(R.string.special_key_backspace), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_DPAD_UP, "Arrow Up", stringResource(R.string.special_key_arrow_up), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_DPAD_DOWN, "Arrow Down", stringResource(R.string.special_key_arrow_down), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_DPAD_LEFT, "Arrow Left", stringResource(R.string.special_key_arrow_left), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_DPAD_RIGHT, "Arrow Right", stringResource(R.string.special_key_arrow_right), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_MOVE_HOME, "Home", stringResource(R.string.special_key_home), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_MOVE_END, "End", stringResource(R.string.special_key_end), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_PAGE_UP, "Page Up", stringResource(R.string.special_key_page_up), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_PAGE_DOWN, "Page Down", stringResource(R.string.special_key_page_down), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_FORWARD_DEL, "Delete", stringResource(R.string.special_key_delete), ""),
        SpecialKeyOption(KeyEvent.KEYCODE_ESCAPE, "Escape", stringResource(R.string.special_key_escape), "")
    )
    var selectedSpecialIdx by remember { mutableStateOf(0) }
    var ctrlMod by remember { mutableStateOf(true) }
    var altMod by remember { mutableStateOf(false) }
    var shiftMod by remember { mutableStateOf(false) }
    var shortcutKeyChar by remember { mutableStateOf("C") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = WinPalette.ClientBg,
            border = BorderStroke(1.dp, WinPalette.TableOuterBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.editor_add_dialog_title), fontSize = 14.sp, fontWeight = FontWeight.Medium)

                WindowsRadioButton(mode == KeyActionType.TEXT_CHAR, stringResource(R.string.editor_add_mode_text), { mode = KeyActionType.TEXT_CHAR })
                WindowsRadioButton(mode == KeyActionType.SPECIAL_KEY, stringResource(R.string.editor_add_mode_special), { mode = KeyActionType.SPECIAL_KEY })
                WindowsRadioButton(mode == KeyActionType.SHORTCUT, stringResource(R.string.editor_add_mode_shortcut), { mode = KeyActionType.SHORTCUT })
                WindowsRadioButton(mode == KeyActionType.DELAY, stringResource(R.string.editor_add_mode_delay), { mode = KeyActionType.DELAY })

                when (mode) {
                    KeyActionType.TEXT_CHAR -> {
                        WindowsTextBox(
                            value = textInput,
                            onValueChange = { textInput = it },
                            placeholder = stringResource(R.string.editor_add_text_placeholder),
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        )
                    }
                    KeyActionType.SPECIAL_KEY -> {
                        WindowsDropdownBox(
                            selectedLabel = specialKeys[selectedSpecialIdx].displayLabel,
                            options = specialKeys.map { it.displayLabel },
                            onSelect = { selectedSpecialIdx = it },
                            expanded = specialExpanded,
                            onExpandedChange = { specialExpanded = it },
                            width = 180.dp
                        )
                    }
                    KeyActionType.SHORTCUT -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WindowsCheckbox(ctrlMod, "Ctrl", { ctrlMod = it })
                            WindowsCheckbox(altMod, "Alt", { altMod = it })
                            WindowsCheckbox(shiftMod, "Shift", { shiftMod = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.editor_add_key_char_label), fontSize = 12.5.sp)
                            WindowsTextBox(
                                value = shortcutKeyChar,
                                onValueChange = { shortcutKeyChar = it.uppercase().take(1) },
                                modifier = Modifier.width(56.dp).height(30.dp)
                            )
                        }
                    }
                    KeyActionType.DELAY -> Unit
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.overlay_delay_ms_label), fontSize = 12.5.sp)
                    WindowsNumericUpDown(value = delayMs, onValueChange = { delayMs = it }, range = 0..60000, width = 88.dp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WindowsButton(
                        text = stringResource(R.string.action_add),
                        isPrimary = true,
                        onClick = {
                            val list = when (mode) {
                                KeyActionType.TEXT_CHAR -> {
                                    textInput.map { ch ->
                                        KeyboardCommand(
                                            type = if (ch == ' ' || ch == '\n') KeyActionType.SPECIAL_KEY else KeyActionType.TEXT_CHAR,
                                            keyCode = when (ch) {
                                                ' ' -> KeyEvent.KEYCODE_SPACE
                                                '\n' -> KeyEvent.KEYCODE_ENTER
                                                else -> 0
                                            },
                                            keyLabel = when (ch) {
                                                ' ' -> "Space"
                                                '\n' -> "Enter"
                                                else -> ch.toString()
                                            },
                                            textValue = ch.toString(),
                                            delayBeforeMs = delayMs.toLong()
                                        )
                                    }
                                }
                                KeyActionType.SPECIAL_KEY -> {
                                    val opt = specialKeys[selectedSpecialIdx]
                                    listOf(
                                        KeyboardCommand(
                                            type = KeyActionType.SPECIAL_KEY,
                                            keyCode = opt.keyCode,
                                            keyLabel = opt.canonicalLabel,
                                            textValue = opt.textValue,
                                            modifiers = opt.modifiers,
                                            delayBeforeMs = delayMs.toLong()
                                        )
                                    )
                                }
                                KeyActionType.SHORTCUT -> {
                                    var mods = 0
                                    if (ctrlMod) mods = mods or KeyboardKeyMapper.MOD_CTRL
                                    if (altMod) mods = mods or KeyboardKeyMapper.MOD_ALT
                                    if (shiftMod) mods = mods or KeyboardKeyMapper.MOD_SHIFT
                                    val ch = shortcutKeyChar.firstOrNull() ?: 'C'
                                    val code = when (ch) {
                                        in 'A'..'Z' -> KeyEvent.KEYCODE_A + (ch - 'A')
                                        in '0'..'9' -> KeyEvent.KEYCODE_0 + (ch - '0')
                                        else -> KeyEvent.KEYCODE_C
                                    }
                                    listOf(
                                        KeyboardCommand(
                                            type = KeyActionType.SHORTCUT,
                                            keyCode = code,
                                            keyLabel = KeyboardKeyMapper.formatCombo(mods, code),
                                            modifiers = mods,
                                            delayBeforeMs = delayMs.toLong()
                                        )
                                    )
                                }
                                KeyActionType.DELAY -> {
                                    listOf(
                                        KeyboardCommand(
                                            type = KeyActionType.DELAY,
                                            keyLabel = "Delay",
                                            delayBeforeMs = delayMs.toLong()
                                        )
                                    )
                                }
                            }
                            if (list.isNotEmpty()) onAdd(list) else onDismiss()
                        }
                    )
                    WindowsButton(stringResource(R.string.action_cancel), onClick = onDismiss)
                }
            }
        }
    }
}
