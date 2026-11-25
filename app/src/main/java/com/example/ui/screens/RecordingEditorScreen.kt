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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
                text = "Back",
                onClick = onBack,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                testTag = "editor_back_btn"
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Recording Editor — ${recording.name}",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = WinPalette.TitleBarText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${commands.size} keyboard events • Total ${commands.sumOf { it.delayBeforeMs }} ms",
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
                text = "+ Add Command",
                onClick = { showAddDialog = true },
                isPrimary = true,
                testTag = "editor_add_btn",
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
            WindowsButton(
                text = if (selectedIds.size == commands.size && commands.isNotEmpty()) "Deselect All" else "Select All",
                onClick = {
                    selectedIds = if (selectedIds.size == commands.size) emptySet()
                    else commands.map { it.id }.toSet()
                },
                enabled = commands.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
            WindowsButton(
                text = "Copy Selected (${selectedIds.size})",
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
                text = "Set Delay (${selectedIds.size})",
                onClick = { showBatchDelayDialog = true },
                enabled = selectedIds.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
            )
            WindowsButton(
                text = "Delete (${selectedIds.size})",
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
                Text("Sel", fontSize = 11.5.sp, modifier = Modifier.width(30.dp), color = WinPalette.TextPrimary)
                Text("#", fontSize = 11.5.sp, modifier = Modifier.width(28.dp), color = WinPalette.TextPrimary)
                Text("Key / Text", fontSize = 11.5.sp, modifier = Modifier.weight(1f), color = WinPalette.TextPrimary)
                Text("Delay", fontSize = 11.5.sp, modifier = Modifier.width(62.dp), color = WinPalette.TextPrimary)
                Text("Actions", fontSize = 11.5.sp, modifier = Modifier.width(126.dp), color = WinPalette.TextPrimary)
            }

            if (commands.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No commands in this recording. Tap '+ Add Command' or Record keys.",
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
                                    KeyActionType.TEXT_CHAR -> "Type: \"${cmd.textValue}\""
                                    KeyActionType.SPECIAL_KEY -> "Key: ${cmd.keyLabel}"
                                    KeyActionType.SHORTCUT -> "Shortcut: ${cmd.keyLabel}"
                                    KeyActionType.DELAY -> "Wait Delay"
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
                                    text = "At ${cmd.timestampMs} ms • ${cmd.type.name}",
                                    fontSize = 10.5.sp,
                                    color = WinPalette.TextSecondary
                                )
                            }
                            Text(
                                text = "${cmd.delayBeforeMs} ms",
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
                                    desc = "Move Up",
                                    enabled = index > 0
                                ) {
                                    val mutable = commands.toMutableList()
                                    val item = mutable.removeAt(index)
                                    mutable.add(index - 1, item)
                                    commit(mutable)
                                }
                                SmallEditorIconBtn(
                                    icon = Icons.Default.ArrowDownward,
                                    desc = "Move Down",
                                    enabled = index < commands.lastIndex
                                ) {
                                    val mutable = commands.toMutableList()
                                    val item = mutable.removeAt(index)
                                    mutable.add(index + 1, item)
                                    commit(mutable)
                                }
                                SmallEditorIconBtn(
                                    icon = Icons.Default.Edit,
                                    desc = "Edit"
                                ) {
                                    editingCommand = cmd
                                }
                                SmallEditorIconBtn(
                                    icon = Icons.Default.ContentCopy,
                                    desc = "Duplicate"
                                ) {
                                    val mutable = commands.toMutableList()
                                    mutable.add(index + 1, cmd.copy(id = UUID.randomUUID().toString()))
                                    commit(mutable)
                                }
                                SmallEditorIconBtn(
                                    icon = Icons.Default.Delete,
                                    desc = "Delete",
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
                    Text("Set Delay for ${selectedIds.size} Selected Commands", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Delay (ms):", fontSize = 13.sp)
                        WindowsNumericUpDown(value = batchDelay, onValueChange = { batchDelay = it }, range = 0..60000, width = 90.dp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WindowsButton("Apply", onClick = {
                            commit(commands.map { if (it.id in selectedIds) it.copy(delayBeforeMs = batchDelay.toLong()) else it })
                            showBatchDelayDialog = false
                        }, isPrimary = true)
                        WindowsButton("Cancel", onClick = { showBatchDelayDialog = false })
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
                Text("Edit Command (${initial.type.name})", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (initial.type == KeyActionType.TEXT_CHAR) {
                    Text("Text / Character:", fontSize = 12.5.sp)
                    WindowsTextBox(
                        value = textValue,
                        onValueChange = { textValue = it },
                        modifier = Modifier.fillMaxWidth().height(34.dp)
                    )
                } else {
                    Text("Key: ${initial.keyLabel}", fontSize = 13.sp, color = WinPalette.AccentBlue)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Delay before command (ms):", fontSize = 12.5.sp)
                    WindowsNumericUpDown(value = delayMs, onValueChange = { delayMs = it }, range = 0..60000, width = 88.dp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WindowsButton(
                        text = "Save",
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
                    WindowsButton("Cancel", onClick = onDismiss)
                }
            }
        }
    }
}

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
        Triple(KeyEvent.KEYCODE_ENTER, "Enter (Send)", "\n"),
        Triple(KeyEvent.KEYCODE_ENTER, "Shift + Enter (Newline)", "\n"),
        Triple(KeyEvent.KEYCODE_SPACE, "Space", " "),
        Triple(KeyEvent.KEYCODE_TAB, "Tab", "\t"),
        Triple(KeyEvent.KEYCODE_DEL, "Backspace", ""),
        Triple(KeyEvent.KEYCODE_DPAD_UP, "Arrow Up", ""),
        Triple(KeyEvent.KEYCODE_DPAD_DOWN, "Arrow Down", ""),
        Triple(KeyEvent.KEYCODE_DPAD_LEFT, "Arrow Left", ""),
        Triple(KeyEvent.KEYCODE_DPAD_RIGHT, "Arrow Right", ""),
        Triple(KeyEvent.KEYCODE_MOVE_HOME, "Home", ""),
        Triple(KeyEvent.KEYCODE_MOVE_END, "End", ""),
        Triple(KeyEvent.KEYCODE_PAGE_UP, "Page Up", ""),
        Triple(KeyEvent.KEYCODE_PAGE_DOWN, "Page Down", ""),
        Triple(KeyEvent.KEYCODE_FORWARD_DEL, "Delete", ""),
        Triple(KeyEvent.KEYCODE_ESCAPE, "Escape", "")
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
                Text("Add Keyboard Command", fontSize = 14.sp, fontWeight = FontWeight.Medium)

                WindowsRadioButton(mode == KeyActionType.TEXT_CHAR, "Type Text (Arabic / English / Symbols)", { mode = KeyActionType.TEXT_CHAR })
                WindowsRadioButton(mode == KeyActionType.SPECIAL_KEY, "Special Key (Enter, Space, Tab, Arrows...)", { mode = KeyActionType.SPECIAL_KEY })
                WindowsRadioButton(mode == KeyActionType.SHORTCUT, "Keyboard Shortcut (Ctrl / Alt / Shift + Key)", { mode = KeyActionType.SHORTCUT })
                WindowsRadioButton(mode == KeyActionType.DELAY, "Delay / Pause Only", { mode = KeyActionType.DELAY })

                when (mode) {
                    KeyActionType.TEXT_CHAR -> {
                        WindowsTextBox(
                            value = textInput,
                            onValueChange = { textInput = it },
                            placeholder = "Enter text to type (splits per keystroke)...",
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        )
                    }
                    KeyActionType.SPECIAL_KEY -> {
                        WindowsDropdownBox(
                            selectedLabel = specialKeys[selectedSpecialIdx].second,
                            options = specialKeys.map { it.second },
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
                            Text("Key (A-Z, 0-9):", fontSize = 12.5.sp)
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
                    Text("Delay (ms):", fontSize = 12.5.sp)
                    WindowsNumericUpDown(value = delayMs, onValueChange = { delayMs = it }, range = 0..60000, width = 88.dp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WindowsButton(
                        text = "Add",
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
                                    val (code, lbl, txt) = specialKeys[selectedSpecialIdx]
                                    val mods = if (lbl.startsWith("Shift +")) KeyboardKeyMapper.MOD_SHIFT else 0
                                    listOf(
                                        KeyboardCommand(
                                            type = KeyActionType.SPECIAL_KEY,
                                            keyCode = code,
                                            keyLabel = lbl,
                                            textValue = txt,
                                            modifiers = mods,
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
                    WindowsButton("Cancel", onClick = onDismiss)
                }
            }
        }
    }
}
