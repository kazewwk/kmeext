package io.github.kazewwk.kmeext.visuallint

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

data class SceneKey(val host: String, val page: String, val theme: String, val dark: Boolean, val state: String) {
    val name get() = "$page-$theme-${if (dark) "dark" else "light"}-$state"
}

class VisualReport(
    project: File, private val localSample: Boolean = false,
    output: File = System.getProperty("kmeext.visualLintOutput")?.let(::File)
        ?: project.resolve(".collab/visual-lint"),
) {
    private val root = if (localSample) output.resolve("local") else output

    private val failures = mutableListOf<String>()

    fun write(key: SceneKey, frame: Frame, extra: List<Finding> = emptyList()) {
        val findings = frame.findings + extra
        val directory = root.resolve(key.host)
        directory.mkdirs()
        val stem = directory.resolve(key.name)
        val screenshot = directory.resolve("${key.name}-lint.png")
        val redline = findings.isNotEmpty() && java.lang.Boolean.getBoolean("kmeext.visualLintRedlines")
        if (redline) RedlinePng.write(frame.pixels, findings, screenshot) else screenshot.delete()
        val shots = System.getProperty("kmeext.visualLintShots").orEmpty().split(',')
        if ("${key.host}/${key.name}" in shots) {
            RedlinePng.write(frame.pixels, emptyList(), directory.resolve("${key.name}.png"))
        }
        val json = JSONObject()
            .put("host", key.host).put("page", key.page).put("theme", key.theme)
            .put("mode", if (key.dark) "dark" else "light").put("state", key.state)
            .put("density", frame.density).put("width", frame.pixels.width).put("height", frame.pixels.height)
            .put("screenshot", screenshot.name.takeIf { redline } ?: JSONObject.NULL)
        val rules = JSONObject()
        for (rule in Rule.entries) {
            val issues = findings.filter { it.rule == rule }
            rules.put(rule.name, JSONObject().put("pass", issues.isEmpty())
                .put("findings", JSONArray(issues.map { issue ->
                    JSONObject().put("path", issue.element).put("bbox", JSONArray(listOf(
                        issue.box.left, issue.box.top, issue.box.right, issue.box.bottom,
                    ))).put("measured", issue.measured)
                })))
        }
        json.put("rules", rules)
        if (frame.measurements.isNotEmpty()) {
            json.put("measurements", JSONArray(frame.measurements.map { sample ->
                JSONObject().put("rule", sample.rule.name).put("path", sample.element).put("measured", sample.measured)
                    .put("bbox", JSONArray(listOf(sample.box.left, sample.box.top, sample.box.right, sample.box.bottom)))
            }))
        }
        if (frame.shadowContrast.isNotEmpty()) {
            json.put("shadowContrast", JSONArray(frame.shadowContrast.map { sample ->
                JSONObject().put("path", sample.path).put("line", sample.line)
                    .put("bbox", JSONArray(listOf(sample.box.left, sample.box.top, sample.box.right, sample.box.bottom)))
                    .put("halo", sample.halo ?: JSONObject.NULL).put("outside", sample.outside ?: JSONObject.NULL)
                    .put("threshold", sample.threshold)
            }))
        }
        atomic(stem.resolveSibling("${stem.name}.json"), json.toString(2).toByteArray())
        if (findings.isNotEmpty()) {
            failures += "${key.host}/${key.name}: ${findings.map { it.rule }.distinct().joinToString()}"
        }
    }

    fun finish() {
        updateSummary()
        if (System.getProperty("kmeext.visualLint", "report") == "enforce" && failures.isNotEmpty()) {
            throw AssertionError("${failures.size} visual scenes failed in $root\n" +
                failures.take(12).joinToString("\n"))
        }
    }

    @Synchronized
    fun updateSummary() {
        if (!root.isDirectory) return
        FileChannel.open(root.resolve(".summary.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            .use { channel ->
                channel.lock().use {
                    val index = root.listFiles().orEmpty().filter { it.isDirectory && it.name != "local" }
                        .flatMap { it.listFiles { file -> file.extension == "json" }.orEmpty().asList() }
                        .sortedBy { it.relativeTo(root).path }
                        .map { file -> file to JSONObject(file.readText()) }
                    val counts = Rule.entries.associateWith { rule ->
                        val issues = index.map { (_, json) -> json.getJSONObject("rules").getJSONObject(rule.name)
                            .getJSONArray("findings").length() }
                        issues.count { it != 0 } to issues.sum()
                    }
                    val failed = index.filter { (_, json) ->
                        Rule.entries.any { !json.getJSONObject("rules").getJSONObject(it.name).getBoolean("pass") }
                    }
                    val markdown = buildString {
                        appendLine("# VisualLint ${if (localSample) "local samples" else "baseline"}")
                        appendLine()
                        appendLine("${index.size} scenes, ${failed.size} failed, ${index.size - failed.size} passed.")
                        appendLine()
                        appendLine("| Rule | Failed scenes | Findings |")
                        appendLine("| --- | ---: | ---: |")
                        for ((rule, count) in counts) appendLine("| $rule | ${count.first} | ${count.second} |")
                        appendLine()
                        appendLine("| Scene | Failed rules | Screenshot |")
                        appendLine("| --- | --- | --- |")
                        for ((file, json) in failed) {
                            val relative = file.relativeTo(root).invariantSeparatorsPath
                            val rules = Rule.entries.filterNot { json.getJSONObject("rules").getJSONObject(it.name).getBoolean("pass") }
                            val image = json.optString("screenshot").takeIf { it.endsWith(".png") }?.let {
                                "${checkNotNull(file.parentFile).name}/$it"
                            }
                            appendLine("| [${relative.removeSuffix(".json")}]($relative) | ${rules.joinToString()} | " +
                                (image?.let { "[$it]($it)" } ?: "—") + " |")
                        }
                    }
                    atomic(root.resolve("SUMMARY.md"), markdown.toByteArray())
                }
            }
    }
}

private fun atomic(file: File, content: ByteArray) {
    val staged = Files.createTempFile(checkNotNull(file.parentFile).toPath(), ".lint-", ".tmp")
    try {
        Files.write(staged, content)
        Files.move(staged, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
        Files.deleteIfExists(staged)
    }
}

internal object RedlinePng {
    private const val width = 1080
    private const val byteLimit = 2 * 1024 * 1024

    fun write(source: Pixels, findings: List<Finding>, file: File) {
        val scale = width.toFloat() / source.width
        val height = (source.height * scale).toInt()
        val original = Bitmap.createBitmap(source.data, source.width, source.height, Bitmap.Config.ARGB_8888)
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val argb = try {
            val canvas = Canvas(output)
            canvas.scale(scale, scale)
            canvas.drawBitmap(original, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
            val red = Paint().apply {
                color = Color.RED
                style = Paint.Style.STROKE
                strokeWidth = 3f / scale
            }
            for (finding in findings) {
                val box = Rect(finding.box)
                if (box.intersect(source.box)) canvas.drawRect(box, red)
            }
            Pixels(output).data
        } finally {
            original.recycle()
            output.recycle()
        }
        val png = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (drop in 0..8) {
            // Quantize the evidence copy only when compression alone cannot fit the delivery limit.
            val keep = (0xff shl drop) and 0xff
            val mask = (keep shl 16) or (keep shl 8) or keep
            val palette = if (drop == 0) argb else IntArray(argb.size) {
                if (argb[it] == Color.RED) Color.RED else argb[it] and mask
            }
            png.setRGB(0, 0, width, height, palette, 0, width)
            val encoded = encode(png)
            if (encoded.size < byteLimit) {
                atomic(file, encoded)
                return
            }
        }
        error("Could not compress ${file.name} under 2 MiB")
    }

    private fun encode(image: BufferedImage): ByteArray {
        val bytes = ByteArrayOutputStream()
        val writer = ImageIO.getImageWritersByFormatName("png").next()
        try {
            ImageIO.createImageOutputStream(bytes).use { stream ->
                writer.output = stream
                val settings = writer.defaultWriteParam
                settings.compressionMode = ImageWriteParam.MODE_EXPLICIT
                settings.compressionQuality = 0f // ImageIO PNG Deflater level 9
                writer.write(null, javax.imageio.IIOImage(image, null, null), settings)
            }
        } finally {
            writer.dispose()
        }
        return bytes.toByteArray()
    }
}
