package com.jakob.esputils.ir

/** The well-known buttons. Remotes name them in many ways, the keypad and the code search need one. */
enum class IrKey(vararg val aliases: String) {
    POWER("power", "pwr", "on_off", "onoff", "power_toggle", "standby", "power_on_off", "pow"),
    POWER_ON("power_on", "on", "pwr_on", "poweron"),
    POWER_OFF("power_off", "off", "pwr_off", "poweroff"),
    MUTE("mute", "muting", "vol_mute"),
    VOL_UP("vol_up", "vol+", "volume_up", "volume+", "vol_u", "volup", "v+", "master_vol+", "volume_+"),
    VOL_DOWN("vol_dn", "vol-", "vol_down", "volume_down", "volume-", "voldown", "vol_d", "v-", "master_vol-", "volume_-", "volume_dn"),
    CH_UP("ch_next", "ch_up", "ch+", "channel_up", "channel+", "chup", "prog+", "p+", "program_up", "prog_up"),
    CH_DOWN("ch_prev", "ch_down", "ch_dn", "ch-", "channel_down", "channel-", "chdown", "prog-", "p-", "program_down", "prog_down"),
    UP("up", "arrow_up", "cursor_up", "nav_up", "up_arrow"),
    DOWN("down", "dn", "arrow_down", "cursor_down", "nav_down", "down_arrow"),
    LEFT("left", "arrow_left", "cursor_left", "nav_left", "left_arrow"),
    RIGHT("right", "arrow_right", "cursor_right", "nav_right", "right_arrow"),
    OK("ok", "enter", "select", "center", "ok_enter", "enter_ok", "ok/enter"),
    BACK("back", "return", "esc", "exit"),
    HOME("home", "smart_hub", "smart", "hub"),
    MENU("menu", "settings", "setup", "options", "option"),
    SOURCE("source", "input", "src", "inputs", "sources", "input_source", "input_select", "tv_input"),
    PLAY_PAUSE("play_pause", "play/pause", "playpause", "pause_play", "play"),
    PAUSE("pause"),
    STOP("stop"),
    PREVIOUS("prev", "previous", "skip_back", "rewind", "rew", "backward", "track_prev"),
    NEXT("next", "skip_forward", "forward", "fast_forward", "ff", "track_next"),
    DIGIT_0("0"), DIGIT_1("1"), DIGIT_2("2"), DIGIT_3("3"), DIGIT_4("4"),
    DIGIT_5("5"), DIGIT_6("6"), DIGIT_7("7"), DIGIT_8("8"), DIGIT_9("9"),
    RED("red", "r"), GREEN("green", "g"), BLUE("blue", "b"), WHITE("white", "w"),
    YELLOW("yellow"), ORANGE("orange"), PINK("pink"), PURPLE("purple", "violet"), CYAN("cyan", "turquoise"),
    BRIGHTER("bright_up", "brightness_up", "brighter", "bright+", "brightness+", "dim_up", "brightness_+", "bright_+"),
    DARKER("bright_down", "brightness_dn", "brightness_down", "darker", "dim", "bright-", "brightness-", "dim_down", "bright_dn", "dimmer", "brightness_-", "bright_-"),
    FLASH("flash"), STROBE("strobe"), FADE("fade"), SMOOTH("smooth"),
    BASS_UP("bass_up", "bass+", "sub_up", "bass_+"),
    BASS_DOWN("bass_dn", "bass_down", "bass-", "sub_dn", "bass_-"),
    BLUETOOTH("bluetooth", "bt");

    companion object {
        private val byAlias = entries.flatMap { key -> key.aliases.map { it to key } }.toMap()
        private val separators = Regex("[\\s_]+")

        fun of(name: String): IrKey? = byAlias[name.trim().lowercase().replace(separators, "_")]

        /** The best button per key: the alias listed first wins, e.g. "Power" over "Standby". */
        fun assign(buttons: List<IrButton>): Map<IrKey, IrButton> {
            val best = mutableMapOf<IrKey, Pair<Int, IrButton>>()
            for (button in buttons) {
                val key = of(button.name) ?: continue
                val rank = key.aliases.indexOf(button.name.trim().lowercase().replace(separators, "_"))
                if (rank < (best[key]?.first ?: Int.MAX_VALUE)) best[key] = rank to button
            }
            return best.mapValues { it.value.second }
        }
    }
}
