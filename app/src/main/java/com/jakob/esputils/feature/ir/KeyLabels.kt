package com.jakob.esputils.feature.ir

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.jakob.esputils.R
import com.jakob.esputils.ir.IrKey
import com.jakob.esputils.ui.components.Icons

private val digits = listOf(
    IrKey.DIGIT_0, IrKey.DIGIT_1, IrKey.DIGIT_2, IrKey.DIGIT_3, IrKey.DIGIT_4,
    IrKey.DIGIT_5, IrKey.DIGIT_6, IrKey.DIGIT_7, IrKey.DIGIT_8, IrKey.DIGIT_9,
).withIndex().associate { (value, key) -> key to value.toString() }

/** A readable name for a button, translated where the meaning is known. */
@Composable
fun labelFor(button: String): String {
    val key = IrKey.of(button)
    digits[key]?.let { return it }
    val id = when (key) {
        IrKey.POWER -> R.string.key_power
        IrKey.POWER_ON -> R.string.key_on
        IrKey.POWER_OFF -> R.string.key_off
        IrKey.MUTE -> R.string.key_mute
        IrKey.VOL_UP -> R.string.key_vol_up
        IrKey.VOL_DOWN -> R.string.key_vol_down
        IrKey.CH_UP -> R.string.key_ch_up
        IrKey.CH_DOWN -> R.string.key_ch_down
        IrKey.UP -> R.string.key_up
        IrKey.DOWN -> R.string.key_down
        IrKey.LEFT -> R.string.key_left
        IrKey.RIGHT -> R.string.key_right
        IrKey.RED -> R.string.key_red
        IrKey.GREEN -> R.string.key_green
        IrKey.BLUE -> R.string.key_blue
        IrKey.WHITE -> R.string.key_white
        IrKey.YELLOW -> R.string.key_yellow
        IrKey.ORANGE -> R.string.key_orange
        IrKey.PINK -> R.string.key_pink
        IrKey.PURPLE -> R.string.key_purple
        IrKey.CYAN -> R.string.key_cyan
        IrKey.BRIGHTER -> R.string.key_brighter
        IrKey.DARKER -> R.string.key_darker
        else -> null
    }
    // Several names can mean the same key ("Exit", "Return"), those keep their own.
    return if (id != null) stringResource(id) else button.replace('_', ' ').trim().ifEmpty { button }
}

/** For keys that only show an icon. Names the function where [labelFor] keeps the name from the file. */
@Composable
fun spokenLabelFor(button: String): String = when (IrKey.of(button)) {
    IrKey.OK -> R.string.key_ok
    IrKey.BACK -> R.string.back
    IrKey.HOME -> R.string.key_home
    IrKey.MENU -> R.string.key_menu
    IrKey.SOURCE -> R.string.key_source
    IrKey.PLAY_PAUSE -> R.string.key_play_pause
    IrKey.PAUSE -> R.string.key_pause
    IrKey.STOP -> R.string.key_stop
    IrKey.PREVIOUS -> R.string.key_previous
    IrKey.NEXT -> R.string.key_next
    else -> null
}?.let { stringResource(it) } ?: labelFor(button)

fun iconFor(button: String?): ImageVector = button?.let { keyIcon(IrKey.of(it)) } ?: Icons.Waves

fun keyIcon(key: IrKey?): ImageVector? = when (key) {
    IrKey.POWER, IrKey.POWER_ON, IrKey.POWER_OFF -> Icons.Power
    IrKey.MUTE -> Icons.Mute
    IrKey.VOL_UP -> Icons.Plus
    IrKey.VOL_DOWN -> Icons.Minus
    IrKey.CH_UP, IrKey.UP -> Icons.Up
    IrKey.CH_DOWN, IrKey.DOWN -> Icons.Down
    IrKey.LEFT -> Icons.Left
    IrKey.RIGHT -> Icons.Right
    IrKey.OK -> Icons.Check
    IrKey.BACK -> Icons.Undo
    IrKey.HOME -> Icons.Home
    IrKey.MENU -> Icons.Menu
    IrKey.SOURCE -> Icons.Source
    IrKey.PLAY_PAUSE -> Icons.PlayPause
    IrKey.PAUSE -> Icons.Pause
    IrKey.STOP -> Icons.Stop
    IrKey.PREVIOUS -> Icons.Previous
    IrKey.NEXT -> Icons.Next
    IrKey.BLUETOOTH -> Icons.Bluetooth
    IrKey.BRIGHTER -> Icons.Sun
    IrKey.DARKER -> Icons.SunDim
    else -> null
}

fun keyColor(key: IrKey): Color? = when (key) {
    IrKey.RED -> Color(0xFFFF4D4D)
    IrKey.GREEN -> Color(0xFF43D66B)
    IrKey.BLUE -> Color(0xFF4D8DFF)
    IrKey.WHITE -> Color(0xFFF4F1EA)
    IrKey.YELLOW -> Color(0xFFFFD84D)
    IrKey.ORANGE -> Color(0xFFFF9A3D)
    IrKey.PINK -> Color(0xFFFF7AC6)
    IrKey.PURPLE -> Color(0xFFA56BFF)
    IrKey.CYAN -> Color(0xFF3DDCE8)
    else -> null
}

fun RemoteCategory.icon(): ImageVector = when (this) {
    RemoteCategory.TV -> Icons.Tv
    RemoteCategory.AUDIO -> Icons.Speaker
    RemoteCategory.PROJECTOR -> Icons.Projector
    RemoteCategory.LIGHT -> Icons.Bulb
    RemoteCategory.OTHER -> Icons.Remote
}

fun RemoteCategory.title(): Int = when (this) {
    RemoteCategory.TV -> R.string.category_tv
    RemoteCategory.AUDIO -> R.string.category_audio
    RemoteCategory.PROJECTOR -> R.string.category_projector
    RemoteCategory.LIGHT -> R.string.category_light
    RemoteCategory.OTHER -> R.string.category_other
}
