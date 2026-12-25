package app.lawnchair;

import android.content.pm.LauncherApps;
import android.content.pm.PackageInstaller;
import android.content.pm.ShortcutInfo;
import android.os.UserHandle;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowLauncherApps;

import java.util.ArrayList;
import java.util.List;

/** Model loading makes queries that Robolectric does not implement; answer them with nothing. */
@Implements(LauncherApps.class)
public class ShadowModelLauncherApps extends ShadowLauncherApps {
    @Implementation
    @Override
    protected List<PackageInstaller.SessionInfo> getAllPackageInstallerSessions() {
        return new ArrayList<>();
    }

    @Implementation
    @Override
    protected List<ShortcutInfo> getShortcuts(LauncherApps.ShortcutQuery query, UserHandle user) {
        return new ArrayList<>();
    }
}
