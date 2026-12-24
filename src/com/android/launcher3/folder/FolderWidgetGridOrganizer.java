/*
 * Copyright (C) 2026 The Android Open Source Project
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Packs native Folder children into pages while respecting hosted widget spans. */
public final class FolderWidgetGridOrganizer {

    private final int mColumns;
    private final int mRows;

    public FolderWidgetGridOrganizer(int columns, int rows) {
        if (columns <= 0 || rows <= 0) {
            throw new IllegalArgumentException("Folder grid dimensions must be positive");
        }
        mColumns = columns;
        mRows = rows;
    }

    public Layout arrange(List<? extends ItemInfo> items) {
        return arrange(items, null, 0, 0);
    }

    public Layout arrange(
            List<? extends ItemInfo> items,
            LauncherAppWidgetInfo resizedWidget,
            int resizedSpanX,
            int resizedSpanY) {
        ArrayList<Placement> placements = new ArrayList<>(items.size());
        ArrayList<int[][]> rankGrids = new ArrayList<>();
        ArrayList<Integer> pageItemCounts = new ArrayList<>();
        boolean[][] occupied = new boolean[mRows][mColumns];
        int page = 0;
        int pageItemCount = 0;

        for (int rank = 0; rank < items.size(); rank++) {
            ItemInfo item = items.get(rank);
            boolean isResizedWidget = item == resizedWidget
                    || (item instanceof LauncherAppWidgetInfo widget
                            && resizedWidget != null
                            && widget.appWidgetId == resizedWidget.appWidgetId);
            int spanX = item instanceof LauncherAppWidgetInfo
                    ? (isResizedWidget ? resizedSpanX : item.spanX) : 1;
            int spanY = item instanceof LauncherAppWidgetInfo
                    ? (isResizedWidget ? resizedSpanY : item.spanY) : 1;
            if (spanX < 1 || spanY < 1 || spanX > mColumns || spanY > mRows) {
                throw new IllegalArgumentException(
                        "Folder child span exceeds page bounds: " + item);
            }

            int[] cell = findVacantCell(occupied, spanX, spanY);
            if (cell == null) {
                pageItemCounts.add(pageItemCount);
                page++;
                pageItemCount = 0;
                occupied = new boolean[mRows][mColumns];
                cell = findVacantCell(occupied, spanX, spanY);
                if (cell == null) {
                    throw new IllegalArgumentException(
                            "Folder child cannot fit on an empty page: " + item);
                }
            }
            if (rankGrids.size() <= page) {
                int[][] grid = new int[mRows][mColumns];
                for (int[] row : grid) Arrays.fill(row, -1);
                rankGrids.add(grid);
            }
            int cellX = cell[0];
            int cellY = cell[1];
            for (int y = cellY; y < cellY + spanY; y++) {
                for (int x = cellX; x < cellX + spanX; x++) {
                    occupied[y][x] = true;
                    rankGrids.get(page)[y][x] = rank;
                }
            }
            placements.add(new Placement(rank, page, cellX, cellY, spanX, spanY));
            pageItemCount++;
        }
        if (!items.isEmpty()) {
            pageItemCounts.add(pageItemCount);
        }
        return new Layout(mColumns, mRows, placements, rankGrids, pageItemCounts);
    }

    private int[] findVacantCell(boolean[][] occupied, int spanX, int spanY) {
        for (int y = 0; y <= mRows - spanY; y++) {
            for (int x = 0; x <= mColumns - spanX; x++) {
                boolean vacant = true;
                for (int dy = 0; dy < spanY && vacant; dy++) {
                    for (int dx = 0; dx < spanX; dx++) {
                        if (occupied[y + dy][x + dx]) {
                            vacant = false;
                            break;
                        }
                    }
                }
                if (vacant) return new int[] {x, y};
            }
        }
        return null;
    }

    public static final class Placement {
        public final int rank;
        public final int page;
        public final int cellX;
        public final int cellY;
        public final int spanX;
        public final int spanY;

        Placement(int rank, int page, int cellX, int cellY, int spanX, int spanY) {
            this.rank = rank;
            this.page = page;
            this.cellX = cellX;
            this.cellY = cellY;
            this.spanX = spanX;
            this.spanY = spanY;
        }
    }

    public static final class Layout {
        private final int mColumns;
        private final int mRows;
        private final List<Placement> mPlacements;
        private final List<int[][]> mRankGrids;
        private final List<Integer> mPageItemCounts;

        Layout(int columns, int rows, List<Placement> placements,
                List<int[][]> rankGrids, List<Integer> pageItemCounts) {
            mColumns = columns;
            mRows = rows;
            mPlacements = Collections.unmodifiableList(placements);
            mRankGrids = Collections.unmodifiableList(rankGrids);
            mPageItemCounts = Collections.unmodifiableList(pageItemCounts);
        }

        public int getPageCount() {
            return mPageItemCounts.size();
        }

        public int getPageItemCount(int page) {
            return mPageItemCounts.get(page);
        }

        public int getPageStartRank(int page) {
            int rank = 0;
            for (int i = 0; i < page; i++) rank += mPageItemCounts.get(i);
            return rank;
        }

        public int getPageForRank(int rank) {
            return mPlacements.get(rank).page;
        }

        public Placement getPlacement(int rank) {
            return mPlacements.get(rank);
        }

        public int getRankAt(int page, int cellX, int cellY) {
            if (page < 0 || page >= mRankGrids.size()
                    || cellX < 0 || cellX >= mColumns
                    || cellY < 0 || cellY >= mRows) {
                return -1;
            }
            return mRankGrids.get(page)[cellY][cellX];
        }

        public int getNearestRank(int page, int cellX, int cellY) {
            int nearestRank = -1;
            int nearestDistance = Integer.MAX_VALUE;
            for (Placement placement : mPlacements) {
                if (placement.page != page) continue;
                int nearestX = Math.max(placement.cellX,
                        Math.min(cellX, placement.cellX + placement.spanX - 1));
                int nearestY = Math.max(placement.cellY,
                        Math.min(cellY, placement.cellY + placement.spanY - 1));
                int dx = nearestX - cellX;
                int dy = nearestY - cellY;
                int distance = dx * dx + dy * dy;
                if (distance < nearestDistance) {
                    nearestDistance = distance;
                    nearestRank = placement.rank;
                }
            }
            return nearestRank;
        }
    }
}
