// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.kmeer

import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class KmeerVideoPartsTest {
    @Test
    fun keepsEveryNativeTierCoherentWhenDeviceCountsAndForcedQhdDisagree() {
        val hd = ByteArray(5_200_001) { 11 }
        val qhd = ByteArray(5_200_000) { 22 }
        val tiers = mapOf(KmeerDensity.HD to hd, KmeerDensity.QHD to qhd)
        val original = mapping(tiers)

        // The original writer can emit two HD parts and one QHD part. The native reader
        // still uses the HD count while independently preferring QHD for each part.
        assertNotEquals(qhd.size, readLikeKmeer(tiers, KmeerDensity.HD, forcedQhd = true).size)

        val planned = original.forCmoVideos()
        val encoded = planned.theme.resources.getValue("chat_anim_bg").variants
        for (tier in KmeerDensity.entries) for (forced in listOf(false, true)) {
            assertContentEquals(qhd, readLikeKmeer(encoded, tier, forced), "$tier, QHD=$forced")
        }
        assertTrue(planned.checklist.omissions.single().reason.contains("QHD"))
    }

    @Test
    fun retainsDifferentTierBytesWhenTheCountsAreCompatible() {
        val hd = ByteArray(5_200_001) { 11 }
        val qhd = ByteArray(5_200_014) { 22 }
        val planned = mapping(mapOf(KmeerDensity.HD to hd, KmeerDensity.QHD to qhd)).forCmoVideos()
        val encoded = planned.theme.resources.getValue("chat_anim_bg").variants
        assertTrue(planned.checklist.omissions.isEmpty())
        assertSame(hd, encoded[KmeerDensity.HD])
        assertContentEquals(hd, readLikeKmeer(encoded, KmeerDensity.HD, false))
        assertContentEquals(qhd, readLikeKmeer(encoded, KmeerDensity.HD, true))
        assertContentEquals(qhd, readLikeKmeer(encoded, KmeerDensity.FHD, false))
    }

    private fun mapping(tiers: Map<KmeerDensity, ByteArray>): KmeerExportMapping {
        val resources = mapOf("chat_anim_bg" to KmeerResource(tiers))
        return KmeerExportMapping(KmeerTheme(4, KmeerThemeInfo("测试"), resources, emptyMap()),
            KmeerExportChecklist(resources.keys, emptySet(), emptyList()))
    }

    /** m3920 selects the count; m3915 selects each binary value independently. */
    private fun readLikeKmeer(values: Map<KmeerDensity, ByteArray>, device: KmeerDensity, forcedQhd: Boolean): ByteArray {
        val partsByTier = values.mapValues { (_, value) ->
            var offset = 0
            KmeerVideoParts.lengths(value.size.toLong()).map { length ->
                value.copyOfRange(offset, offset + length).also { offset += length }
            }
        }
        val fallback = listOf(KmeerDensity.QHD, KmeerDensity.FHD, KmeerDensity.HD)
        val count = (listOf(device) + fallback).firstNotNullOf { partsByTier[it]?.size }
        val preferred = if (forcedQhd) KmeerDensity.QHD else device
        return ByteArrayOutputStream().use { out ->
            repeat(count) { n ->
                val part = (listOf(preferred) + fallback).firstNotNullOf {
                    partsByTier[it]?.getOrNull(n)?.takeIf { bytes -> bytes.size > 20 }
                }
                out.write(part)
            }
            out.toByteArray()
        }
    }
}
