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

import com.android.launcher3.LauncherSettings
import com.android.launcher3.util.ContentWriter
import java.util.concurrent.CopyOnWriteArraySet
import java.util.function.Predicate

/**
 * Shared persisted state for folders, groups, and app pairs. Presentation-specific child
 * validation remains in each subclass; identity, ordering, and common metadata live here.
 */
abstract class CollectionInfo : ItemInfo() {

    enum class PresentationMode {
        FOLDER,
        AREA,
    }

    /** The single ordered child list shared by all collection presentations. */
    protected val collectionContents = ArrayList<ItemInfo>()

    fun interface ContentsChangedListener {
        fun onContentsChanged(contents: List<WorkspaceItemInfo>)
    }

    private val contentsChangedListeners = CopyOnWriteArraySet<ContentsChangedListener>()

    fun addContentsChangedListener(listener: ContentsChangedListener) {
        contentsChangedListeners.add(listener)
    }

    fun removeContentsChangedListener(listener: ContentsChangedListener) {
        contentsChangedListeners.remove(listener)
    }

    protected fun notifyContentsChanged() {
        if (contentsChangedListeners.isEmpty()) return
        val snapshot = getAppContents().toList()
        contentsChangedListeners.forEach { it.onContentsChanged(snapshot) }
    }

    /** JSON smart rule, or null for a manually managed collection. */
    @JvmField
    var smartRule: String? = null

    /** Versioned, presentation-specific collection configuration stored as opaque JSON. */
    @JvmField
    var collectionConfigJson: String? = null

    val presentationMode: PresentationMode?
        get() = when (itemType) {
            LauncherSettings.Favorites.ITEM_TYPE_FOLDER -> PresentationMode.FOLDER
            LauncherSettings.Favorites.ITEM_TYPE_GROUP -> PresentationMode.AREA
            else -> null
        }

    /** Adds an ItemInfo to the collection. Subclasses enforce their own accepted child types. */
    abstract fun add(item: ItemInfo)

    /** Returns the mutable ordered contents. Kept mutable for existing Launcher3 call sites. */
    open fun getContents(): List<ItemInfo> = collectionContents

    /** Inserts using the subclass's normal validation, then moves the item to the requested rank. */
    fun addAt(item: ItemInfo, index: Int) {
        require(index in 0..getContents().size) { "Collection insertion index out of bounds: $index" }
        if (collectionContents.contains(item)) {
            moveItem(item, index.coerceAtMost(collectionContents.lastIndex))
            return
        }
        add(item)
        moveItem(item, index)
    }

    /** Moves an existing child and compacts all ranks. */
    fun moveItem(item: ItemInfo, index: Int): Boolean {
        val currentIndex = collectionContents.indexOf(item)
        if (currentIndex < 0) return false
        require(index in collectionContents.indices) { "Collection move index out of bounds: $index" }
        if (currentIndex != index) {
            collectionContents.removeAt(currentIndex)
            collectionContents.add(index, item)
        }
        normalizeRanks()
        notifyContentsChanged()
        return true
    }

    /** Removes a child after its workspace item is deleted. */
    open fun remove(item: ItemInfo): Boolean {
        val removed = collectionContents.remove(item)
        if (removed) {
            normalizeRanks()
            notifyContentsChanged()
        }
        return removed
    }

    /** Removes matching children and compacts ranks. */
    fun removeAll(items: Collection<ItemInfo>): Boolean {
        val removed = collectionContents.removeAll(items.toSet())
        if (removed) {
            normalizeRanks()
            notifyContentsChanged()
        }
        return removed
    }

    /** Reassigns contiguous, zero-based ranks to match the canonical child order. */
    fun normalizeRanks() {
        collectionContents.forEachIndexed { index, item -> item.rank = index }
    }

    /** Sorts mutable collection contents and reassigns their canonical ranks. */
    fun sortContents(comparator: Comparator<in ItemInfo>) {
        collectionContents.sortWith(comparator)
        normalizeRanks()
        notifyContentsChanged()
    }

    /**
     * Returns the collection's contents as an ArrayList of [WorkspaceItemInfo]. Does not include
     * other collection [ItemInfo]s that are inside this collection; rather, it should collect
     * *their* contents and adds them to the ArrayList.
     */
    abstract fun getAppContents(): List<WorkspaceItemInfo>

    /** Convenience function. Checks contents to see if any match a given predicate. */
    fun anyMatch(matcher: Predicate<ItemInfo>) = getContents().any { matcher.test(it) }

    override fun copyFrom(info: ItemInfo) {
        if (info === this) return
        super.copyFrom(info)
        collectionContents.clear()
        smartRule = null
        collectionConfigJson = null
        if (info is CollectionInfo) {
            collectionContents.addAll(info.getContents())
            smartRule = info.smartRule
            collectionConfigJson = info.collectionConfigJson
        }
        normalizeRanks()
        notifyContentsChanged()
    }

    override fun onAddToDatabase(writer: ContentWriter) {
        super.onAddToDatabase(writer)
        writer.put(LauncherSettings.Favorites.TITLE, title)
        writer.put(LauncherSettings.Favorites.SMART_RULE, smartRule)
        writer.put(LauncherSettings.Favorites.COLLECTION_CONFIG, collectionConfigJson)
    }
}
