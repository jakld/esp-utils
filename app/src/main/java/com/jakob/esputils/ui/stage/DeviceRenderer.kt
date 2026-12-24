package com.jakob.esputils.ui.stage

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.Matrix
import android.view.Surface
import android.view.TextureView
import androidx.core.graphics.createBitmap
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndexBuffer
import com.google.android.filament.IndirectLight
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.SwapChainFlags
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.ToneMapper
import com.google.android.filament.VertexBuffer
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.android.UiHelper
import com.jakob.esputils.device.DeviceKind
import java.nio.ByteBuffer
import kotlin.math.atan

/** Where a model is right now. Filled again for every frame. */
class Pose {
    /** In the space of the view: millimetres at the size of the AtomS3, y up, z towards the viewer. */
    val place = FloatArray(16)

    /** Red, green and blue of each LED. */
    val leds = FloatArray(27)
    var light = 1f
    var press = 0f
    var knob = 0f
    var visible = false
}

/**
 * Draws the devices with Filament. Shadows, depth and the way of the LED light are part of the textures, so all that is
 * left to do here is reflections and colour, which every phone manages at full speed. Main thread only.
 */
class DeviceRenderer(context: Context) {
    val view = TextureView(context).apply { isOpaque = false }

    private val engine: Engine = Engine.Builder().backend(Engine.Backend.OPENGL).build()
    private val renderer: Renderer = engine.createRenderer()
    private val scene = engine.createScene()
    private val cameraEntity: Int = EntityManager.get().create()
    private val camera: Camera = engine.createCamera(cameraEntity)
    private val filamentView: View = engine.createView()
    private val colorGrading = ColorGrading.Builder().toneMapper(ToneMapper.PBRNeutral()).build(engine)
    private var swapChain: SwapChain? = null
    private var room: IndirectLight? = null
    private val textures = mutableListOf<Texture>()
    private val materials = mutableListOf<Material>()
    private val models = mutableMapOf<DeviceKind, Model>()
    private val painter = PanelPainter(context)

    private val helper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
        isOpaque = false
        renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let(engine::destroySwapChain)
                swapChain = engine.createSwapChain(surface, SwapChainFlags.CONFIG_TRANSPARENT)
            }

            override fun onDetachedFromSurface() {
                swapChain?.let {
                    engine.destroySwapChain(it)
                    engine.flushAndWait()
                    swapChain = null
                }
            }

            override fun onResized(width: Int, height: Int) {
                filamentView.viewport = Viewport(0, 0, width, height)
                val degrees = Math.toDegrees(2.0 * atan(HALF_HEIGHT / DISTANCE))
                camera.setProjection(degrees, width.toDouble() / height, 20.0, 400.0, Camera.Fov.VERTICAL)
            }
        }
    }

    init {
        camera.lookAt(0.0, 0.0, DISTANCE, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
        camera.setExposure(1f)
        renderer.clearOptions = Renderer.ClearOptions().apply {
            clear = true
            clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        }
        filamentView.also {
            it.scene = scene
            it.camera = camera
            it.blendMode = View.BlendMode.TRANSLUCENT
            it.colorGrading = colorGrading
            it.isShadowingEnabled = false
            it.antiAliasing = View.AntiAliasing.NONE
            it.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply {
                enabled = true
                sampleCount = 4
            }
            it.bloomOptions = View.BloomOptions().apply {
                enabled = true
                strength = 0.16f
                levels = 5
                resolution = 256
                threshold = false
            }
            it.dithering = View.Dithering.TEMPORAL
        }
        helper.attachTo(view)
    }

    private inner class Model(val leds: Int, val root: Int, val moving: Map<String, Int>, val look: MaterialInstance, val panel: Panel?) {
        var shown = false
        val entities = moving.values + listOfNotNull(panel?.entity)
    }

    private inner class Panel(val entity: Int, val material: MaterialInstance) {
        // Two in turns: the one on its way to the graphics chip must not change.
        private val bitmaps = Array(2) { createBitmap(PanelPainter.WIDTH, PanelPainter.HEIGHT) }
        private var next = 0
        private var drawn: PanelPicture? = null
        private val texture = Texture.Builder().width(PanelPainter.WIDTH).height(PanelPainter.HEIGHT).levels(4)
            .format(Texture.InternalFormat.SRGB8_A8).usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE).build(engine).also(textures::add)

        init {
            material.setParameter("picture", texture, sampler())
        }

        fun show(picture: PanelPicture) {
            if (picture == drawn) return
            drawn = picture
            val bitmap = bitmaps[next]
            next = 1 - next
            painter.draw(picture, bitmap)
            TextureHelper.setBitmap(engine, texture, 0, bitmap)
            texture.generateMipmaps(engine)
        }
    }

    // Loading

    fun setRoom(data: ByteBuffer) {
        data.getInt()  // "EUL1"
        val size = data.getInt()
        val levels = data.getInt()
        val cube = Texture.Builder().width(size).height(size).levels(levels).sampler(Texture.Sampler.SAMPLER_CUBEMAP)
            .format(Texture.InternalFormat.R11F_G11F_B10F).build(engine).also(textures::add)
        for (level in 0 until levels) {
            val edge = size shr level
            val bytes = edge * edge * 4 * 6
            val pixels = data.slice().apply { limit(bytes) }
            data.position(data.position() + bytes)
            cube.setImage(engine, level, 0, 0, 0, edge, edge, 6, Texture.PixelBufferDescriptor(pixels, Texture.Format.RGB, Texture.Type.UINT_10F_11F_11F_REV))
        }
        room = IndirectLight.Builder().reflections(cube).irradiance(1, floatArrayOf(0f, 0f, 0f)).intensity(1f).build(engine).also { scene.indirectLight = it }
    }

    private fun material(assets: AssetManager, name: String): Material = ModelAssets.read(assets, "models/$name.filamat").let { data ->
        Material.Builder().payload(data, data.remaining()).build(engine).also(materials::add)
    }

    private var deviceMaterial: Material? = null

    fun add(model: ModelAssets, assets: AssetManager) {
        val material = deviceMaterial ?: material(assets, "device").also { deviceMaterial = it }
        val look = material.createInstance().apply {
            setParameter("look", texture(model.look, srgb = true), sampler())
            val black = if (model.light.size < 3) texture(createBitmap(1, 1).apply { eraseColor(Color.BLACK) }, srgb = false) else null
            listOf("ledsA", "ledsB", "ledsC").forEachIndexed { i, name ->
                setParameter(name, model.light.getOrNull(i)?.let { texture(it, srgb = false) } ?: checkNotNull(black), sampler())
            }
        }
        val transforms = engine.transformManager
        val root = EntityManager.get().create().also { transforms.create(it) }
        val moving = model.parts.associate { part ->
            val corners = VertexBuffer.Builder().bufferCount(1).vertexCount(part.vertices)
                .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, ModelAssets.STRIDE)
                .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.SHORT4, 12, ModelAssets.STRIDE)
                .normalized(VertexBuffer.VertexAttribute.TANGENTS)
                .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 20, ModelAssets.STRIDE)
                .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.UBYTE4, 28, ModelAssets.STRIDE)
                .normalized(VertexBuffer.VertexAttribute.COLOR)
                .build(engine).apply { setBufferAt(engine, 0, part.corners) }
            val triangles = IndexBuffer.Builder().indexCount(part.indices)
                .bufferType(if (part.wide) IndexBuffer.Builder.IndexType.UINT else IndexBuffer.Builder.IndexType.USHORT)
                .build(engine).apply { setBuffer(engine, part.triangles) }
            part.name to renderable(root, corners, triangles, look, part.min, part.max)
        }
        val panel = if (model.kind == DeviceKind.T_EMBED) Panel(quad(root, assets), panelMaterial) else null
        models[model.kind] = Model(model.leds, root, moving, look, panel)
    }

    private lateinit var panelMaterial: MaterialInstance

    /** The visible area of the display, a hair above the glass. */
    private fun quad(root: Int, assets: AssetManager): Int {
        val x0 = PANEL_X - PANEL_WIDTH / 2
        val x1 = PANEL_X + PANEL_WIDTH / 2
        val y = PANEL_HEIGHT / 2
        val corners = floatArrayOf(x0, -y, PANEL_Z, 0f, 1f, x1, -y, PANEL_Z, 1f, 1f, x1, y, PANEL_Z, 1f, 0f, x0, y, PANEL_Z, 0f, 0f)
        val data = ByteBuffer.allocateDirect(4 * 36).order(java.nio.ByteOrder.nativeOrder())
        for (i in 0..3) {
            for (k in 0..2) data.putFloat(corners[i * 5 + k])
            for (k in 0..3) data.putFloat(if (k == 3) 1f else 0f)
            for (k in 3..4) data.putFloat(corners[i * 5 + k])
        }
        val vertices = VertexBuffer.Builder().bufferCount(1).vertexCount(4)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, 36)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 12, 36)
            .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 28, 36)
            .build(engine).apply { setBufferAt(engine, 0, data.flip()) }
        val order = ByteBuffer.allocateDirect(12).order(java.nio.ByteOrder.nativeOrder())
        for (i in intArrayOf(0, 1, 2, 0, 2, 3)) order.putShort(i.toShort())
        val triangles = IndexBuffer.Builder().indexCount(6).bufferType(IndexBuffer.Builder.IndexType.USHORT).build(engine).apply { setBuffer(engine, order.flip()) }
        panelMaterial = material(assets, "display").createInstance()
        return renderable(root, vertices, triangles, panelMaterial, floatArrayOf(x0, -y, PANEL_Z - 0.1f), floatArrayOf(x1, y, PANEL_Z + 0.1f))
    }

    private fun renderable(root: Int, corners: VertexBuffer, triangles: IndexBuffer, material: MaterialInstance, min: FloatArray, max: FloatArray): Int {
        val entity = EntityManager.get().create()
        RenderableManager.Builder(1)
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, corners, triangles)
            .material(0, material)
            .boundingBox(com.google.android.filament.Box((min[0] + max[0]) / 2, (min[1] + max[1]) / 2, (min[2] + max[2]) / 2, (max[0] - min[0]) / 2, (max[1] - min[1]) / 2, (max[2] - min[2]) / 2))
            .castShadows(false).receiveShadows(false)
            .build(engine, entity)
        val transforms = engine.transformManager
        if (!transforms.hasComponent(entity)) transforms.create(entity)
        transforms.setParent(transforms.getInstance(entity), transforms.getInstance(root))
        return entity
    }

    private fun texture(bitmap: Bitmap, srgb: Boolean): Texture {
        val levels = 32 - maxOf(bitmap.width, bitmap.height).countLeadingZeroBits()
        val texture = Texture.Builder().width(bitmap.width).height(bitmap.height).levels(levels)
            .format(if (srgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8)
            .usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE).build(engine)
        TextureHelper.setBitmap(engine, texture, 0, bitmap)
        if (levels > 1) texture.generateMipmaps(engine)
        textures += texture
        return texture
    }

    private fun sampler() = TextureSampler(TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR, TextureSampler.MagFilter.LINEAR, TextureSampler.WrapMode.CLAMP_TO_EDGE).apply { anisotropy = 4f }

    // Drawing

    private val local = FloatArray(16)

    fun frame(nanos: Long, poses: Map<DeviceKind, Pose>, picture: PanelPicture, brightness: Float) {
        val target = swapChain ?: return
        if (!helper.isReadyToRender) return
        var light = 0f
        for ((kind, model) in models) {
            val pose = poses.getValue(kind)
            if (pose.visible != model.shown) {
                model.shown = pose.visible
                model.entities.forEach { if (pose.visible) scene.addEntity(it) else scene.removeEntities(intArrayOf(it)) }
            }
            if (!pose.visible) continue
            light = maxOf(light, pose.light)
            val transforms = engine.transformManager
            transforms.setTransform(transforms.getInstance(model.root), pose.place)
            model.moving["button"]?.let { move(it) { Matrix.translateM(local, 0, 0f, 0f, -0.55f * pose.press) } }
            model.moving["knob"]?.let {
                move(it) {
                    Matrix.translateM(local, 0, KNOB_X, 0f, -0.9f * pose.press)
                    Matrix.rotateM(local, 0, -18f * pose.knob, 0f, 0f, 1f)
                    Matrix.translateM(local, 0, -KNOB_X, 0f, 0f)
                }
            }
            model.look.setParameter("light", pose.light)
            model.look.setParameter("led", MaterialInstance.FloatElement.FLOAT3, pose.leds, 0, 9)
            model.panel?.let {
                it.show(picture)
                it.material.setParameter("level", brightness)
            }
        }
        room?.intensity = light
        if (!renderer.beginFrame(target, nanos)) return
        renderer.render(filamentView)
        renderer.endFrame()
    }

    private inline fun move(entity: Int, build: () -> Unit) {
        Matrix.setIdentityM(local, 0)
        build()
        engine.transformManager.setTransform(engine.transformManager.getInstance(entity), local)
    }

    /** Users first, then what they used. The engine insists on this order. */
    fun destroy() {
        helper.detach()
        for (model in models.values) {
            for (entity in model.entities + model.root) {
                scene.removeEntities(intArrayOf(entity))
                engine.destroyEntity(entity)
                EntityManager.get().destroy(entity)
            }
            engine.destroyMaterialInstance(model.look)
            model.panel?.let { engine.destroyMaterialInstance(it.material) }
        }
        models.clear()
        scene.indirectLight = null
        room?.let(engine::destroyIndirectLight)
        materials.forEach(engine::destroyMaterial)
        textures.forEach(engine::destroyTexture)
        engine.destroyView(filamentView)
        engine.destroyColorGrading(colorGrading)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
        engine.destroyRenderer(renderer)
        engine.destroy()  // Takes the meshes along.
    }

    companion object {
        /** Distance of the eye and what fits above and below the middle, both in millimetres. */
        const val DISTANCE = 84.0
        const val HALF_HEIGHT = 20.64 * 1.15
        const val KNOB_X = 29.5f
        private const val PANEL_X = -9.9f
        private const val PANEL_Z = -0.39f
        private const val PANEL_WIDTH = 42.6f
        private const val PANEL_HEIGHT = 22.6f

        init {
            Filament.init()
        }
    }
}
