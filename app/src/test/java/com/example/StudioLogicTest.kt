package com.example

import com.example.builder.AndroidRepoTemplate
import com.example.builder.BuilderCodeMode
import com.example.data.AiModelInfo
import com.example.data.FreeModelCatalog
import com.example.data.ModelCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioLogicTest {

    @Test
    fun `classifyCategory categorizes flash, pro, and gemma models accurately`() {
        assertEquals(ModelCategory.FLASH, FreeModelCatalog.classifyCategory("gemini-2.5-flash"))
        assertEquals(ModelCategory.FLASH, FreeModelCatalog.classifyCategory("gemini-2.5-flash-lite"))
        assertEquals(ModelCategory.PRO, FreeModelCatalog.classifyCategory("gemini-2.5-pro"))
        assertEquals(ModelCategory.GEMMA, FreeModelCatalog.classifyCategory("gemma-3-27b-it"))
    }

    @Test
    fun `gemma models disable systemInstruction field while gemini models enable it`() {
        val gemini = FreeModelCatalog.defaultFreeModels.first { it.id == "gemini-2.5-flash" }
        val gemma = FreeModelCatalog.defaultFreeModels.first { it.id == "gemma-3-27b-it" }
        assertTrue(gemini.supportsSystemInstructionField)
        assertFalse(gemma.supportsSystemInstructionField)
    }

    @Test
    fun `mergeModels falls back to defaults and appends unique custom models`() {
        val merged = FreeModelCatalog.mergeModels(
            syncedModels = emptyList(),
            customModelIds = listOf("gemini-experimental-custom", "gemini-2.5-flash")
        )
        assertTrue(merged.any { it.id == "gemini-experimental-custom" && it.isCustom })
        assertEquals(1, merged.count { it.id == "gemini-2.5-flash" })
    }

    @Test
    fun `formattedContextLimit formats million and thousand token limits cleanly`() {
        val million = AiModelInfo(
            id = "m1",
            displayName = "M1",
            description = "",
            category = ModelCategory.FLASH,
            tierTag = "Free",
            inputTokenLimit = 1_048_576
        )
        val thousand = million.copy(id = "k1", inputTokenLimit = 131_072)
        assertEquals("1M ctx", million.formattedContextLimit())
        assertEquals("131K ctx", thousand.formattedContextLimit())
    }

    @Test
    fun `buildProjectFiles places workflow yaml last and extracts fenced html`() {
        val fenced = "```html\n<!DOCTYPE html><html><body>Hi</body></html>\n```"
        val files = AndroidRepoTemplate.buildProjectFiles(
            appName = "My Expense!",
            mode = BuilderCodeMode.WEB_APP,
            code = fenced
        )
        assertEquals(".github/workflows/build-apk.yml", files.last().path)
        val html = files.first { it.path == "app/src/main/assets/index.html" }.content
        assertTrue(html.startsWith("<!DOCTYPE html>"))
        assertEquals("myexpense", AndroidRepoTemplate.sanitizeSlug("My Expense!"))
    }

    @Test
    fun `os themes, accent colors, and glass levels are properly configured`() {
        assertEquals(4, com.example.ui.theme.UiStylePreset.entries.size)
        assertEquals(6, com.example.ui.theme.AccentColorOption.entries.size)
        assertTrue(
            com.example.ui.theme.GlassLevel.ULTRA.surfaceAlpha <
                com.example.ui.theme.GlassLevel.FROSTED.surfaceAlpha
        )
        assertTrue(
            com.example.ui.theme.GlassLevel.FROSTED.surfaceAlpha <
                com.example.ui.theme.GlassLevel.SOLID.surfaceAlpha
        )
    }
}
