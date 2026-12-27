package com.ivan.ai.plugins.catalog

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalledPluginStorePolicyTest {
    private fun bundledStudyAssistantBytes(): ByteArray {
        val relative = InstalledPluginStorePolicy.STUDY_ASSISTANT_ASSET_PATH
        val candidates = listOf(
            File("app/src/main/assets/$relative"),
            File("../app/src/main/assets/$relative")
        )
        val asset = candidates.firstOrNull { it.isFile }
            ?: error("Bundled Study Assistant asset was not found.")
        return asset.readBytes()
    }

    private fun bundledStudyAssistantJson(): String =
        String(bundledStudyAssistantBytes(), Charsets.UTF_8)

    @Test
    fun bundledStudyAssistantCanBeImportedThroughSharedPayloadDispatcher() {
        val bytes = bundledStudyAssistantBytes()
        assertEquals(
            InstalledPluginStorePolicy.STUDY_ASSISTANT_SHA256,
            InstalledPluginStorePolicy.sha256(bytes)
        )
        val payload = PluginInstallPayload.parseJson(String(bytes, Charsets.UTF_8))
        assertTrue(payload is PluginInstallPayload.Data)

        val pack = (payload as PluginInstallPayload.Data).pack
        assertEquals(PluginPackage.STUDY_ASSISTANT_PLUGIN_ID, pack.id)
        assertEquals(PluginPackage.ENGINE_STUDY_ASSISTANT, pack.engine)
        assertEquals("1.3.1", pack.version)
        assertEquals(20, pack.studySubjects.size)
        assertTrue(InstalledPluginStorePolicy.isStudyAssistant(pack))
    }

    @Test
    fun seedAndUpgradePoliciesPreserveNewerInstalledPackages() {
        val otherPlugins = setOf(
            "diagram.process-flow",
            PluginPackage.RADIO_PLUGIN_ID,
            "ivan.plugin.notes",
            PluginPackage.TIMER_PLUGIN_ID,
            PluginPackage.CONVERTER_PLUGIN_ID,
            PluginPackage.TOYS_PLUGIN_ID
        )
        assertTrue(InstalledPluginStorePolicy.shouldSeedStudyAssistant(otherPlugins, false))
        assertFalse(
            InstalledPluginStorePolicy.shouldSeedStudyAssistant(
                otherPlugins + PluginPackage.STUDY_ASSISTANT_PLUGIN_ID, false
            )
        )
        assertFalse(InstalledPluginStorePolicy.shouldSeedStudyAssistant(otherPlugins, true))

        assertTrue(InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant(null, "1.3.1"))
        assertTrue(InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant("1.1.0", "1.3.1"))
        assertFalse(InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant("1.3.1", "1.3.1"))
        assertFalse(InstalledPluginStorePolicy.shouldUpgradeBundledStudyAssistant("1.4.0", "1.3.1"))
    }

    @Test
    fun schemaPngFilteringAndIdLookupStayScoped() {
        val study = PluginPackage.parse(bundledStudyAssistantJson())
        val png = PluginPackage(
            id = "diagram.process-flow",
            title = "Workflow",
            description = "Template",
            version = "1.0.0",
            engine = PluginPackage.ENGINE_SCHEMA_PNG,
            templateTitle = "Workflow",
            templateNodes = listOf("Start")
        )
        val packages = listOf(png, study)

        assertEquals(listOf(png), InstalledPluginStorePolicy.schemaPngOnly(packages))
        assertEquals(study, InstalledPluginStorePolicy.findById(packages, study.id))
    }
}
