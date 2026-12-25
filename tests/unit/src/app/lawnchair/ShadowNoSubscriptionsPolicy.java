package app.lawnchair;

import android.app.admin.DevicePolicyManager;
import android.app.admin.ManagedSubscriptionsPolicy;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowDevicePolicyManager;

/** Model loading reads this policy, which Robolectric leaves null. */
@Implements(DevicePolicyManager.class)
public class ShadowNoSubscriptionsPolicy extends ShadowDevicePolicyManager {
    @Implementation
    protected ManagedSubscriptionsPolicy getManagedSubscriptionsPolicy() {
        return new ManagedSubscriptionsPolicy(
                ManagedSubscriptionsPolicy.TYPE_ALL_PERSONAL_SUBSCRIPTIONS);
    }
}
