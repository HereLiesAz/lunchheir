package app.lawnchair.root

import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Root shell commands for things the launcher otherwise needs a permission screen, an
 * accessibility service or a detour for. Every caller keeps that route for unrooted devices.
 */
object RootActions {
    const val RECENTS = "input keyevent KEYCODE_APP_SWITCH"
    const val NOTIFICATIONS = "cmd statusbar expand-notifications"
    const val QUICK_SETTINGS = "cmd statusbar expand-settings"

    fun allowNotificationListener(component: String) = "cmd notification allow_listener '$component'"

    fun uninstall(packageName: String, userId: Int) = "pm uninstall --user $userId '$packageName'"

    suspend fun isRoot(): Boolean = withContext(Dispatchers.IO) { Shell.getShell().isRoot }

    /** False when there is no root or the command failed. */
    suspend fun run(command: String): Boolean = isRoot() &&
        withContext(Dispatchers.IO) { Shell.cmd(command).exec().isSuccess }
}
