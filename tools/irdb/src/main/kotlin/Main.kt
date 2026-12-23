import com.jakob.esputils.ir.IrButton
import com.jakob.esputils.ir.IrFile
import com.jakob.esputils.ir.IrKey
import com.jakob.esputils.ir.WaveLimits
import com.jakob.esputils.ir.toWave
import java.io.File

/**
 * Converts a checkout of https://github.com/Lucaslhm/Flipper-IRDB (CC0) into the app's assets:
 * one `.ir` text per brand, remotes separated by `# remote:` lines, plus `index.tsv`.
 *
 *     ./gradlew :tools:irdb:run --args="/path/to/Flipper-IRDB /path/to/app/src/main/assets/irdb"
 */
private val categories = mapOf(
    "tv" to listOf("TVs"),
    "audio" to listOf("SoundBars", "Audio_and_Video_Receivers", "Speakers"),
    "projector" to listOf("Projectors"),
    "light" to listOf("LED_Lighting"),
)

private data class Remote(val brand: String, val model: String, val buttons: List<IrButton>)

fun main(args: Array<String>) {
    val source = File(args[0])
    val target = File(args[1])
    target.deleteRecursively()
    val index = StringBuilder()
    var skipped = 0
    var remotes = 0
    for ((category, folders) in categories) {
        val all = folders.flatMap { folder ->
            val root = source.resolve(folder)
            root.walkTopDown().filter { it.extension == "ir" }.sorted().mapNotNull { file ->
                val parsed = IrFile.parse(file.readText())
                skipped += parsed.skipped
                val buttons = parsed.buttons.filter { WaveLimits.accepts(it.code.toWave()) }.distinctBy { it.name }
                val path = file.relativeTo(root).path.split('/')
                val brand = if (path.size > 1) path[0] else file.nameWithoutExtension.substringBefore('_')
                Remote(brandName(brand), modelName(brand, file.nameWithoutExtension), buttons).takeIf { buttons.isNotEmpty() }
            }
        }
        // By file name, so spellings such as "LG" and "Lg" end up together instead of overwriting each other.
        for ((slug, group) in all.groupBy { slug(it.brand) }.toSortedMap()) {
            val brand = group.groupingBy { it.brand }.eachCount().maxBy { it.value }.key
            val models = mutableSetOf<String>()
            val out = StringBuilder()
            // Identical remotes appear under several model names. The one with the most buttons comes first.
            for (remote in group.distinctBy { r -> r.buttons.map { it.code }.toSet() }.sortedByDescending { it.buttons.size }) {
                val model = generateSequence(1) { it + 1 }.map { if (it == 1) remote.model else "${remote.model} ($it)" }.first(models::add)
                out.append("# remote: ").append(model).append('\n')
                out.append(IrFile.write(remote.buttons).lineSequence().drop(2).filter { it != "#" }.joinToString("\n"))
                val keys = IrKey.assign(remote.buttons).size
                index.append(listOf(category, brand, model, slug, remote.buttons.size, keys).joinToString("\t")).append('\n')
                remotes++
            }
            target.resolve(category).apply { mkdirs() }.resolve("$slug.ir").writeText(out.toString())
        }
    }
    target.resolve("index.tsv").writeText(index.toString())
    println("$remotes remotes, $skipped unusable buttons skipped")
}

private fun slug(brand: String) = brand.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').also { check(it.isNotEmpty()) { brand } }

private fun brandName(folder: String): String {
    val name = folder.replace('_', ' ').trim()
    return if (name.lowercase() in setOf("unknown", "brandunknown", "brand unknown")) "No name" else name
}

private fun modelName(brand: String, file: String): String {
    val spaced = file.replace('_', ' ').trim()
    val short = spaced.removePrefix(brand.replace('_', ' ')).trim(' ', '-')
    return short.ifBlank { spaced }
}
