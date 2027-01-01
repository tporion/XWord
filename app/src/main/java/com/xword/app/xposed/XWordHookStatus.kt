package com.xword.app.xposed

/**
 * Self-check helper hooked by XWordHook when loaded in LSPosed / Vector.
 */
object XWordHookStatus {
    @JvmStatic
    fun isModuleActive(): Boolean = false

    @JvmStatic
    fun hookVersion(): Int = 0
}
