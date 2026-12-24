package com.jakob.esputils.ui.stage

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.jakob.esputils.device.DeviceKind
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One moving part: 32 bytes per corner, then the triangles. */
class MeshPart(val name: String, val vertices: Int, val indices: Int, val wide: Boolean, val corners: ByteBuffer, val triangles: ByteBuffer, val min: FloatArray, val max: FloatArray)

/** A device as made by tools/models/bake.py, ready to be handed to the graphics chip. */
class ModelAssets(val kind: DeviceKind, val leds: Int, val parts: List<MeshPart>, val look: Bitmap, val light: List<Bitmap>) {
    companion object {
        fun load(assets: AssetManager, kind: DeviceKind): ModelAssets {
            val name = "models/" + kind.asset
            val data = read(assets, "$name.mesh")
            require(data.getInt() == MAGIC) { "not a mesh" }
            val head = ByteArray(data.getInt()).also(data::get)
            val start = data.position()
            val json = JSONObject(String(head))
            val list = json.getJSONArray("parts")
            val parts = List(list.length()) { i ->
                val part = list.getJSONObject(i)
                val at = start + part.getInt("at")
                val vertices = part.getInt("vertices")
                val indices = part.getInt("indices")
                val wide = part.getBoolean("wide")
                fun cut(from: Int, size: Int) = data.duplicate().run {
                    position(from).limit(from + size)
                    slice().order(ByteOrder.nativeOrder())
                }
                fun three(key: String) = part.getJSONArray(key).let { v -> FloatArray(3) { v.getDouble(it).toFloat() } }
                MeshPart(part.getString("name"), vertices, indices, wide, cut(at, vertices * STRIDE), cut(at + vertices * STRIDE, indices * if (wide) 4 else 2), three("min"), three("max"))
            }
            val leds = json.getInt("leds")
            return ModelAssets(kind, leds, parts, picture(assets, "${name}_look.webp"), List((leds + 2) / 3) { picture(assets, "${name}_led$it.webp") })
        }

        private fun picture(assets: AssetManager, name: String): Bitmap =
            assets.open(name).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }) } ?: error("cannot read $name")

        fun read(assets: AssetManager, name: String): ByteBuffer {
            val bytes = assets.open(name).use { it.readBytes() }
            return ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.LITTLE_ENDIAN).put(bytes).apply { flip() }
        }

        const val STRIDE = 32
        private const val MAGIC = 0x314D5545  // "EUM1"
    }
}

private val DeviceKind.asset get() = when (this) {
    DeviceKind.ATOM_S3 -> "atom_s3"
    DeviceKind.T_EMBED -> "t_embed"
}
