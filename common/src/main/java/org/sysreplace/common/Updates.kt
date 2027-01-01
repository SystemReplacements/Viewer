package org.sysreplace.common

/**
 * Where each app's source code lives. Updates come from the System Replacements F-Droid repository
 * (see release.sh); the apps have no internet access and never update themselves.
 */
object Updates {
    const val OWNER = "systemreplacements"

    /** Package → GitHub repository. */
    private val REPOS = mapOf(
        "org.sysreplace.calculator" to "Calculator",
        "org.sysreplace.compass" to "Compass",
        "org.sysreplace.notes" to "Notes",
        "org.sysreplace.recorder" to "Recorder",
        "org.sysreplace.appmanager" to "AppManager",
        "org.sysreplace.cleaner" to "Cleaner",
        "org.sysreplace.viewer" to "Viewer",
        "org.sysreplace.files" to "Files",
        "org.sysreplace.camera" to "Camera",
        "org.sysreplace.keyboard" to "Keyboard",
        "org.sysreplace.phone" to "Phone",
        "org.sysreplace.launcher" to "Launcher",
        "org.sysreplace.store" to "Store",
        "org.sysreplace.maps" to "Map",
        "org.sysreplace.clock" to "Clock",
        "org.sysreplace.paint" to "Draw",
        "org.sysreplace.settings" to "Settings",
    )

    fun repoUrl(pkg: String) = "https://github.com/$OWNER/${REPOS[pkg] ?: "SystemReplacements"}"
}
