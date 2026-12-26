package com.ivan.ai.plugins.catalog

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class InstalledPluginStorePolicyTest {
    @Test fun seedsOnUpgradeWhenSixOtherPluginsAreAlreadyInstalled() {
        val existing = setOf(
            "diagram.process-flow", "builtin.radio", "ivan.plugin.notes",
            "ivan.plugin.timers", "ivan.plugin.converters", "ivan.plugin.toys"
        )
        assertEquals(6, existing.size)
        assertTrue(InstalledPluginStorePolicy.shouldSeedStudyAssistant(existing, false))
        assertFalse(InstalledPluginStorePolicy.shouldSeedStudyAssistant(existing + PluginPackage.STUDY_ASSISTANT_PLUGIN_ID, false))
        assertFalse(InstalledPluginStorePolicy.shouldSeedStudyAssistant(existing, true))
    }

    @Test fun bundledAssetIsChecksumVerifiedAndContainsStudyAssistant() {
        val relative = InstalledPluginStorePolicy.STUDY_ASSISTANT_ASSET_PATH
        val file = listOf(File("app/src/main/assets/" + relative), File("../app/src/main/assets/" + relative)).first { it.isFile }
        val bytes = file.readBytes()
        assertEquals(InstalledPluginStorePolicy.STUDY_ASSISTANT_SHA256, InstalledPluginStorePolicy.sha256(bytes))
        val pack = PluginPackage.parse(String(bytes, Charsets.UTF_8))
        assertTrue(InstalledPluginStorePolicy.isStudyAssistant(pack))
        assertEquals("1.3.1", pack.version)
        assertEquals(20, pack.studySubjects.size)
    }

    @Test fun allEnginePackagesRemainVisibleToLookupButPngFilterStaysNarrow() {
        val relative = InstalledPluginStorePolicy.STUDY_ASSISTANT_ASSET_PATH
        val asset = listOf(File("app/src/main/assets/" + relative), File("../app/src/main/assets/" + relative)).first { it.isFile }
        val study = PluginPackage.parse(asset.readText(Charsets.UTF_8))
        val png = PluginPackage(id = "diagram.process-flow", title = "Workflow", description = "Template",
            version = "1.0.0", engine = PluginPackage.ENGINE_SCHEMA_PNG, templateTitle = "Workflow", templateNodes = listOf("Start"))
        val all = listOf(png, study)
        assertEquals(study, InstalledPluginStorePolicy.findById(all, PluginPackage.STUDY_ASSISTANT_PLUGIN_ID))
        assertEquals(listOf(png), InstalledPluginStorePolicy.schemaPngOnly(all))
        assertEquals(study, InstalledPluginStorePolicy.findById(all, study.id))
    }

    @Test fun versionComparisonAllowsUpgradeAndRejectsDowngrade() {
        assertTrue(InstalledPluginStorePolicy.compareVersions("1.1.0", "1.0.0") > 0)
        assertEquals(0, InstalledPluginStorePolicy.compareVersions("1.1.0", "1.1.0"))
        assertTrue(InstalledPluginStorePolicy.compareVersions("1.0.9", "1.1.0") < 0)
        assertTrue(InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant("1.1.0", "1.3.1"))
        assertFalse(InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant("1.3.1", "1.3.1"))
        assertFalse(InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant("1.4.0", "1.3.1"))
        assertTrue(InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant(null, "1.3.1"))
    }
}
