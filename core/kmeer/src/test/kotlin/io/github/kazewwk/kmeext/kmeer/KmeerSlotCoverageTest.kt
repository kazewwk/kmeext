package io.github.kazewwk.kmeext.kmeer

import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KmeerSlotCoverageTest {
    @Test
    fun everySupportedRowInTheSlotDocumentHasRules() {
        val root = Path.of(System.getProperty("kmeext.root"))
        val rows = Files.readAllLines(root.resolve("docs/research/kmeer-slots.md"))
            .filter { it.startsWith("| `") && ("✅" in it || "➕" in it) }
        val documented = rows.flatMap { row ->
            val ids = Regex("`([^`]+)`").findAll(row.split('|')[1]).map { it.groupValues[1] }.toList()
            explicitIds[ids.first()] ?: ids
        }.toSet()
        assertTrue(documented.size >= 175, "Expand abbreviations in the slot document")
        val missing = documented.filter { KmeerSlots.rule(it) == null }
        assertEquals(emptyList(), missing)
        val omit = documented.filter { KmeerSlots.rule(it)?.kind == KmeerSlots.Kind.OMIT }.toSet()
        assertEquals(setOf("side_top_ico_lab", "setting_item_ico_lab", "home_popmenu_ico_xx", "home_popmenu_ico_lxr", "home_popmenu_ico_kj",
            "home_popmenu_ico_mod", "home_popmenu_ico_set", "home_popmenu_ico_open"), omit)
        omit.forEach { id -> assertTrue(assertNotNull(KmeerSlots.rule(id)).reason.isNotBlank()) }
    }

    private val explicitIds = buildMap {
        for (page in listOf("home", "chat", "side", "other")) {
            put("${page}_main_bg_1", listOf("${page}_main_bg_1", "${page}_main_bg_1.mode"))
        }
        for (page in listOf("home", "chat", "side")) {
            put("${page}_anim_bg", listOf("${page}_anim_bg", "${page}_anim_bg.mode", "${page}_anim_bg_vol"))
        }
        put("chat_main_bg_sp", listOf("chat_main_bg_sp", "chat_main_bg_sp.mode", "chat_sp_bg_key"))
        put("home_top_ico_logo", expand("home_top_ico_", "logo user search"))
        put("home_tab_ico_xx", expand("home_tab_ico_", "xx lxr kj"))
        put("home_popmenu_ico_xx/lxr/kj/scan/mod/set/open", expand("home_popmenu_ico_", "xx lxr kj scan mod set open"))
        put("home_pop_menu_bg", expand("home_pop_menu_", "bg textcolor"))
        put("home_item_title_textcolor", expand("home_item_", "title_textcolor time_textcolor content_textcolor excontent_textcolor"))
        put("home_item_tipsbg_sl", expand("home_item_", "tipsbg_sl tipsbg_ql tipstextcolor_sl tipstextcolor_ql"))
        put("home_item_topico_text", expand("home_item_topico_", "text textcolor bg"))
        put("home_item_menusc_bg", expand("home_item_menu", "sc_bg wd_bg zd_bg sc_textcolor wd_textcolor zd_textcolor"))
        put("chat_titlebar_ico_back", expand("chat_titlebar_ico_", "back backun menu"))
        put("chat_titlebar_ico_typezx/ys/tg/wr/qw/sr/qt", expand("chat_titlebar_ico_type", "zx ys tg wr qw sr qt"))
        put("chat_unmsg_bg", expand("chat_unmsg_", "bg bg_textcolor ico text_color"))
        put("chat_newmsg_bg", expand("chat_newmsg_", "bg bg_textcolor ico"))
        put("chat_input_ico_menuyy/xc/xj/hb/bq/gd/menuon", expand("chat_input_ico_menu", "yy xc xj hb bq gd on"))
        put("chat_input_ico_send", expand("chat_input_ico_", "send sendun"))
        put("chat_panel_ico_yy/sp/wj/sc/ty/pm/sq/kt/zz/wz", expand("chat_panel_ico_", "yy sp wj sc ty pm sq kt zz wz"))
        put("side_menu_bg_0/1/2", expand("side_menu_bg_", "0 1 2"))
        put("side_top_ico_back", expand("side_top_ico_", "back lab clockin clockun"))
        put("side_bottom_ico_set/help/qun/qb/wj/sc/scan", expand("side_bottom_ico_", "set help qun qb wj sc scan"))
        put("lxr_top_ico_newfriend", expand("lxr_top_ico_", "newfriend hidelxr right"))
        put("qzs_item_bg", listOf("qzs_item_bg", "qzs_top_ico_left", "qzs_top_ico_right"))
        put("setting_top_ico_left", expand("setting_top_ico_", "left headbg") + expand("setting_item_ico_", "help lab right set"))
        put("dialog_button_1..4", expand("dialog_button_", "1 2 3 4 textcolor"))
    }

    private fun expand(prefix: String, suffixes: String) = suffixes.split(' ').map { prefix + it }
}
