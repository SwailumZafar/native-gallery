package com.example.nativegallery.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

internal object AppLauncherIconController {
    private const val LIGHT_ALIAS = "com.example.nativegallery.MainActivityLight"
    private const val DARK_ALIAS = "com.example.nativegallery.MainActivityDark"

    fun syncLauncherIcon(context: Context, darkMode: Boolean, enabled: Boolean) {
        // ColorOS and several other OEM launchers remove pinned home-screen shortcuts
        // whenever an activity-alias is disabled. Leave the current launcher entry alone
        // unless the user explicitly opts into theme-matched icon switching.
        if (!enabled) return
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val pkg = appContext.packageName
        val lightComponent = ComponentName(pkg, LIGHT_ALIAS)
        val darkComponent = ComponentName(pkg, DARK_ALIAS)
        val targetComponent = if (darkMode) darkComponent else lightComponent
        val otherComponent = if (darkMode) lightComponent else darkComponent

        val targetState = runCatching { pm.getComponentEnabledSetting(targetComponent) }.getOrNull() ?: return
        val otherState = runCatching { pm.getComponentEnabledSetting(otherComponent) }.getOrNull() ?: return
        val targetDefaultEnabled = !darkMode
        val targetAlreadyEnabled = targetState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
            (targetDefaultEnabled && targetState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        val otherAlreadyDisabled = otherState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
            (targetDefaultEnabled && otherState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

        if (targetAlreadyEnabled && otherAlreadyDisabled) return

        // Enable target first so the launcher always sees one valid MAIN/LAUNCHER entry.
        runCatching {
            pm.setComponentEnabledSetting(
                targetComponent,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            pm.setComponentEnabledSetting(
                otherComponent,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}
