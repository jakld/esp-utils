package com.jakob.esputils.device

/** The supported devices, in the order of the start screen. [wire] is how they introduce themselves in their advertisements. */
enum class DeviceKind(val wire: Int, val title: String, val shortName: String) {
    ATOM_S3(1, "AtomS3 Lite", "AtomS3"),
    T_EMBED(2, "T-Embed CC1101", "T-Embed");

    companion object {
        /** Firmware 2.0 says nothing about itself and only runs on the AtomS3. */
        fun of(wire: Int?): DeviceKind = entries.firstOrNull { it.wire == wire } ?: ATOM_S3
    }
}
