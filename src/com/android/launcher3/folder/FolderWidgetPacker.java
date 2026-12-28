/*
 * Copyright (C) 2026 The Lunch Heir Authors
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

package com.android.launcher3.folder;

import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.LauncherAppWidgetInfo;

import java.util.ArrayList;
import java.util.List;

/** Packs ordered Folder or Area children into pages while respecting hosted widget spans. */
public final class FolderWidgetPacker {

    private FolderWidgetPacker() { }

    public static final class Placement {
        public final int page;
        public final int cellX;
        public final int cellY;
        public final int spanX;
        public final int spanY;

        private Placement(int page, int cellX, int cellY, int spanX, int spanY) {
            this.page = page;
            this.cellX = cellX;
            this.cellY = cellY;
            this.spanX = spanX;
            this.spanY = spanY;
        }
    }

    /**
     * One placement per item, null for a null item. A widget keeps its saved cell when that is free;
     * its cellX and cellY are updated to where it lands.
     */
    public static ArrayList<Placement> pack(List<ItemInfo> items, int columns, int rows) {
        if (columns < 1 || rows < 1) {
            throw new IllegalArgumentException("Folder grid dimensions must be positive");
        }

        ArrayList<Placement> placements = new ArrayList<>(items.size());
        int page = 0;
        boolean[][] occupied = new boolean[rows][columns];
        for (ItemInfo item : items) {
            if (item == null) {
                placements.add(null);
                continue;
            }
            boolean widget = item instanceof LauncherAppWidgetInfo;
            int spanX = widget ? Math.min(columns, Math.max(1, item.spanX)) : 1;
            int spanY = widget ? Math.min(rows, Math.max(1, item.spanY)) : 1;

            int[] position = null;
            if (widget && item.cellX >= 0 && item.cellY >= 0
                    && item.cellX + spanX <= columns && item.cellY + spanY <= rows
                    && isAvailable(occupied, item.cellX, item.cellY, spanX, spanY)) {
                position = new int[] {item.cellX, item.cellY};
            }
            if (position == null) {
                position = findAvailable(occupied, columns, rows, spanX, spanY);
            }
            if (position == null) {
                page++;
                occupied = new boolean[rows][columns];
                position = findAvailable(occupied, columns, rows, spanX, spanY);
            }
            if (position == null) {
                throw new IllegalStateException("Item cannot fit in a Folder page: " + item);
            }

            markOccupied(occupied, position[0], position[1], spanX, spanY);
            if (widget) {
                item.cellX = position[0];
                item.cellY = position[1];
            }
            placements.add(new Placement(page, position[0], position[1], spanX, spanY));
        }
        return placements;
    }

    private static int[] findAvailable(boolean[][] occupied, int columns, int rows,
            int spanX, int spanY) {
        for (int y = 0; y <= rows - spanY; y++) {
            for (int x = 0; x <= columns - spanX; x++) {
                if (isAvailable(occupied, x, y, spanX, spanY)) {
                    return new int[] {x, y};
                }
            }
        }
        return null;
    }

    private static boolean isAvailable(boolean[][] occupied, int cellX, int cellY,
            int spanX, int spanY) {
        for (int y = cellY; y < cellY + spanY; y++) {
            for (int x = cellX; x < cellX + spanX; x++) {
                if (occupied[y][x]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void markOccupied(boolean[][] occupied, int cellX, int cellY,
            int spanX, int spanY) {
        for (int y = cellY; y < cellY + spanY; y++) {
            for (int x = cellX; x < cellX + spanX; x++) {
                occupied[y][x] = true;
            }
        }
    }
}
