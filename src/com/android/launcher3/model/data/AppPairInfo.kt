/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.launcher3.model.data

import android.content.Context
import com.android.launcher3.LauncherSettings
import com.android.launcher3.LauncherSettings.Favorites.DESKTOP_ICON_FLAG
import com.android.launcher3.R
import com.android.launcher3.icons.IconCache
import com.android.launcher3.logger.LauncherAtom
import com.android.launcher3.views.ActivityContext

/** A type of app collection that launches multiple apps into split screen. */
class AppPairInfo() : CollectionInfo() {

    init {
        itemType = LauncherSettings.Favorites.ITEM_TYPE_APP_PAIR
    }

    /** Convenience constructor, calls primary constructor and init block */
    constructor(apps: List<WorkspaceItemInfo>) : this() {
        apps.forEach(this::add)
    }

    /** Creates a new AppPairInfo that is a copy of the provided one. */
    constructor(appPairInfo: AppPairInfo) : this() {
        copyFrom(appPairInfo)
    }

    /** Adds an element to the contents ArrayList. */
    override fun add(item: ItemInfo) {
        if (item !is WorkspaceItemInfo) {
            throw RuntimeException("tried to add an illegal type into an app pair")
        }
        if (
            (item.id != ItemInfo.NO_ID && collectionContents.any { it.id == item.id }) ||
                collectionContents.any { it === item }
        ) {
            return
        }
        collectionContents.add(item)
        normalizeRanks()
    }

    /** Returns the app pair's member apps as an ArrayList of [WorkspaceItemInfo]. */
    override fun getAppContents(): List<WorkspaceItemInfo> =
        collectionContents.filterIsInstance<WorkspaceItemInfo>()

    /** Returns the first app in the pair. */
    fun getFirstApp() = collectionContents[0] as WorkspaceItemInfo

    /** Returns the second app in the pair. */
    fun getSecondApp() = collectionContents[1] as WorkspaceItemInfo

    /** Returns if either of the app pair members is currently disabled. */
    override fun isDisabled() = anyMatch { it.isDisabled }

    /**
     * App pairs report themselves as disabled when either member is disabled or cannot launch at
     * the current screen size.
     */
    fun shouldReportDisabled(context: Context): Boolean =
        isDisabled || !isLaunchable(context).first || !isLaunchable(context).second

    /** Checks if member apps are launchable at the current screen size. */
    fun isLaunchable(context: Context): Pair<Boolean, Boolean> {
        val isTablet =
            (ActivityContext.lookupContext(context) as ActivityContext)
                .getDeviceProfile()
                .deviceProperties
                .isTablet
        return Pair(
            isTablet || !getFirstApp().isNonResizeable,
            isTablet || !getSecondApp().isNonResizeable,
        )
    }

    /** Fetches high-res icons for member apps if needed. */
    fun fetchHiResIconsIfNeeded(iconCache: IconCache) {
        getAppContents()
            .filter { it.matchingLookupFlag.isVisuallyLessThan(DESKTOP_ICON_FLAG) }
            .forEach { iconCache.getTitleAndIcon(it, DESKTOP_ICON_FLAG) }
    }

    /** Generates a default title for the app pair and sets it. */
    fun generateTitle(context: Context): CharSequence? {
        val app1: CharSequence? = getFirstApp().title
        val app2: CharSequence? = getSecondApp().title
        title = context.getString(R.string.app_pair_default_title, app1, app2)
        return title
    }

    override fun makeShallowCopy(): ItemInfo = AppPairInfo(this)

    /** Generates an ItemInfo for logging. */
    override fun buildProto(cInfo: CollectionInfo?, context: Context): LauncherAtom.ItemInfo {
        val appPairIcon = LauncherAtom.FolderIcon.newBuilder().setCardinality(collectionContents.size)
        appPairIcon.setLabelInfo(title.toString())
        return getDefaultItemInfoBuilder(context)
            .setFolderIcon(appPairIcon)
            .setRank(rank)
            .setContainerInfo(getContainerInfo())
            .build()
    }
}
