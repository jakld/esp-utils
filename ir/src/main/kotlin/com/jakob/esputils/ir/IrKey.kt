package com.jakob.esputils.ir

/** The well-known buttons. Remotes name them in many ways, the keypad and the code search need one. */
enum class IrKey(vararg val aliases: String) {
    POWER("power", "pwr", "on_off", "onoff", "power_toggle", "standby", "power_on_off", "pow"),
    POWER_ON("power_on", "on", "pwr_on", "poweron"),
    POWER_OFF("power_off", "off", "pwr_off", "poweroff"),
    MUTE("mute", "muting", "vol_mute"),
    VOL_UP("vol_up", "vol+", "volume_up", "volume+", "vol_u", "volup", "v+", "master_vol+", "volume_+", "+_volume", "vol_plus", "volume_plus"),
    VOL_DOWN("vol_dn", "vol-", "vol_down", "volume_down", "volume-", "voldown", "vol_d", "v-", "master_vol-", "volume_-", "volume_dn", "-_volume", "vol_minus", "volume_minus", "vol_min"),
    CH_UP("ch_next", "ch_up", "ch+", "channel_up", "channel+", "chup", "prog+", "p+", "program_up", "prog_up", "p_max", "p_up", "pr+"),
    CH_DOWN("ch_prev", "ch_down", "ch_dn", "ch-", "channel_down", "channel-", "chdown", "prog-", "p-", "program_down", "prog_down", "p_min", "p_down", "p_dn", "pr-"),
    UP("up", "arrow_up", "cursor_up", "nav_up", "up_arrow"),
    DOWN("down", "dn", "arrow_down", "cursor_down", "nav_down", "down_arrow"),
    LEFT("left", "arrow_left", "cursor_left", "nav_left", "left_arrow"),
    RIGHT("right", "arrow_right", "cursor_right", "nav_right", "right_arrow"),
    OK("ok", "enter", "select", "center", "ok_enter", "enter_ok", "ok/enter"),
    BACK("back", "return", "esc", "exit"),
    HOME("home", "smart_hub", "smart", "hub"),
    MENU("menu", "settings", "setup", "options", "option"),
    SOURCE("source", "input", "src", "inputs", "sources", "input_source", "input_select", "tv_input"),
    PLAY_PAUSE("play_pause", "play/pause", "playpause", "pause_play", "play_pa", "play"),
    PAUSE("pause"),
    STOP("stop"),
    PREVIOUS("prev", "previous", "skip_back", "rewind", "rew", "backward", "track_prev", "prev_track", "previous_track", "track_back", "reverse", "fast_ba"),
    NEXT("next", "skip_forward", "forward", "fast_forward", "ff", "track_next", "next_track", "track_fwd", "fastforward", "fast_fwd", "fast_fo", "fwd", "skip_fwd"),
    DIGIT_0("0"), DIGIT_1("1"), DIGIT_2("2"), DIGIT_3("3"), DIGIT_4("4"),
    DIGIT_5("5"), DIGIT_6("6"), DIGIT_7("7"), DIGIT_8("8"), DIGIT_9("9"),
    RED("red", "r"), GREEN("green", "g"), BLUE("blue", "b"), WHITE("white", "w"),
    YELLOW("yellow"), ORANGE("orange"), PINK("pink"), PURPLE("purple", "violet"), CYAN("cyan", "turquoise"),
    BRIGHTER("bright_up", "brightness_up", "brighter", "bright+", "brightness+", "dim_up", "brightness_+", "bright_+", "brighten", "light_up", "dim+"),
    DARKER("bright_down", "brightness_dn", "brightness_down", "darker", "dim", "bright-", "brightness-", "dim_down", "bright_dn", "dimmer", "brightness_-", "bright_-", "light_down", "light_dn", "dim-"),
    FLASH("flash"), STROBE("strobe"), FADE("fade"), SMOOTH("smooth"),
    BASS_UP("bass_up", "bass+", "sub_up", "bass_+"),
    BASS_DOWN("bass_dn", "bass_down", "bass-", "sub_dn", "bass_-"),
    BLUETOOTH("bluetooth", "bt");

    companion object {
        private val byAlias = entries.flatMap { key -> key.aliases.map { it to key } }.toMap()
        private val separators = Regex("[\\s_]+")

        private val prefixes = listOf("num_", "digit_", "number_", "color_", "colour_", "key_", "btn_")

        fun of(name: String): IrKey? = byAlias[normalize(name)]

        private fun normalize(name: String): String {
            val plain = name.trim().lowercase().replace(separators, "_")
            // "Num_1" and "Color_red" are the plain keys with a group in front.
            val prefix = prefixes.firstOrNull { plain.startsWith(it) } ?: return plain
            return plain.removePrefix(prefix).takeIf { it in byAlias } ?: plain
        }

        /** The best button per key: the alias listed first wins, e.g. "Power" over "Standby". */
        fun assign(buttons: List<IrButton>): Map<IrKey, IrButton> {
            val best = mutableMapOf<IrKey, Pair<Int, IrButton>>()
            for (button in buttons) {
                val key = of(button.name) ?: continue
                val rank = key.aliases.indexOf(normalize(button.name))
                if (rank < (best[key]?.first ?: Int.MAX_VALUE)) best[key] = rank to button
            }
            return best.mapValues { it.value.second }
        }
    }
}
