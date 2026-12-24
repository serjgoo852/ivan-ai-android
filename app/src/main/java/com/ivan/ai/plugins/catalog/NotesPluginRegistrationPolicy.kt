package com.ivan.ai.plugins.catalog

/** Pure registration policy so migration/recovery behavior can be regression-tested. */
internal object NotesPluginRegistrationPolicy {
    fun shouldRestore(packageIsValid: Boolean, explicitlyUninstalled: Boolean): Boolean =
        !packageIsValid && !explicitlyUninstalled
}
