/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.launcher3.model;

import static com.android.launcher3.LauncherSettings.Favorites.TABLE_NAME;
import static com.android.launcher3.provider.LauncherDbUtils.itemIdMatch;
import static com.android.launcher3.util.Executors.MODEL_EXECUTOR;

import android.content.ContentValues;
import android.content.Context;
import android.text.TextUtils;
import android.util.Log;
import android.util.SparseIntArray;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.launcher3.LauncherModel;
import com.android.launcher3.LauncherPrefs;
import com.android.launcher3.LauncherModel.CallbackTask;
import com.android.launcher3.LauncherSettings.Favorites;
import com.android.launcher3.Utilities;
import com.android.launcher3.celllayout.CellPosMapper;
import com.android.launcher3.celllayout.CellPosMapper.CellPos;
import com.android.launcher3.config.FeatureFlags;
import com.android.launcher3.logging.FileLog;
import com.android.launcher3.model.BgDataModel.Callbacks;
import com.android.launcher3.model.data.AppPairInfo;
import com.android.launcher3.model.data.CollectionInfo;
import com.android.launcher3.model.data.FolderInfo;
import com.android.launcher3.model.data.GroupInfo;
import com.android.launcher3.model.data.LauncherAppWidgetInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.provider.LauncherDbUtils.SQLiteTransaction;
import com.android.launcher3.util.ContentWriter;
import com.android.launcher3.util.Executors;
import com.android.launcher3.util.IntArray;
import com.android.launcher3.util.ItemInfoMatcher;
import com.android.launcher3.util.LooperExecutor;
import com.android.launcher3.widget.LauncherWidgetHolder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Class for handling model updates.
 */
public class ModelWriter {

    private static final String TAG = "ModelWriter";

    private final Context mContext;
    private final LauncherModel mModel;
    private final BgDataModel mBgDataModel;
    private final LooperExecutor mUiExecutor;

    @Nullable
    private final Callbacks mOwner;

    private final boolean mVerifyChanges;

    // Keep track of delete operations that occur when an Undo option is present; we
    // may not commit.
    private final List<ModelTask> mDeleteRunnables = new ArrayList<>();
    private boolean mPreparingToUndo;
    private final CellPosMapper mCellPosMapper;

    public ModelWriter(Context context, LauncherModel model, BgDataModel dataModel,
            boolean verifyChanges, @NonNull CellPosMapper cellPosMapper,
            @Nullable Callbacks owner) {
        mContext = context;
        mModel = model;
        mBgDataModel = dataModel;
        mVerifyChanges = verifyChanges;
        mOwner = owner;
        mCellPosMapper = cellPosMapper;
        mUiExecutor = Executors.MAIN_EXECUTOR;
    }

    /** Updates the location properties of the item */
    public void updateItemInfoProps(
            ItemInfo item, int container, int screenId, int cellX, int cellY) {
        CellPos modelPos = mCellPosMapper.mapPresenterToModel(cellX, cellY, screenId, container);
        item.container = container;
        item.cellX = modelPos.cellX;
        item.cellY = modelPos.cellY;
        item.screenId = modelPos.screenId;
    }

    /**
     * Adds an item to the DB if it was not created previously, or move it to a new
     * <container, screen, cellX, cellY>
     */
    public void addOrMoveItemInDatabase(ItemInfo item,
            int container, int screenId, int cellX, int cellY) {
        if (item.id == ItemInfo.NO_ID) {
            // From all apps
            addItemToDatabase(item, container, screenId, cellX, cellY);
        } else {
            // From somewhere else
            moveItemInDatabase(item, container, screenId, cellX, cellY);
        }
    }

    private void checkItemInfoLocked(int itemId, ItemInfo item, StackTraceElement[] stackTrace) {
        ItemInfo modelItem = mBgDataModel.itemsIdMap.get(itemId);
        if (modelItem != null && item != modelItem) {
            // check all the data is consistent
            if (!Utilities.IS_DEBUG_DEVICE && !FeatureFlags.IS_STUDIO_BUILD
                    && modelItem instanceof WorkspaceItemInfo
                    && item instanceof WorkspaceItemInfo) {
                if (modelItem.title.toString().equals(item.title.toString()) &&
                        modelItem.getIntent().filterEquals(item.getIntent()) &&
                        modelItem.id == item.id &&
                        modelItem.itemType == item.itemType &&
                        modelItem.container == item.container &&
                        modelItem.screenId == item.screenId &&
                        modelItem.cellX == item.cellX &&
                        modelItem.cellY == item.cellY &&
                        modelItem.spanX == item.spanX &&
                        modelItem.spanY == item.spanY) {
                    // For all intents and purposes, this is the same object
                    return;
                }
            }

            // the modelItem needs to match up perfectly with item if our model is
            // to be consistent with the database-- for now, just require
            // modelItem == item or the equality check above
            String msg = "item: " + ((item != null) ? item.toString() : "null") +
                    "modelItem: " +
                    ((modelItem != null) ? modelItem.toString() : "null") +
                    "Error: ItemInfo passed to checkItemInfo doesn't match original";
            RuntimeException e = new RuntimeException(msg);
            if (stackTrace != null) {
                e.setStackTrace(stackTrace);
            }
            throw e;
        }
    }
    
    /**
     * Clears all views from the home screen.
     */
    public boolean clearAllHomeScreenViewsByType(int type) {
        final ArrayList<ItemInfo> itemsToRemove = new ArrayList<>();
        synchronized (mBgDataModel) {
            for (ItemInfo item : mBgDataModel.itemsIdMap) {
                if (item.container == type) {
                    itemsToRemove.add(item);
                }
            }
        }

        if (itemsToRemove.isEmpty()) {
            return false;
        }

        deleteItemsFromDatabase(itemsToRemove, "clearAllHomeScreenViewsByType");
        return true;
    }

    /**
     * Move an item in the DB to a new <container, screen, cellX, cellY>
     */
    public void moveItemInDatabase(final ItemInfo item,
            int container, int screenId, int cellX, int cellY) {
        updateItemInfoProps(item, container, screenId, cellX, cellY);
        notifyItemModified(item);

        enqueueDeleteRunnable(new UpdateItemRunnable(item, () -> new ContentWriter(mContext)
                .put(Favorites.CONTAINER, item.container)
                .put(Favorites.CELLX, item.cellX)
                .put(Favorites.CELLY, item.cellY)
                .put(Favorites.RANK, item.rank)
                .put(Favorites.SCREEN, item.screenId)));
    }

    /**
     * Move items in the DB to a new <container, screen, cellX, cellY>. We assume
     * that the
     * cellX, cellY have already been updated on the ItemInfos.
     */
    public void moveItemsInDatabase(final ArrayList<ItemInfo> items, int container, int screen) {
        moveItemsInDatabase(items, container, screen, null);
    }

    /**
     * Moves collection children and publishes the parent update only after the child transaction
     * commits. A failed write reloads the model so preflight in-memory mutations cannot survive.
     */
    public void moveItemsInDatabase(final ArrayList<ItemInfo> items, int container, int screen,
            @Nullable CollectionInfo parent) {
        ArrayList<ContentValues> contentValues = new ArrayList<>();
        int count = items.size();

        for (int i = 0; i < count; i++) {
            ItemInfo item = items.get(i);
            updateItemInfoProps(item, container, screen, item.cellX, item.cellY);

            final ContentValues values = new ContentValues();
            values.put(Favorites.CONTAINER, item.container);
            values.put(Favorites.CELLX, item.cellX);
            values.put(Favorites.CELLY, item.cellY);
            values.put(Favorites.RANK, item.rank);
            values.put(Favorites.SCREEN, item.screenId);

            contentValues.add(values);
        }
        enqueueDeleteRunnable(new UpdateItemsRunnable(items, contentValues, parent));
    }

    /**
     * Persists a complete collection child list atomically, inserting new items and moving
     * existing items in one transaction. The parent is rebound only after the transaction commits.
     */
    public void persistCollectionItemsInDatabase(final ArrayList<ItemInfo> items, int container,
            int screen, @Nullable CollectionInfo parent) {
        if (items.isEmpty()) {
            if (parent != null) {
                notifyItemModified(parent);
            }
            return;
        }

        ArrayList<ItemInfo> newItems = new ArrayList<>();
        ArrayList<ItemInfo> existingItems = new ArrayList<>();
        ArrayList<ContentValues> values = new ArrayList<>();
        for (ItemInfo item : items) {
            updateItemInfoProps(item, container, screen, item.cellX, item.cellY);
            if (item.id == ItemInfo.NO_ID) {
                item.id = mModel.getModelDbController().generateNewItemId();
                newItems.add(item);
                ContentWriter writer = new ContentWriter(mContext);
                item.onAddToDatabase(writer);
                writer.put(Favorites._ID, item.id);
                values.add(writer.getValues(mContext));
            } else {
                existingItems.add(item);
                ContentValues row = new ContentValues();
                row.put(Favorites.CONTAINER, item.container);
                row.put(Favorites.CELLX, item.cellX);
                row.put(Favorites.CELLY, item.cellY);
                row.put(Favorites.RANK, item.rank);
                row.put(Favorites.SCREEN, item.screenId);
                if (item instanceof LauncherAppWidgetInfo) {
                    row.put(Favorites.SPANX, item.spanX);
                    row.put(Favorites.SPANY, item.spanY);
                }
                values.add(row);
            }
        }

        HashSet<ItemInfo> newItemSet = new HashSet<>(newItems);
        ModelVerifier verifier = new ModelVerifier();
        StackTraceElement[] stackTrace = new Throwable().getStackTrace();
        enqueueDeleteRunnable(newModelTask(() -> {
            try (SQLiteTransaction transaction =
                    mModel.getModelDbController().newTransaction()) {
                for (int i = 0; i < items.size(); i++) {
                    ItemInfo item = items.get(i);
                    if (newItemSet.contains(item)) {
                        mModel.getModelDbController().insert(values.get(i));
                    } else {
                        int updated = mModel.getModelDbController().update(
                                values.get(i), itemIdMatch(item.id), null);
                        if (updated != 1) {
                            throw new IllegalStateException(
                                    "Expected one database row for item " + item.id
                                            + ", updated " + updated);
                        }
                    }
                }
                transaction.commit();

                if (!existingItems.isEmpty()) {
                    synchronized (mBgDataModel) {
                        for (ItemInfo item : existingItems) {
                            checkItemInfoLocked(item.id, item, stackTrace);
                            if (item.container != Favorites.CONTAINER_DESKTOP
                                    && item.container != Favorites.CONTAINER_HOTSEAT
                                    && !(mBgDataModel.itemsIdMap.get(item.container)
                                            instanceof CollectionInfo)) {
                                Log.e(TAG, "Collection item has an invalid parent: " + item);
                            }
                        }
                        verifier.verifyModel();
                    }
                    mBgDataModel.updateItems(existingItems, mOwner);
                }

                if (!newItems.isEmpty()) {
                    synchronized (mBgDataModel) {
                        for (ItemInfo item : newItems) {
                            checkItemInfoLocked(item.id, item, stackTrace);
                        }
                        mBgDataModel.addItems(mContext, newItems, mOwner);
                        verifier.verifyModel();
                    }
                }

                notifyOtherCallbacks(callbacks -> {
                    if (!newItems.isEmpty()) {
                        callbacks.bindItemsAdded(newItems);
                    }
                    if (!existingItems.isEmpty()) {
                        callbacks.bindItemsUpdated(new HashSet<>(existingItems));
                    }
                    if (parent != null) {
                        callbacks.bindItemsUpdated(Collections.singleton(parent));
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Failed to persist collection children; reloading model", e);
                mModel.forceReload();
            }
        }));
    }

    /**
     * Persists a complete ordered collection child set atomically. New shortcuts are inserted,
     * existing children are moved, and the in-memory collection is replaced only after commit.
     */
    public void persistCollectionItemsInDatabase(CollectionInfo parent, List<ItemInfo> orderedItems,
            int container, int screen, int columns, @Nullable Runnable onComplete) {
        persistCollectionItemsInDatabase(
                parent, orderedItems, container, screen, columns, true, onComplete);
    }

    public void persistCollectionItemsInDatabase(CollectionInfo parent, List<ItemInfo> orderedItems,
            int container, int screen, int columns, boolean notifyParent,
            @Nullable Runnable onComplete) {
        persistCollectionItemsInDatabase(
                parent, orderedItems, container, screen, columns, notifyParent,
                false, onComplete);
    }

    /**
     * Persists explicit local cell positions when requested by interactive Area widget resizing.
     */
    public void persistCollectionItemsInDatabase(CollectionInfo parent, List<ItemInfo> orderedItems,
            int container, int screen, int columns, boolean notifyParent,
            boolean useExistingPositions, @Nullable Runnable onComplete) {
        if (columns <= 0) {
            throw new IllegalArgumentException("Collection column count must be positive");
        }
        if (useExistingPositions && !(parent instanceof GroupInfo)) {
            throw new IllegalArgumentException(
                    "Explicit child positions are only supported for Areas");
        }
        ArrayList<ItemInfo> items = new ArrayList<>(orderedItems);
        HashSet<ItemInfo> uniqueItems = new HashSet<>();
        HashSet<Integer> uniqueIds = new HashSet<>();
        for (ItemInfo item : items) {
            if (!(item instanceof WorkspaceItemInfo) && !(item instanceof FolderInfo)
                    && !(item instanceof LauncherAppWidgetInfo)) {
                throw new IllegalArgumentException(
                        "Unsupported collection child type: " + item.getClass());
            }
            if (item instanceof LauncherAppWidgetInfo && item.spanX > columns) {
                throw new IllegalArgumentException("Widget is wider than its Area: " + item);
            }
            if (!uniqueItems.add(item)
                    || (item.id != ItemInfo.NO_ID && !uniqueIds.add(item.id))) {
                throw new IllegalArgumentException("Duplicate collection child: " + item);
            }
        }
        ArrayList<ContentValues> values = new ArrayList<>();
        HashSet<Long> occupiedCells = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            ItemInfo item = items.get(i);
            int spanX = item instanceof LauncherAppWidgetInfo ? Math.max(1, item.spanX) : 1;
            int spanY = item instanceof LauncherAppWidgetInfo ? Math.max(1, item.spanY) : 1;
            int cellX = 0;
            int cellY = 0;
            boolean placed = false;
            if (useExistingPositions) {
                cellX = item.cellX;
                cellY = item.cellY;
                if (cellX < 0 || cellY < 0 || spanX > columns
                        || cellX + spanX > columns) {
                    throw new IllegalArgumentException("Invalid collection child position: " + item);
                }
                for (int dy = 0; dy < spanY; dy++) {
                    for (int dx = 0; dx < spanX; dx++) {
                        long key = (((long) (cellY + dy)) << 32)
                                | (cellX + dx & 0xffffffffL);
                        if (occupiedCells.contains(key)) {
                            throw new IllegalArgumentException(
                                    "Overlapping collection child position: " + item);
                        }
                        occupiedCells.add(key);
                    }
                }
                placed = true;
            } else {
                for (int y = 0; !placed; y++) {
                    for (int x = 0; x <= columns - spanX; x++) {
                        boolean vacant = true;
                        for (int dy = 0; dy < spanY && vacant; dy++) {
                            for (int dx = 0; dx < spanX; dx++) {
                                long key = (((long) (y + dy)) << 32)
                                        | (x + dx & 0xffffffffL);
                                if (occupiedCells.contains(key)) {
                                    vacant = false;
                                    break;
                                }
                            }
                        }
                        if (vacant) {
                            cellX = x;
                            cellY = y;
                            placed = true;
                            break;
                        }
                    }
                }
                for (int dy = 0; dy < spanY; dy++) {
                    for (int dx = 0; dx < spanX; dx++) {
                        occupiedCells.add(
                                (((long) (cellY + dy)) << 32) | (cellX + dx & 0xffffffffL));
                    }
                }
            }
            CellPos modelPos = mCellPosMapper.mapPresenterToModel(
                    cellX, cellY, screen, container);
            ContentValues row = new ContentValues();
            row.put(Favorites.CONTAINER, container);
            row.put(Favorites.CELLX, modelPos.cellX);
            row.put(Favorites.CELLY, modelPos.cellY);
            row.put(Favorites.RANK, i);
            row.put(Favorites.SCREEN, modelPos.screenId);
            row.put(Favorites.SPANX, spanX);
            row.put(Favorites.SPANY, spanY);
            values.add(row);
        }
        enqueueDeleteRunnable(new UpdateCollectionItemsRunnable(
                parent, items, values, notifyParent, onComplete));
    }

    /**
     * Moves children between two collections in one database transaction. Neither collection's
     * in-memory order changes unless every source and target row commits successfully.
     */
    public void persistCollectionMoveInDatabase(CollectionInfo sourceParent,
            List<ItemInfo> sourceItems, int sourceColumns,
            CollectionInfo targetParent, List<ItemInfo> targetItems, int targetColumns,
            @Nullable Runnable onComplete) {
        if ((!(sourceParent instanceof GroupInfo) && !(sourceParent instanceof FolderInfo))
                || (!(targetParent instanceof GroupInfo)
                        && !(targetParent instanceof FolderInfo))) {
            throw new IllegalArgumentException("Atomic moves require Area or Folder parents");
        }
        if (sourceParent == targetParent || sourceParent.id == targetParent.id) {
            throw new IllegalArgumentException("Source and target collections must differ");
        }
        ArrayList<ItemInfo> source = new ArrayList<>(sourceItems);
        ArrayList<ItemInfo> target = new ArrayList<>(targetItems);
        for (ItemInfo item : source) {
            if (!collectionAcceptsItem(sourceParent, item)) {
                throw new IllegalArgumentException(
                        "Source collection cannot contain child type: " + item.getClass());
            }
        }
        for (ItemInfo item : target) {
            if (!collectionAcceptsItem(targetParent, item)) {
                throw new IllegalArgumentException(
                        "Target collection cannot contain child type: " + item.getClass());
            }
        }
        HashSet<ItemInfo> uniqueItems = new HashSet<>();
        HashSet<Integer> uniqueIds = new HashSet<>();
        for (ItemInfo item : source) {
            if (!uniqueItems.add(item)
                    || (item.id != ItemInfo.NO_ID && !uniqueIds.add(item.id))) {
                throw new IllegalArgumentException("Duplicate source collection child: " + item);
            }
        }
        for (ItemInfo item : target) {
            if (!uniqueItems.add(item)
                    || (item.id != ItemInfo.NO_ID && !uniqueIds.add(item.id))) {
                throw new IllegalArgumentException("Child exists in both collections: " + item);
            }
        }
        ArrayList<ContentValues> sourceValues = buildCollectionItemValues(
                source, sourceParent, sourceColumns);
        ArrayList<ContentValues> targetValues = buildCollectionItemValues(
                target, targetParent, targetColumns);
        enqueueDeleteRunnable(new UpdateCollectionMoveRunnable(
                sourceParent, source, sourceValues, targetParent, target, targetValues,
                onComplete));
    }

    private boolean collectionAcceptsItem(CollectionInfo parent, ItemInfo item) {
        if (parent instanceof FolderInfo) {
            return item instanceof FolderInfo || FolderInfo.willAcceptItemType(item.itemType);
        }
        return item instanceof WorkspaceItemInfo || item instanceof FolderInfo
                || item instanceof LauncherAppWidgetInfo;
    }

    private ArrayList<ContentValues> buildCollectionItemValues(
            List<ItemInfo> items, CollectionInfo parent, int columns) {
        int container = parent.id;
        int screen = 0;
        if (columns <= 0) {
            throw new IllegalArgumentException("Collection column count must be positive");
        }
        ArrayList<ContentValues> values = new ArrayList<>();
        HashSet<Long> occupiedCells = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            ItemInfo item = items.get(i);
            if (parent instanceof FolderInfo) {
                ContentValues row = new ContentValues();
                row.put(Favorites.CONTAINER, container);
                row.put(Favorites.CELLX,
                        item instanceof LauncherAppWidgetInfo ? item.cellX : 0);
                row.put(Favorites.CELLY,
                        item instanceof LauncherAppWidgetInfo ? item.cellY : 0);
                row.put(Favorites.RANK, i);
                row.put(Favorites.SCREEN, screen);
                if (item instanceof LauncherAppWidgetInfo) {
                    row.put(Favorites.SPANX, item.spanX);
                    row.put(Favorites.SPANY, item.spanY);
                }
                values.add(row);
                continue;
            }
            if (!(item instanceof WorkspaceItemInfo) && !(item instanceof FolderInfo)
                    && !(item instanceof LauncherAppWidgetInfo)) {
                throw new IllegalArgumentException(
                        "Unsupported collection child type: " + item.getClass());
            }
            int spanX = item instanceof LauncherAppWidgetInfo
                    ? Math.max(1, item.spanX) : 1;
            int spanY = item instanceof LauncherAppWidgetInfo
                    ? Math.max(1, item.spanY) : 1;
            if (spanX > columns) {
                throw new IllegalArgumentException("Widget is wider than its collection: " + item);
            }
            int cellX = 0;
            int cellY = 0;
            boolean placed = false;
            for (int y = 0; !placed; y++) {
                for (int x = 0; x <= columns - spanX; x++) {
                    boolean vacant = true;
                    for (int dy = 0; dy < spanY && vacant; dy++) {
                        for (int dx = 0; dx < spanX; dx++) {
                            long key = (((long) (y + dy)) << 32)
                                    | (x + dx & 0xffffffffL);
                            if (occupiedCells.contains(key)) {
                                vacant = false;
                                break;
                            }
                        }
                    }
                    if (vacant) {
                        cellX = x;
                        cellY = y;
                        placed = true;
                        break;
                    }
                }
            }
            for (int dy = 0; dy < spanY; dy++) {
                for (int dx = 0; dx < spanX; dx++) {
                    occupiedCells.add((((long) (cellY + dy)) << 32)
                            | (cellX + dx & 0xffffffffL));
                }
            }
            CellPos modelPos = mCellPosMapper.mapPresenterToModel(
                    cellX, cellY, screen, container);
            ContentValues row = new ContentValues();
            row.put(Favorites.CONTAINER, container);
            row.put(Favorites.CELLX, modelPos.cellX);
            row.put(Favorites.CELLY, modelPos.cellY);
            row.put(Favorites.RANK, i);
            row.put(Favorites.SCREEN, modelPos.screenId);
            values.add(row);
        }
        return values;
    }

    private class UpdateCollectionMoveRunnable extends UpdateItemBaseRunnable {
        private final CollectionInfo mSourceParent;
        private final ArrayList<ItemInfo> mSourceItems;
        private final ArrayList<ContentValues> mSourceValues;
        private final CollectionInfo mTargetParent;
        private final ArrayList<ItemInfo> mTargetItems;
        private final ArrayList<ContentValues> mTargetValues;
        @Nullable
        private final Runnable mOnComplete;

        UpdateCollectionMoveRunnable(CollectionInfo sourceParent,
                ArrayList<ItemInfo> sourceItems, ArrayList<ContentValues> sourceValues,
                CollectionInfo targetParent, ArrayList<ItemInfo> targetItems,
                ArrayList<ContentValues> targetValues, @Nullable Runnable onComplete) {
            mSourceParent = sourceParent;
            mSourceItems = sourceItems;
            mSourceValues = sourceValues;
            mTargetParent = targetParent;
            mTargetItems = targetItems;
            mTargetValues = targetValues;
            mOnComplete = onComplete;
        }

        @Override
        public void runImpl() {
            ArrayList<ItemInfo> allItems = new ArrayList<>(mSourceItems);
            allItems.addAll(mTargetItems);
            ArrayList<ContentValues> allValues = new ArrayList<>(mSourceValues);
            allValues.addAll(mTargetValues);
            ArrayList<ItemInfo> insertedItems = new ArrayList<>();
            ArrayList<ItemInfo> updatedItems = new ArrayList<>();
            ArrayList<Integer> assignedIds = new ArrayList<>();
            try (SQLiteTransaction transaction =
                    mModel.getModelDbController().newTransaction()) {
                for (int i = 0; i < allItems.size(); i++) {
                    ItemInfo item = allItems.get(i);
                    ContentValues row = allValues.get(i);
                    if (item.id == ItemInfo.NO_ID) {
                        int itemId = mModel.getModelDbController().generateNewItemId();
                        ItemInfo persisted;
                        if (item instanceof WorkspaceItemInfo) {
                            persisted = new WorkspaceItemInfo((WorkspaceItemInfo) item);
                        } else if (item instanceof LauncherAppWidgetInfo) {
                            persisted = item;
                        } else {
                            throw new IllegalArgumentException(
                                    "New collection items must be shortcuts or widgets: "
                                            + item.getClass());
                        }
                        persisted.id = itemId;
                        persisted.container = row.getAsInteger(Favorites.CONTAINER);
                        persisted.cellX = row.getAsInteger(Favorites.CELLX);
                        persisted.cellY = row.getAsInteger(Favorites.CELLY);
                        persisted.rank = row.getAsInteger(Favorites.RANK);
                        persisted.screenId = row.getAsInteger(Favorites.SCREEN);
                        ContentWriter writer = new ContentWriter(mContext);
                        persisted.onAddToDatabase(writer);
                        writer.put(Favorites._ID, itemId);
                        int insertedId = mModel.getModelDbController().insert(
                                writer.getValues(mContext));
                        if (insertedId != itemId) {
                            throw new IllegalStateException(
                                    "Expected inserted item " + itemId + ", got " + insertedId);
                        }
                        assignedIds.add(itemId);
                        insertedItems.add(item);
                    } else {
                        int updated = mModel.getModelDbController().update(
                                row, itemIdMatch(item.id), null);
                        if (updated != 1) {
                            throw new IllegalStateException(
                                    "Expected one database row for item " + item.id
                                            + ", updated " + updated);
                        }
                        assignedIds.add(item.id);
                        updatedItems.add(item);
                    }
                }
                transaction.commit();

                synchronized (mBgDataModel) {
                    for (int i = 0; i < allItems.size(); i++) {
                        ItemInfo item = allItems.get(i);
                        ContentValues row = allValues.get(i);
                        item.id = assignedIds.get(i);
                        item.container = row.getAsInteger(Favorites.CONTAINER);
                        item.cellX = row.getAsInteger(Favorites.CELLX);
                        item.cellY = row.getAsInteger(Favorites.CELLY);
                        item.rank = row.getAsInteger(Favorites.RANK);
                        item.screenId = row.getAsInteger(Favorites.SCREEN);
                    }
                    mSourceParent.getContents().clear();
                    for (ItemInfo item : mSourceItems) {
                        mSourceParent.add(item);
                    }
                    mTargetParent.getContents().clear();
                    for (ItemInfo item : mTargetItems) {
                        mTargetParent.add(item);
                    }
                    if (!insertedItems.isEmpty()) {
                        mBgDataModel.addItems(mContext, insertedItems, mOwner);
                    }
                    if (!updatedItems.isEmpty()) {
                        mBgDataModel.updateItems(updatedItems, mOwner);
                    }
                    for (ItemInfo item : allItems) {
                        updateItemArrays(item, item.id);
                    }
                }
                HashSet<ItemInfo> updatedParents = new HashSet<>();
                updatedParents.add(mSourceParent);
                updatedParents.add(mTargetParent);
                notifyOtherCallbacks(callbacks -> {
                    if (!insertedItems.isEmpty()) {
                        callbacks.bindItemsAdded(insertedItems);
                    }
                    if (!updatedItems.isEmpty()) {
                        callbacks.bindItemsUpdated(new HashSet<>(updatedItems));
                    }
                    callbacks.bindItemsUpdated(updatedParents);
                });
                if (mOnComplete != null) {
                    mUiExecutor.execute(mOnComplete);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to move children between collections; reloading model", e);
                mModel.forceReload();
            }
        }
    }

    /**
     * Extracts one Area child to the workspace while compacting the Area in the same transaction.
     */
    public void persistCollectionMoveToWorkspaceInDatabase(CollectionInfo sourceParent,
            List<ItemInfo> sourceItems, int sourceColumns, ItemInfo movedItem,
            int container, int screen, int cellX, int cellY, @Nullable Runnable onComplete) {
        if (!(sourceParent instanceof GroupInfo)) {
            throw new IllegalArgumentException("Atomic workspace extraction requires an Area source");
        }
        if (container != Favorites.CONTAINER_DESKTOP && container != Favorites.CONTAINER_HOTSEAT) {
            throw new IllegalArgumentException("Collection children can only move to workspace");
        }
        ArrayList<ItemInfo> remaining = new ArrayList<>(sourceItems);
        if (remaining.stream().anyMatch(item ->
                item == movedItem || (item.id != ItemInfo.NO_ID && item.id == movedItem.id))) {
            throw new IllegalArgumentException("Moved child is still present in source collection");
        }
        ArrayList<ContentValues> sourceValues = buildCollectionItemValues(
                remaining, sourceParent, sourceColumns);
        CellPos modelPos = mCellPosMapper.mapPresenterToModel(
                cellX, cellY, screen, container);
        ContentValues movedValues = new ContentValues();
        movedValues.put(Favorites.CONTAINER, container);
        movedValues.put(Favorites.CELLX, modelPos.cellX);
        movedValues.put(Favorites.CELLY, modelPos.cellY);
        movedValues.put(Favorites.RANK, movedItem.rank);
        movedValues.put(Favorites.SCREEN, modelPos.screenId);
        enqueueDeleteRunnable(new UpdateCollectionWorkspaceMoveRunnable(
                sourceParent, remaining, sourceValues, movedItem, movedValues, onComplete));
    }

    private class UpdateCollectionWorkspaceMoveRunnable extends UpdateItemBaseRunnable {
        private final CollectionInfo mSourceParent;
        private final ArrayList<ItemInfo> mSourceItems;
        private final ArrayList<ContentValues> mSourceValues;
        private final ItemInfo mMovedItem;
        private final ContentValues mMovedValues;
        @Nullable
        private final Runnable mOnComplete;

        UpdateCollectionWorkspaceMoveRunnable(CollectionInfo sourceParent,
                ArrayList<ItemInfo> sourceItems, ArrayList<ContentValues> sourceValues,
                ItemInfo movedItem, ContentValues movedValues, @Nullable Runnable onComplete) {
            mSourceParent = sourceParent;
            mSourceItems = sourceItems;
            mSourceValues = sourceValues;
            mMovedItem = movedItem;
            mMovedValues = movedValues;
            mOnComplete = onComplete;
        }

        @Override
        public void runImpl() {
            ArrayList<ItemInfo> allItems = new ArrayList<>();
            allItems.add(mMovedItem);
            allItems.addAll(mSourceItems);
            ArrayList<ContentValues> allValues = new ArrayList<>();
            allValues.add(mMovedValues);
            allValues.addAll(mSourceValues);
            ArrayList<ItemInfo> insertedItems = new ArrayList<>();
            ArrayList<ItemInfo> updatedItems = new ArrayList<>();
            ArrayList<Integer> assignedIds = new ArrayList<>();
            try (SQLiteTransaction transaction =
                    mModel.getModelDbController().newTransaction()) {
                for (int i = 0; i < allItems.size(); i++) {
                    ItemInfo item = allItems.get(i);
                    ContentValues row = allValues.get(i);
                    if (item.id == ItemInfo.NO_ID) {
                        if (!(item instanceof WorkspaceItemInfo)) {
                            throw new IllegalArgumentException(
                                    "Only shortcuts can be newly inserted during extraction");
                        }
                        int itemId = mModel.getModelDbController().generateNewItemId();
                        WorkspaceItemInfo persisted = new WorkspaceItemInfo(
                                (WorkspaceItemInfo) item);
                        persisted.id = itemId;
                        persisted.container = row.getAsInteger(Favorites.CONTAINER);
                        persisted.cellX = row.getAsInteger(Favorites.CELLX);
                        persisted.cellY = row.getAsInteger(Favorites.CELLY);
                        persisted.rank = row.getAsInteger(Favorites.RANK);
                        persisted.screenId = row.getAsInteger(Favorites.SCREEN);
                        ContentWriter writer = new ContentWriter(mContext);
                        persisted.onAddToDatabase(writer);
                        writer.put(Favorites._ID, itemId);
                        int insertedId = mModel.getModelDbController().insert(
                                writer.getValues(mContext));
                        if (insertedId != itemId) {
                            throw new IllegalStateException(
                                    "Expected inserted item " + itemId + ", got " + insertedId);
                        }
                        assignedIds.add(itemId);
                        insertedItems.add(item);
                    } else {
                        int updated = mModel.getModelDbController().update(
                                row, itemIdMatch(item.id), null);
                        if (updated != 1) {
                            throw new IllegalStateException(
                                    "Expected one database row for item " + item.id
                                            + ", updated " + updated);
                        }
                        assignedIds.add(item.id);
                        updatedItems.add(item);
                    }
                }
                transaction.commit();

                synchronized (mBgDataModel) {
                    for (int i = 0; i < allItems.size(); i++) {
                        ItemInfo item = allItems.get(i);
                        ContentValues row = allValues.get(i);
                        item.id = assignedIds.get(i);
                        item.container = row.getAsInteger(Favorites.CONTAINER);
                        item.cellX = row.getAsInteger(Favorites.CELLX);
                        item.cellY = row.getAsInteger(Favorites.CELLY);
                        item.rank = row.getAsInteger(Favorites.RANK);
                        item.screenId = row.getAsInteger(Favorites.SCREEN);
                    }
                    mSourceParent.getContents().clear();
                    for (ItemInfo item : mSourceItems) {
                        mSourceParent.add(item);
                    }
                    if (!insertedItems.isEmpty()) {
                        mBgDataModel.addItems(mContext, insertedItems, mOwner);
                    }
                    if (!updatedItems.isEmpty()) {
                        mBgDataModel.updateItems(updatedItems, mOwner);
                    }
                    for (ItemInfo item : allItems) {
                        updateItemArrays(item, item.id);
                    }
                }
                HashSet<ItemInfo> updatedParents = new HashSet<>();
                updatedParents.add(mSourceParent);
                notifyOtherCallbacks(callbacks -> {
                    if (!insertedItems.isEmpty()) {
                        callbacks.bindItemsAdded(insertedItems);
                    }
                    if (!updatedItems.isEmpty()) {
                        callbacks.bindItemsUpdated(new HashSet<>(updatedItems));
                    }
                    callbacks.bindItemsUpdated(updatedParents);
                });
                if (mOnComplete != null) {
                    mUiExecutor.execute(mOnComplete);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to extract child from collection; reloading model", e);
                mModel.forceReload();
            }
        }
    }

    private class UpdateCollectionItemsRunnable extends UpdateItemBaseRunnable {
        private final CollectionInfo mParent;
        private final ArrayList<ItemInfo> mItems;
        private final ArrayList<ContentValues> mValues;
        private final boolean mNotifyParent;
        @Nullable
        private final Runnable mOnComplete;

        UpdateCollectionItemsRunnable(CollectionInfo parent, ArrayList<ItemInfo> items,
                ArrayList<ContentValues> values, boolean notifyParent,
                @Nullable Runnable onComplete) {
            mParent = parent;
            mItems = items;
            mValues = values;
            mNotifyParent = notifyParent;
            mOnComplete = onComplete;
        }

        @Override
        public void runImpl() {
            ArrayList<ItemInfo> insertedItems = new ArrayList<>();
            ArrayList<ItemInfo> updatedItems = new ArrayList<>();
            ArrayList<Integer> assignedIds = new ArrayList<>();
            try (SQLiteTransaction t = mModel.getModelDbController().newTransaction()) {
                for (int i = 0; i < mItems.size(); i++) {
                    ItemInfo item = mItems.get(i);
                    ContentValues row = mValues.get(i);
                    if (!(item instanceof WorkspaceItemInfo) && !(item instanceof FolderInfo)
                            && !(item instanceof LauncherAppWidgetInfo)) {
                        throw new IllegalArgumentException(
                                "Unsupported collection child type: " + item.getClass());
                    }
                    if (item.id == ItemInfo.NO_ID) {
                        int itemId = mModel.getModelDbController().generateNewItemId();
                        ItemInfo persisted;
                        if (item instanceof WorkspaceItemInfo) {
                            persisted = new WorkspaceItemInfo((WorkspaceItemInfo) item);
                        } else if (item instanceof LauncherAppWidgetInfo) {
                            persisted = item;
                        } else {
                            throw new IllegalArgumentException(
                                    "New collection items must be shortcuts or widgets: "
                                            + item.getClass());
                        }
                        persisted.id = itemId;
                        persisted.container = row.getAsInteger(Favorites.CONTAINER);
                        persisted.cellX = row.getAsInteger(Favorites.CELLX);
                        persisted.cellY = row.getAsInteger(Favorites.CELLY);
                        persisted.rank = row.getAsInteger(Favorites.RANK);
                        persisted.screenId = row.getAsInteger(Favorites.SCREEN);
                        ContentWriter writer = new ContentWriter(mContext);
                        persisted.onAddToDatabase(writer);
                        writer.put(Favorites._ID, itemId);
                        int insertedId = mModel.getModelDbController().insert(writer.getValues(mContext));
                        if (insertedId != itemId) {
                            throw new IllegalStateException(
                                    "Expected inserted item " + itemId + ", got " + insertedId);
                        }
                        assignedIds.add(itemId);
                        insertedItems.add(item);
                    } else {
                        int updated = mModel.getModelDbController().update(
                                row, itemIdMatch(item.id), null);
                        if (updated != 1) {
                            throw new IllegalStateException(
                                    "Expected one database row for item " + item.id
                                            + ", updated " + updated);
                        }
                        assignedIds.add(item.id);
                        updatedItems.add(item);
                    }
                }
                t.commit();

                synchronized (mBgDataModel) {
                    for (int i = 0; i < mItems.size(); i++) {
                        ItemInfo item = mItems.get(i);
                        ContentValues row = mValues.get(i);
                        item.id = assignedIds.get(i);
                        item.container = row.getAsInteger(Favorites.CONTAINER);
                        item.cellX = row.getAsInteger(Favorites.CELLX);
                        item.cellY = row.getAsInteger(Favorites.CELLY);
                        item.rank = row.getAsInteger(Favorites.RANK);
                        item.screenId = row.getAsInteger(Favorites.SCREEN);
                    }
                    mParent.getContents().clear();
                    for (ItemInfo item : mItems) {
                        mParent.add(item);
                    }
                    if (!insertedItems.isEmpty()) {
                        mBgDataModel.addItems(mContext, insertedItems, mOwner);
                    }
                    if (!updatedItems.isEmpty()) {
                        mBgDataModel.updateItems(updatedItems, mOwner);
                    }
                    for (ItemInfo item : mItems) {
                        updateItemArrays(item, item.id);
                    }
                }
                if (mNotifyParent) {
                    notifyOtherCallbacks(c -> {
                        c.bindItemsUpdated(new HashSet<>(mItems));
                        c.bindItemsUpdated(Collections.singleton(mParent));
                    });
                }
                if (mOnComplete != null) {
                    mUiExecutor.execute(mOnComplete);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to persist collection children; reloading model", e);
                mModel.forceReload();
            }
        }
    }

    /**
     * Remaps workspace screen ids for all desktop items using the provided mapping.
     */
    public void moveWorkspaceScreensInDatabase(SparseIntArray screenIdMap) {
        moveWorkspaceScreensInDatabase(screenIdMap, null);
    }

    /**
     * Remaps workspace screen ids for all desktop items using the provided mapping.
     *
     * @param onComplete optional runnable executed on the main thread after item callbacks are
     *                   dispatched (always runs, including when there are no item updates).
     */
    public void moveWorkspaceScreensInDatabase(SparseIntArray screenIdMap, Runnable onComplete) {
        if (screenIdMap == null || screenIdMap.size() == 0) {
            if (onComplete != null) {
                mUiExecutor.execute(onComplete);
            }
            return;
        }
        ModelVerifier verifier = new ModelVerifier();
        enqueueDeleteRunnable(newModelTask(() -> {
            try (SQLiteTransaction t = mModel.getModelDbController().newTransaction()) {
                // First pass to temporary ids to avoid collisions in cycles.
                for (int i = 0; i < screenIdMap.size(); i++) {
                    int fromScreenId = screenIdMap.keyAt(i);
                    int tempScreenId = Integer.MIN_VALUE + i;
                    ContentValues tempValues = new ContentValues();
                    tempValues.put(Favorites.SCREEN, tempScreenId);
                    mModel.getModelDbController().update(
                            tempValues,
                            Favorites.CONTAINER + "=" + Favorites.CONTAINER_DESKTOP + " AND "
                                    + Favorites.SCREEN + "=" + fromScreenId,
                            null);
                }
                // Second pass to final ids.
                for (int i = 0; i < screenIdMap.size(); i++) {
                    int toScreenId = screenIdMap.valueAt(i);
                    int tempScreenId = Integer.MIN_VALUE + i;
                    ContentValues finalValues = new ContentValues();
                    finalValues.put(Favorites.SCREEN, toScreenId);
                    mModel.getModelDbController().update(
                            finalValues,
                            Favorites.CONTAINER + "=" + Favorites.CONTAINER_DESKTOP + " AND "
                                    + Favorites.SCREEN + "=" + tempScreenId,
                            null);
                }
                t.commit();
            } catch (Exception e) {
                Log.e(TAG, "Failed to remap workspace screens", e);
                if (onComplete != null) {
                    mUiExecutor.execute(onComplete);
                }
                return;
            }

            ArrayList<ItemInfo> updatedItems = new ArrayList<>();
            synchronized (mBgDataModel) {
                for (ItemInfo item : mBgDataModel.itemsIdMap) {
                    if (item.container != Favorites.CONTAINER_DESKTOP) {
                        continue;
                    }
                    int newScreenId = screenIdMap.get(item.screenId, item.screenId);
                    if (newScreenId != item.screenId) {
                        item.screenId = newScreenId;
                        updatedItems.add(item);
                    }
                }
                if (!updatedItems.isEmpty()) {
                    mBgDataModel.updateItems(updatedItems, mOwner);
                }
                verifier.verifyModel();
            }
            final HashSet<ItemInfo> updates = new HashSet<>(updatedItems);
            mUiExecutor.execute(() -> {
                if (!updates.isEmpty()) {
                    if (mOwner != null) {
                        mOwner.bindItemsUpdated(updates);
                    }
                    notifyOtherCallbacks(c -> c.bindItemsUpdated(updates));
                }
                if (onComplete != null) {
                    onComplete.run();
                }
            });
        }));
    }

    /**
     * Persists explicit workspace screen order synchronously.
     */
    public void persistWorkspaceScreenOrderSync(IntArray screenOrder) {
        if (screenOrder == null || screenOrder.isEmpty()) {
            return;
        }
        String serialized = screenOrder.toConcatString();
        LauncherPrefs.get(mContext).putSync(LauncherPrefs.WORKSPACE_SCREEN_ORDER.to(serialized));
    }

    /**
     * Move and/or resize item in the DB to a new <container, screen, cellX, cellY,
     * spanX, spanY>
     */
    public void modifyItemInDatabase(final ItemInfo item,
            int container, int screenId, int cellX, int cellY, int spanX, int spanY) {
        updateItemInfoProps(item, container, screenId, cellX, cellY);
        item.spanX = spanX;
        item.spanY = spanY;
        notifyItemModified(item);
        new UpdateItemRunnable(item, () -> new ContentWriter(mContext)
                .put(Favorites.CONTAINER, item.container)
                .put(Favorites.CELLX, item.cellX)
                .put(Favorites.CELLY, item.cellY)
                .put(Favorites.RANK, item.rank)
                .put(Favorites.SPANX, item.spanX)
                .put(Favorites.SPANY, item.spanY)
                .put(Favorites.SCREEN, item.screenId))
                .executeOnModelThread();
    }

    /**
     * Update an item to the database in a specified container.
     */
    public void updateItemInDatabase(ItemInfo item) {
        notifyItemModified(item);
        new UpdateItemRunnable(item, () -> {
            ContentWriter writer = new ContentWriter(mContext);
            item.onAddToDatabase(writer);
            return writer;
        }).executeOnModelThread();
    }

    public void notifyItemModified(ItemInfo item) {
        notifyOtherCallbacks(c -> c.bindItemsUpdated(Collections.singleton(item)));
    }

    /**
     * Add an item to the database in a specified container. Sets the container,
     * screen, cellX and
     * cellY fields of the item. Also assigns an ID to the item.
     */
    public void addItemToDatabase(final ItemInfo item,
            int container, int screenId, int cellX, int cellY) {
        updateItemInfoProps(item, container, screenId, cellX, cellY);
        addItemsToDatabase(Collections.singletonList(item));
    }

    /**
     * Add provided items to the database. Also assigns an ID to each item.
     */
    public void addItemsToDatabase(final List<ItemInfo> items) {
        items.forEach(info -> info.id = mModel.getModelDbController().generateNewItemId());
        notifyOtherCallbacks(c -> c.bindItemsAdded(items));

        ModelVerifier verifier = new ModelVerifier();
        final StackTraceElement[] stackTrace = new Throwable().getStackTrace();
        newModelTask(() -> {
            // Write the item on background thread, as some properties might have been
            // updated in
            // the background.
            for (ItemInfo item: items) {
                final ContentWriter writer = new ContentWriter(mContext);
                item.onAddToDatabase(writer);
                writer.put(Favorites._ID, item.id);
                mModel.getModelDbController().insert(writer.getValues(mContext));
            }

            synchronized (mBgDataModel) {
                for (ItemInfo item: items) {
                    checkItemInfoLocked(item.id, item, stackTrace);
                }
                mBgDataModel.addItems(mContext, items, mOwner);
                verifier.verifyModel();
            }
        }).executeOnModelThread();
    }

    /**
     * Removes the specified item from the database
     */
    public void deleteItemFromDatabase(ItemInfo item, @Nullable final String reason) {
        deleteItemsFromDatabase(Arrays.asList(item), reason);
    }

    /**
     * Removes all the items from the database matching {@param matcher}.
     */
    public void deleteItemsFromDatabase(@NonNull final Predicate<ItemInfo> matcher,
            @Nullable final String reason) {
        deleteItemsFromDatabase(StreamSupport.stream(mBgDataModel.itemsIdMap.spliterator(), false)
                .filter(matcher).collect(Collectors.toList()), reason);
    }

    /**
     * Removes the specified items from the database
     */
    public void deleteItemsFromDatabase(final Collection<? extends ItemInfo> items,
            @Nullable final String reason) {
        ModelVerifier verifier = new ModelVerifier();
        FileLog.d(TAG, "removing items from db " + items.stream().map(
                (item) -> item.getTargetComponent() == null ? ""
                        : item.getTargetComponent().getPackageName())
                .collect(
                        Collectors.joining(","))
                + ". Reason: [" + (TextUtils.isEmpty(reason) ? "unknown" : reason) + "]");
        notifyDelete(items);
        enqueueDeleteRunnable(newModelTask(() -> {
            for (ItemInfo item : items) {
                mModel.getModelDbController().delete(itemIdMatch(item.id), null);
            }
            mBgDataModel.removeItem(mContext, items, mOwner);
            verifier.verifyModel();
        }));
    }

    /**
     * Remove the specified folder and all its contents from the database.
     */
    public void deleteCollectionAndContentsFromDatabase(final CollectionInfo info) {
        ModelVerifier verifier = new ModelVerifier();
        notifyDelete(Collections.singleton(info));

        enqueueDeleteRunnable(newModelTask(() -> {
            mModel.getModelDbController().delete(
                    Favorites.CONTAINER + "=" + info.id, null);

            mModel.getModelDbController().delete(
                    Favorites._ID + "=" + info.id, null);

            List<ItemInfo> itemsToDelete = new ArrayList<>(info.getContents());
            itemsToDelete.add(info);
            mBgDataModel.removeItem(mContext, itemsToDelete, mOwner);
            verifier.verifyModel();
        }));
    }

    /**
     * Deletes the widget info and the widget id.
     */
    public void deleteWidgetInfo(final LauncherAppWidgetInfo info, LauncherWidgetHolder holder,
            @Nullable final String reason) {
        notifyDelete(Collections.singleton(info));
        if (holder != null && !info.isCustomWidget() && info.isWidgetIdAllocated()) {
            // Deleting an app widget ID is a void call but writes to disk before returning
            // to the caller...
            enqueueDeleteRunnable(newModelTask(() -> holder.deleteAppWidgetId(info.appWidgetId)));
        }
        deleteItemFromDatabase(info, reason);
    }

    private void notifyDelete(Collection<? extends ItemInfo> items) {
        notifyOtherCallbacks(c -> c.bindWorkspaceComponentsRemoved(ItemInfoMatcher.ofItems(items)));
    }

    /**
     * Delete operations tracked using {@link #enqueueDeleteRunnable} will only be
     * called
     * if {@link #commitDelete} is called. Note that one of {@link #commitDelete()}
     * or
     * {@link #abortDelete} MUST be called after this method, or else all delete
     * operations will remain uncommitted indefinitely.
     */
    public void prepareToUndoDelete() {
        if (!mPreparingToUndo) {
            if (!mDeleteRunnables.isEmpty() && FeatureFlags.IS_STUDIO_BUILD) {
                throw new IllegalStateException("There are still uncommitted delete operations!");
            }
            mDeleteRunnables.clear();
            mPreparingToUndo = true;
        }
    }

    /**
     * If {@link #prepareToUndoDelete} has been called, we store the Runnable to be
     * run when
     * {@link #commitDelete()} is called (or abandoned if {@link #abortDelete} is
     * called).
     * Otherwise, we run the Runnable immediately.
     */
    private void enqueueDeleteRunnable(ModelTask r) {
        if (mPreparingToUndo) {
            mDeleteRunnables.add(r);
        } else {
            r.executeOnModelThread();
        }
    }

    public void commitDelete() {
        mPreparingToUndo = false;
        mDeleteRunnables.forEach(ModelTask::executeOnModelThread);
        mDeleteRunnables.clear();
    }

    /**
     * Aborts a previous delete operation pending commit
     */
    public void abortDelete() {
        mPreparingToUndo = false;
        mDeleteRunnables.clear();
        // We do a full reload here instead of just a rebind because Folders change
        // their internal
        // state when dragging an item out, which clobbers the rebind unless we load
        // from the DB.
        mModel.forceReload();
    }

    private void notifyOtherCallbacks(CallbackTask task) {
        if (mOwner == null) {
            // If the call is happening from a model, it will take care of updating the
            // callbacks
            return;
        }
        mUiExecutor.execute(() -> {
            for (Callbacks c : mModel.getCallbacks()) {
                if (c != mOwner) {
                    task.execute(c);
                }
            }
        });
    }

    private class UpdateItemRunnable extends UpdateItemBaseRunnable {
        private final ItemInfo mItem;
        private final Supplier<ContentWriter> mWriter;
        private final int mItemId;

        UpdateItemRunnable(ItemInfo item, Supplier<ContentWriter> writer) {
            mItem = item;
            mWriter = writer;
            mItemId = item.id;
        }

        @Override
        public void runImpl() {
            mModel.getModelDbController().update(
                    mWriter.get().getValues(mContext), itemIdMatch(mItemId), null);
            updateItemArrays(mItem, mItemId);
            mBgDataModel.updateItems(Collections.singletonList(mItem), mOwner);
        }
    }

    private class UpdateItemsRunnable extends UpdateItemBaseRunnable {
        private final ArrayList<ContentValues> mValues;
        private final ArrayList<ItemInfo> mItems;
        @Nullable
        private final CollectionInfo mParent;

        UpdateItemsRunnable(ArrayList<ItemInfo> items, ArrayList<ContentValues> values) {
            this(items, values, null);
        }

        UpdateItemsRunnable(ArrayList<ItemInfo> items, ArrayList<ContentValues> values,
                @Nullable CollectionInfo parent) {
            mValues = values;
            mItems = items;
            mParent = parent;
        }

        @Override
        public void runImpl() {
            try (SQLiteTransaction t = mModel.getModelDbController().newTransaction()) {
                int count = mItems.size();
                for (int i = 0; i < count; i++) {
                    ItemInfo item = mItems.get(i);
                    final int itemId = item.id;
                    int updated = mModel.getModelDbController().update(
                            mValues.get(i), itemIdMatch(itemId), null);
                    if (updated != 1) {
                        throw new IllegalStateException(
                                "Expected one database row for item " + itemId
                                        + ", updated " + updated);
                    }
                }
                t.commit();

                for (ItemInfo item : mItems) {
                    updateItemArrays(item, item.id);
                }
                mBgDataModel.updateItems(mItems, mOwner);
                notifyOtherCallbacks(c -> {
                    c.bindItemsUpdated(new HashSet<>(mItems));
                    if (mParent != null) {
                        c.bindItemsUpdated(Collections.singleton(mParent));
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Failed to move collection items; reloading model", e);
                mModel.forceReload();
            }
        }
    }

    private abstract class UpdateItemBaseRunnable extends ModelTask {
        private final StackTraceElement[] mStackTrace;
        private final ModelVerifier mVerifier = new ModelVerifier();

        UpdateItemBaseRunnable() {
            mStackTrace = new Throwable().getStackTrace();
        }

        protected void updateItemArrays(ItemInfo item, int itemId) {
            // Lock on mBgLock *after* the db operation
            synchronized (mBgDataModel) {
                checkItemInfoLocked(itemId, item, mStackTrace);

                if (item.container != Favorites.CONTAINER_DESKTOP &&
                        item.container != Favorites.CONTAINER_HOTSEAT) {
                    // Item is in a collection, make sure this collection exists
                    if (!(mBgDataModel.itemsIdMap.get(item.container) instanceof CollectionInfo)) {
                        // An items container is being set to a that of an item which is not in
                        // the list of collections.
                        String msg = "item: " + item + " container being set to: " +
                                item.container + ", not in the list of collections";
                        Log.e(TAG, msg);
                    }
                }
                mVerifier.verifyModel();
            }
        }
    }

    private abstract class ModelTask implements Runnable {

        private final int mLoadId = mBgDataModel.lastLoadId;

        @Override
        public final void run() {
            if (mLoadId != mModel.getLastLoadId()) {
                Log.d(TAG, "Model changed before the task could execute");
                return;
            }
            runImpl();
        }

        public final void executeOnModelThread() {
            MODEL_EXECUTOR.execute(this);
        }

        public abstract void runImpl();
    }

    private ModelTask newModelTask(Runnable r) {
        return new ModelTask() {
            @Override
            public void runImpl() {
                r.run();
            }
        };
    }

    /**
     * Utility class to verify model updates are propagated properly to the
     * callback.
     */
    public class ModelVerifier {

        final int startId;

        ModelVerifier() {
            startId = mBgDataModel.lastBindId;
        }

        void verifyModel() {
            if (!mVerifyChanges || !mModel.hasCallbacks()) {
                return;
            }

            int executeId = mBgDataModel.lastBindId;

            mUiExecutor.post(() -> {
                int currentId = mBgDataModel.lastBindId;
                if (currentId > executeId) {
                    // Model was already bound after job was executed.
                    return;
                }
                if (executeId == startId) {
                    // Bound model has not changed during the job
                    return;
                }

                // Bound model was changed between submitting the job and executing the job
                mModel.rebindCallbacks();
            });
        }
    }
}
