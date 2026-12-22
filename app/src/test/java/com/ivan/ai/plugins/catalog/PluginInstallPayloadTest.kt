package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginInstallPayloadTest {
    @Test fun parsesStandaloneRadioJsonManifest() {
        val payload = PluginInstallPayload.parseJson(
            """{"id":"builtin.radio","title":"Интернет-радио","description":"Радио","version":"1.1.0","engine":"radio"}"""
        )
        assertTrue(payload is PluginInstallPayload.Data)
        val pack = (payload as PluginInstallPayload.Data).pack
        assertEquals("builtin.radio", pack.id)
        assertEquals(PluginPackage.ENGINE_RADIO, pack.engine)
    }

    @Test fun parsesStandaloneNotesJsonPackage() {
        val payload = PluginInstallPayload.parseJson(
            """{"plugin":{"id":"ivan.plugin.notes","name":"Заметки","version":"1.0.0","cardSchema":"notes.compact.v1","initialData":{"notes":[]}},"notes":[]}"""
        )
        assertTrue(payload is PluginInstallPayload.Notes)
        val pack = (payload as PluginInstallPayload.Notes).pack
        assertEquals("ivan.plugin.notes", pack.plugin.id)
        assertTrue(pack.notes.isEmpty())
    }
}
