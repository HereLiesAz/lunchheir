/*
 * Copyright 2026, Lunch Heir
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */

package app.lawnchair.folder

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CollectionLongPressMenuTest {

    @Test
    fun folderMenuRetainsNativeActionsAndAddsSharedCollectionActions() {
        assertThat(CollectionLongPressMenu.actions(isFolder = true)).containsExactly(
            CollectionLongPressMenu.Action.CUSTOMIZE,
            CollectionLongPressMenu.Action.CONVERT_TO_AREA,
            CollectionLongPressMenu.Action.AUTO_ADD_APPS,
            CollectionLongPressMenu.Action.UNINSTALL_CONTENTS,
        ).inOrder()
    }

    @Test
    fun areaMenuShowsOnlyApplicableActions() {
        assertThat(CollectionLongPressMenu.actions(isFolder = false)).containsExactly(
            CollectionLongPressMenu.Action.RENAME,
            CollectionLongPressMenu.Action.CONVERT_TO_FOLDER,
            CollectionLongPressMenu.Action.AUTO_ADD_APPS,
            CollectionLongPressMenu.Action.UNINSTALL_CONTENTS,
        ).inOrder()
    }

    @Test
    fun dragStartsOnlyAfterNativeThresholdIsExceeded() {
        assertThat(CollectionLongPressMenu.shouldStartDrag(24.0, 24)).isFalse()
        assertThat(CollectionLongPressMenu.shouldStartDrag(24.1, 24)).isTrue()
        assertThat(CollectionLongPressMenu.shouldStartDrag(0.0, 24)).isFalse()
    }
}
