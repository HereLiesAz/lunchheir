# Active implementation tasks

## Native website/PWA collection content

- [ ] Add a launcher-owned persisted web-content item contract without changing existing Folder/Area child identity or widget persistence.
- [ ] Port SmartFolders' HTTPS URL and host policy, including rejection of cleartext, malformed URLs, loopback, unspecified, link-local, multicast, and unsafe navigation targets; cover literal IPv4/IPv6 and redirect handling.
- [ ] Add website/PWA creation and editing from native Folder and Area flows. Support full-page entries and explicit user-selected DOM elements; suggestions must never be persisted without user selection.
- [ ] Add a live, isolated WebView presentation with no JavaScript bridge, file/content access disabled, mixed-content blocked, non-web schemes externalized or rejected, and bounded page-load timeouts.
- [ ] Add preview snapshots for collection surfaces using lifecycle-safe WebView rendering, atomic file replacement, bounded storage, and network/battery-aware refresh scheduling.
- [ ] Wire web items through native Folder and Area rendering, add/remove/reorder, nested collection traversal, and collection conversion.
- [ ] Preserve website URL, title, selected selectors, preview state, and stable identity through Lunch Heir backup/restore and supported Lawnchair export behavior; explicitly reject or safely externalize unsupported content.
- [ ] Add focused unit/integration tests for URL/host policy, PWA manifest parsing, selector isolation, user-selected suggestions, navigation restrictions, lifecycle cancellation, snapshot retention, persistence, and Folder/Area parity.
- [ ] Update the native collection architecture and SmartFolders parity docs to describe RemoteViews limits and the live-view/snapshot split accurately.
