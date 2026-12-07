// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.manager.interop

import android.content.Context
import io.github.kazewwk.kmeext.kmeer.KmeerDensity
import io.github.kazewwk.kmeext.kmeer.KmeerStringCodec
import io.github.kazewwk.kmeext.kmeer.KmeerTheme
import io.realm.DynamicRealm
import io.realm.DynamicRealmObject
import io.realm.Realm
import io.realm.RealmConfiguration
import io.realm.RealmFieldType
import io.realm.internal.OsObjectSchemaInfo
import io.realm.internal.OsRealmConfig
import io.realm.internal.OsSchemaInfo
import io.realm.internal.OsSharedRealm
import java.nio.file.Path

internal object KmeerRealmWriter {
    private const val SCHEMA = 4L
    private const val VIDEO_PART_BYTES = 5_200_000
    private const val MAX_KMEER_COVER_BYTES = 12_388_888

    fun configuration(path: Path, key: ByteArray): RealmConfiguration =
        RealmConfiguration.Builder().directory(path.parent.toFile()).name(path.fileName.toString())
            .encryptionKey(key).schemaVersion(SCHEMA).build()

    fun write(context: Context, path: Path, key: ByteArray, theme: KmeerTheme) {
        val cover = requireNotNull(theme.cover)
        require(cover.size <= MAX_KMEER_COVER_BYTES) { "Kmeer 封面超过 12,388,888 字节" }
        Realm.init(context.applicationContext)
        val configuration = configuration(path, key)
        // Initialize with a fixed schema through Realm's Java schema API. DynamicRealm alone
        // opens files without schema initialization or a stored application schema version.
        val schema = OsSchemaInfo(listOf(
            schema("AobaImage", listOf("id", "kmmod", "hd", "fhd", "qhd"),
                listOf("hdData", "fhdData", "qhdData", "k2")),
            schema("AobaString", listOf("id", "content"), listOf("k1")),
            schema("AobaData", listOf("id"), listOf("k0"), stringsList = true),
        ))
        OsSharedRealm.getInstance(OsRealmConfig.Builder(configuration).schemaInfo(schema), OsSharedRealm.VersionID.LIVE).close()
        DynamicRealm.getInstance(configuration).use { realm ->
            check(realm.version == SCHEMA) { "Wrong Kmeer Realm schema version: ${realm.version}" }
            realm.executeTransaction { database ->
                fun setting(id: String, value: String) {
                    database.createObject("AobaString").apply {
                        setString("id", id)
                        setString("content", value)
                    }
                }
                for ((id, value) in theme.settings) {
                    if (id != "style_cover" && id != "style_info") setting(id, value)
                }
                setting("style_info", KmeerStringCodec.encode(theme.exportInfoIni()))
                setting("style_cover", KmeerStringCodec.encode(cover))

                require(theme.resources.keys.none { id ->
                    val prefix = id.substringBeforeLast('.')
                    prefix != id && prefix.endsWith("_anim_bg") && prefix in theme.resources &&
                        id.substringAfterLast('.').toIntOrNull() != null
                }) { "Kmeer video segment ID collides with a resource" }
                for ((id, resource) in theme.resources) {
                    val row = database.createObject("AobaImage").apply { setString("id", id) }
                    val segments = mutableMapOf<Int, DynamicRealmObject>()
                    for ((density, bytes) in resource.variants) {
                        if (id.endsWith("_anim_bg")) {
                            val count = (bytes.size + VIDEO_PART_BYTES - 1) / VIDEO_PART_BYTES
                            require(count > 0) { "Empty Kmeer video: $id" }
                            val lastPart = bytes.size % VIDEO_PART_BYTES
                            // The Kmeer reader ignores raw binary values of at most 20 bytes.
                            // Keep the final slice large enough for its native reader.
                            val shift = if (count > 1 && lastPart in 1..20) 21 - lastPart else 0
                            row.setString(density.field, count.toString())
                            var start = 0
                            repeat(count) { n ->
                                val part = segments.getOrPut(n) {
                                    database.createObject("AobaImage").apply { setString("id", "$id.$n") }
                                }
                                val end = minOf(bytes.size, (n + 1) * VIDEO_PART_BYTES -
                                    if (n == count - 2) shift else 0)
                                part.writeMedia(density, bytes.copyOfRange(start, end))
                                start = end
                            }
                        } else row.writeMedia(density, bytes)
                    }
                }
            }
        }
    }

    private fun DynamicRealmObject.writeMedia(density: KmeerDensity, bytes: ByteArray) {
        if (bytes.size > 20) setBlob("${density.field}Data", bytes)
        else setString(density.field, KmeerStringCodec.encode(bytes))
    }

    private fun schema(name: String, strings: List<String>, binaries: List<String>, stringsList: Boolean = false): OsObjectSchemaInfo {
        val schema = OsObjectSchemaInfo.Builder(name, false, strings.size + binaries.size + if (stringsList) 1 else 0, 0)
        fun field(name: String, type: RealmFieldType) = schema.addPersistedProperty("", name, type, false, false, false)
        strings.forEach { field(it, RealmFieldType.STRING) }
        if (stringsList) schema.addPersistedValueListProperty("", "content", RealmFieldType.STRING_LIST, false)
        binaries.forEach { field(it, RealmFieldType.BINARY) }
        return schema.build()
    }
}
