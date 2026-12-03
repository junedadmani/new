package com.example.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.example.model.AppIconColor

object AppIconManager {

    fun applyAppIcon(context: Context, target: AppIconColor) {
        runCatching {
            val pm = context.packageManager
            val packageName = context.packageName
            val targetComponent = ComponentName(packageName, target.aliasClassName)

            // Enable target launcher alias first so the launcher always retains a valid entry
            if (pm.getComponentEnabledSetting(targetComponent) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(
                    targetComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }

            // Disable all inactive launcher aliases
            AppIconColor.entries.forEach { option ->
                if (option != target) {
                    val otherComponent = ComponentName(packageName, option.aliasClassName)
                    if (pm.getComponentEnabledSetting(otherComponent) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                        pm.setComponentEnabledSetting(
                            otherComponent,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        )
                    }
                }
            }
        }
    }
}
