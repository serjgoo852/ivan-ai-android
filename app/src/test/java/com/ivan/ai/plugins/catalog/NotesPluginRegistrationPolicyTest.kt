package com.ivan.ai.plugins.catalog

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesPluginRegistrationPolicyTest {
    @Test fun restoresMissingOrCorruptRegistrationUnlessUserRemovedPlugin() {
        assertTrue(NotesPluginRegistrationPolicy.shouldRestore(packageIsValid = false, explicitlyUninstalled = false))
        assertFalse(NotesPluginRegistrationPolicy.shouldRestore(packageIsValid = true, explicitlyUninstalled = false))
        assertFalse(NotesPluginRegistrationPolicy.shouldRestore(packageIsValid = false, explicitlyUninstalled = true))
        assertFalse(NotesPluginRegistrationPolicy.shouldRestore(packageIsValid = true, explicitlyUninstalled = true))
    }
}
