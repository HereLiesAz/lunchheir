package android.test.mock;

import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.IContentProvider;

import java.util.HashMap;
import java.util.Map;

/**
 * JVM stand-in for android.test.mock.MockContentResolver, which Robolectric doesn't ship: a
 * resolver that reaches only the providers added to it.
 *
 * The acquire/release methods override hidden framework methods, so they carry no {@code @Override}.
 */
public class MockContentResolver extends ContentResolver {

    private final Map<String, ContentProvider> mProviders = new HashMap<>();

    public MockContentResolver() {
        super(null);
    }

    public void addProvider(String name, ContentProvider provider) {
        mProviders.put(name, provider);
    }

    protected IContentProvider acquireProvider(Context context, String name) {
        ContentProvider provider = mProviders.get(name);
        return provider == null ? null : provider.getIContentProvider();
    }

    protected IContentProvider acquireExistingProvider(Context context, String name) {
        return acquireProvider(context, name);
    }

    public boolean releaseProvider(IContentProvider provider) {
        return true;
    }

    protected IContentProvider acquireUnstableProvider(Context context, String name) {
        return acquireProvider(context, name);
    }

    public boolean releaseUnstableProvider(IContentProvider provider) {
        return true;
    }

    public void unstableProviderDied(IContentProvider provider) {}

    public void appNotRespondingViaProvider(IContentProvider provider) {}
}
