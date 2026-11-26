package com.example.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.R
import com.example.data.model.DurationUnit
import com.example.data.model.EnterKeyBehavior
import com.example.data.model.KeyActionType
import com.example.data.model.MacroPlaybackSettings
import com.example.data.model.ShortcutAction
import com.example.data.model.TimingMode
import com.example.data.model.WindowsKeyboardLayout

@Composable
fun DurationUnit.localizedLabel(): String = when (this) {
    DurationUnit.SECOND -> stringResource(R.string.unit_second)
    DurationUnit.MINUTE -> stringResource(R.string.unit_minute)
    DurationUnit.HOUR -> stringResource(R.string.unit_hour)
}

@Composable
fun EnterKeyBehavior.localizedLabel(): String = when (this) {
    EnterKeyBehavior.SEND_MESSAGE -> stringResource(R.string.enter_behavior_send)
    EnterKeyBehavior.INSERT_NEWLINE -> stringResource(R.string.enter_behavior_newline)
}

@Composable
fun WindowsKeyboardLayout.localizedLabel(): String =
    localizedLabel(LocalContext.current)

fun WindowsKeyboardLayout.localizedLabel(context: Context): String = when (this) {
    WindowsKeyboardLayout.AUTO_DETECT -> context.getString(R.string.layout_auto_detect)
    WindowsKeyboardLayout.ARABIC_101 -> context.getString(R.string.layout_arabic_101)
    WindowsKeyboardLayout.ENGLISH_US -> context.getString(R.string.layout_english_us)
}

@Composable
fun KeyActionType.localizedLabel(): String = when (this) {
    KeyActionType.TEXT_CHAR -> stringResource(R.string.action_type_text)
    KeyActionType.SPECIAL_KEY -> stringResource(R.string.action_type_special)
    KeyActionType.SHORTCUT -> stringResource(R.string.action_type_shortcut)
    KeyActionType.DELAY -> stringResource(R.string.action_type_delay)
}

@Composable
fun ShortcutAction.localizedTitle(): String = when (this) {
    ShortcutAction.START_RECORDING -> stringResource(R.string.shortcut_start_rec_title)
    ShortcutAction.PAUSE_RECORDING -> stringResource(R.string.shortcut_pause_rec_title)
    ShortcutAction.RESUME_RECORDING -> stringResource(R.string.shortcut_resume_rec_title)
    ShortcutAction.STOP_RECORDING -> stringResource(R.string.shortcut_stop_rec_title)
    ShortcutAction.START_PLAYBACK -> stringResource(R.string.shortcut_start_play_title)
    ShortcutAction.PAUSE_PLAYBACK -> stringResource(R.string.shortcut_pause_play_title)
    ShortcutAction.RESUME_PLAYBACK -> stringResource(R.string.shortcut_resume_play_title)
    ShortcutAction.STOP_PLAYBACK -> stringResource(R.string.shortcut_stop_play_title)
    ShortcutAction.REPEAT_PLAYBACK -> stringResource(R.string.shortcut_repeat_play_title)
    ShortcutAction.TOGGLE_FLOATING_WINDOW -> stringResource(R.string.shortcut_toggle_float_title)
    ShortcutAction.MINIMIZE_WINDOW -> stringResource(R.string.shortcut_minimize_title)
    ShortcutAction.RESTORE_WINDOW -> stringResource(R.string.shortcut_restore_title)
}

@Composable
fun ShortcutAction.localizedDescription(): String = when (this) {
    ShortcutAction.START_RECORDING -> stringResource(R.string.shortcut_start_rec_desc)
    ShortcutAction.PAUSE_RECORDING -> stringResource(R.string.shortcut_pause_rec_desc)
    ShortcutAction.RESUME_RECORDING -> stringResource(R.string.shortcut_resume_rec_desc)
    ShortcutAction.STOP_RECORDING -> stringResource(R.string.shortcut_stop_rec_desc)
    ShortcutAction.START_PLAYBACK -> stringResource(R.string.shortcut_start_play_desc)
    ShortcutAction.PAUSE_PLAYBACK -> stringResource(R.string.shortcut_pause_play_desc)
    ShortcutAction.RESUME_PLAYBACK -> stringResource(R.string.shortcut_resume_play_desc)
    ShortcutAction.STOP_PLAYBACK -> stringResource(R.string.shortcut_stop_play_desc)
    ShortcutAction.REPEAT_PLAYBACK -> stringResource(R.string.shortcut_repeat_play_desc)
    ShortcutAction.TOGGLE_FLOATING_WINDOW -> stringResource(R.string.shortcut_toggle_float_desc)
    ShortcutAction.MINIMIZE_WINDOW -> stringResource(R.string.shortcut_minimize_desc)
    ShortcutAction.RESTORE_WINDOW -> stringResource(R.string.shortcut_restore_desc)
}

@Composable
fun MacroPlaybackSettings.localizedSpeedDisplayLabel(): String =
    localizedSpeedDisplayLabel(LocalContext.current)

fun MacroPlaybackSettings.localizedSpeedDisplayLabel(context: Context): String {
    return if (timingMode == TimingMode.CUSTOM_SPEED) {
        val ms = effectiveCustomDelayMs()
        if (ms == 0L) context.getString(R.string.speed_display_max_os)
        else context.getString(R.string.speed_display_per_grapheme, ms)
    } else {
        val label = formatMultiplierLabel()
        if (label == "1X") context.getString(R.string.speed_display_1x_ref)
        else context.getString(R.string.speed_display_multiplier, label)
    }
}

@Composable
fun localizedExecutionPathLabel(raw: String): String =
    localizedExecutionPathLabel(LocalContext.current, raw)

fun localizedExecutionPathLabel(context: Context, raw: String): String = when (raw) {
    "Idle" -> context.getString(R.string.exec_path_idle)
    "Starting" -> context.getString(R.string.exec_path_starting)
    "Delay" -> context.getString(R.string.exec_path_delay)
    "Custom Hook" -> context.getString(R.string.exec_path_custom_hook)
    "Key-by-Key" -> context.getString(R.string.exec_path_key_by_key)
    "Hybrid IME (1-by-1)" -> context.getString(R.string.exec_path_hybrid_ime)
    "RSMKFastIME (1-by-1)" -> context.getString(R.string.exec_path_fast_ime)
    "RSMKFastIME (Focus Changed)" -> context.getString(R.string.exec_path_fast_ime_focus_changed)
    "RSMKFastIME (Disconnected)" -> context.getString(R.string.exec_path_fast_ime_disconnected)
    "RSMKFastIME (Lost)" -> context.getString(R.string.exec_path_fast_ime_lost)
    "Blocked (Password Field)" -> context.getString(R.string.exec_path_blocked_password)
    "Acc Fallback (1-by-1)" -> context.getString(R.string.exec_path_acc_fallback)
    "Acc (1-by-1)" -> context.getString(R.string.exec_path_acc)
    "In-App Preview" -> context.getString(R.string.exec_path_in_app_preview)
    "No Target" -> context.getString(R.string.exec_path_no_target)
    else -> raw
}

@Composable
fun localizedStopReason(raw: String): String =
    localizedStopReason(LocalContext.current, raw)

fun localizedStopReason(context: Context, raw: String): String {
    if (raw == "Stopped safely: password field detected.") {
        return context.getString(R.string.stop_reason_password)
    }
    if (raw == "Stopped safely: InputConnection lost during playback.") {
        return context.getString(R.string.stop_reason_ic_lost)
    }
    if (raw == "Stopped safely: no active InputConnection or Accessibility target.") {
        return context.getString(R.string.stop_reason_no_target)
    }
    Regex("""Stopped safely: editor focus changed from '(.*)' to '(.*)'\.""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.stop_reason_focus_changed_apps, m.groupValues[1], m.groupValues[2])
    }
    if (raw.startsWith("Stopped safely: editor focus changed")) {
        return context.getString(R.string.stop_reason_focus_changed)
    }
    Regex("""Stopped safely: InputConnection rejected grapheme '(.*)'\.""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.stop_reason_ic_rejected_char, m.groupValues[1])
    }
    if (raw.startsWith("Stopped safely: InputConnection rejected")) {
        return context.getString(R.string.stop_reason_ic_rejected)
    }
    Regex("""Stopped safely: failed to dispatch '(.*)' \((.*)\)\.""").matchEntire(raw)?.let { m ->
        val innerPath = localizedExecutionPathLabel(context, m.groupValues[2])
        return context.getString(R.string.stop_reason_dispatch_failed_cmd, m.groupValues[1], innerPath)
    }
    if (raw.startsWith("Stopped safely: failed to dispatch")) {
        return context.getString(R.string.stop_reason_dispatch_failed)
    }
    return raw
}

@Composable
fun localizedKeyBindingDisplayText(displayText: String): String =
    if (displayText == "Unassigned") stringResource(R.string.key_unassigned) else displayText

@Composable
fun localizedModifiersText(modsText: String): String =
    if (modsText == "None") stringResource(R.string.action_none) else modsText

@Composable
fun localizedDeviceName(name: String): String {
    if (name == "None detected") return stringResource(R.string.kb_none_detected)
    if (name == "Hardware / System Keyboard") return stringResource(R.string.kb_hardware_system)
    Regex("""External Keyboard #(\d+)""").matchEntire(name)?.let { m ->
        return stringResource(R.string.kb_ext_numbered, m.groupValues[1].toIntOrNull() ?: 1)
    }
    return name
}

@Composable
fun localizedConnectionType(type: String): String = when (type) {
    "Bluetooth" -> stringResource(R.string.kb_conn_bluetooth)
    "USB OTG / External" -> stringResource(R.string.kb_conn_usb_otg)
    "Built-in Hardware" -> stringResource(R.string.kb_conn_builtin)
    "External / Hardware" -> stringResource(R.string.kb_conn_external)
    "Virtual / In-App" -> stringResource(R.string.kb_conn_virtual)
    else -> type
}

@Composable
fun localizedCompatibilityNote(note: String): String = when (note) {
    "" -> stringResource(R.string.shortcuts_ready)
    "No shortcut assigned" -> stringResource(R.string.compat_unassigned)
    "Press another key alongside modifier..." -> stringResource(R.string.compat_press_alongside)
    "Android OS often intercepts Meta/Win/Cmd keys at system level." ->
        stringResource(R.string.compat_warn_meta)
    "Alt + Tab is reserved by Android for app switching." ->
        stringResource(R.string.compat_warn_alt_tab)
    "Ctrl + Alt + Delete may be intercepted by OS." ->
        stringResource(R.string.compat_warn_ctrl_alt_del)
    "System hardware navigation/power keys cannot be reliably overridden." ->
        stringResource(R.string.compat_warn_system_nav)
    "Single printable key without Ctrl/Alt/Shift will block normal typing when active." ->
        stringResource(R.string.compat_warn_single_printable)
    "Supported via USB OTG / Bluetooth with Accessibility Service enabled." ->
        stringResource(R.string.compat_supported)
    else -> note
}

@Composable
fun localizedRsmkErrorOrHint(raw: String): String =
    localizedRsmkErrorOrHint(LocalContext.current, raw)

fun localizedRsmkErrorOrHint(context: Context, raw: String): String {
    when (raw) {
        "File is empty (0 bytes)." -> return context.getString(R.string.rsmk_err_empty)
        "Missing RSMK binary magic header." -> return context.getString(R.string.rsmk_err_missing_magic)
        "ZIP / PK container header detected (50 4B)" -> return context.getString(R.string.rsmk_hint_zip)
        "UTF-16 LE BOM detected (FF FE)" -> return context.getString(R.string.rsmk_hint_utf16)
    }
    if (raw.startsWith("Unsupported file format:")) {
        return context.getString(R.string.rsmk_err_unsupported_format)
    }
    Regex("""Exceeded maximum nested container depth \((\d+)\)\.""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.rsmk_err_depth_num, m.groupValues[1].toIntOrNull() ?: 3)
    }
    if (raw.startsWith("Exceeded maximum nested container depth")) {
        return context.getString(R.string.rsmk_err_depth)
    }
    Regex("""File is too short \((\d+) bytes\) to be a valid Windows \.rsmk recording\.""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.rsmk_err_too_short_bytes, m.groupValues[1].toIntOrNull() ?: 0)
    }
    if (raw.startsWith("File is too short")) {
        return context.getString(R.string.rsmk_err_too_short)
    }
    Regex("""Unsupported Windows \.rsmk binary version: v(\d+) .*""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.rsmk_err_unsupported_version_num, m.groupValues[1].toIntOrNull() ?: 0)
    }
    if (raw.startsWith("Unsupported Windows .rsmk binary version")) {
        return context.getString(R.string.rsmk_err_unsupported_version)
    }
    Regex("""Could not locate a valid v(\d+) event record block inside '(.*)' \((\d+) bytes\)\. .*""").matchEntire(raw)?.let { m ->
        return context.getString(
            R.string.rsmk_err_no_record_block_ver,
            m.groupValues[1].toIntOrNull() ?: 1,
            m.groupValues[2],
            m.groupValues[3].toIntOrNull() ?: 0
        )
    }
    if (raw.startsWith("Could not locate a valid")) {
        return context.getString(R.string.rsmk_err_no_record_block)
    }
    Regex("""Invalid \.rsmk v(\d+) event stream alignment \(payload=(\d+), span=(\d+) bytes\)\.""").matchEntire(raw)?.let { m ->
        return context.getString(
            R.string.rsmk_err_stream_alignment_ver,
            m.groupValues[1].toIntOrNull() ?: 1,
            m.groupValues[2].toIntOrNull() ?: 0,
            m.groupValues[3].toIntOrNull() ?: 0
        )
    }
    if (raw.startsWith("Invalid .rsmk")) {
        return context.getString(R.string.rsmk_err_stream_alignment)
    }
    Regex("""Windows \.rsmk v(\d+) parsed \((\d+) records, (\d+) mouse/non-keyboard events ignored\), but it contains 0 keyboard commands to import\.""").matchEntire(raw)?.let { m ->
        return context.getString(
            R.string.rsmk_err_zero_keyboard_cmds_ver,
            m.groupValues[1].toIntOrNull() ?: 1,
            m.groupValues[2].toIntOrNull() ?: 0,
            m.groupValues[3].toIntOrNull() ?: 0
        )
    }
    if (raw.contains("0 keyboard commands to import")) {
        return context.getString(R.string.rsmk_err_zero_keyboard_cmds)
    }
    Regex("""Failed to extract ZIP archive '(.*)': (.*)\.""").matchEntire(raw)?.let { m ->
        val detail = if (m.groupValues[2] == "corrupt or encrypted ZIP") {
            context.getString(R.string.rsmk_err_zip_corrupt_encrypted)
        } else {
            m.groupValues[2]
        }
        return context.getString(R.string.rsmk_err_zip_extract_file, m.groupValues[1], detail)
    }
    if (raw.startsWith("Failed to extract ZIP archive")) {
        return context.getString(R.string.rsmk_err_zip_extract)
    }
    Regex("""ZIP archive '(.*)' contains no \.rsmk, \.json, \.hex, or \.txt recording files\.""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.rsmk_err_zip_empty_file, m.groupValues[1])
    }
    if (raw.startsWith("ZIP archive") && raw.contains("contains no")) {
        return context.getString(R.string.rsmk_err_zip_empty)
    }
    Regex("""No supported recording found inside ZIP archive '(.*)'\.""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.rsmk_err_zip_no_supported_file, m.groupValues[1])
    }
    if (raw.startsWith("No supported recording found inside ZIP")) {
        return context.getString(R.string.rsmk_err_zip_no_supported)
    }
    Regex("""ASCII header signature: "(.*)"""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.rsmk_hint_ascii_sig, m.groupValues[1])
    }
    if (raw.startsWith("ASCII header signature")) {
        return context.getString(R.string.rsmk_hint_ascii)
    }
    Regex("""Binary container \((\d+) bytes total\)""").matchEntire(raw)?.let { m ->
        return context.getString(R.string.rsmk_hint_binary, m.groupValues[1].toIntOrNull() ?: 0)
    }
    return raw
}

fun localizedSourceContainer(context: Context, raw: String): String {
    return raw.split(" -> ").joinToString(" -> ") { part ->
        when {
            part.startsWith("ZIP: ") -> context.getString(R.string.rsmk_container_zip, part.removePrefix("ZIP: "))
            part.startsWith("Base64: ") -> context.getString(R.string.rsmk_container_base64, part.removePrefix("Base64: "))
            part.startsWith("HEX: ") -> context.getString(R.string.rsmk_container_hex, part.removePrefix("HEX: "))
            else -> part
        }
    }
}
