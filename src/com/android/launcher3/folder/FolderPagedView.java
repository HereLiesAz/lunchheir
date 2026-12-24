/*
 * Copyright (C) 2015 The Android Open Source Project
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

import static com.android.launcher3.AbstractFloatingView.TYPE_ALL;
import static com.android.launcher3.AbstractFloatingView.TYPE_FOLDER;
import static com.android.launcher3.Flags.enableLauncherVisualRefresh;
import static com.android.launcher3.folder.FolderGridOrganizer.createFolderGridOrganizer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Point;
import android.util.ArrayMap;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewDebug;

import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.AppWidgetResizeFrame;
import com.android.launcher3.Launcher;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.PagedView;
import com.android.launcher3.R;
import com.android.launcher3.ShortcutAndWidgetContainer;
import com.android.launcher3.Utilities;
import com.android.launcher3.apppairs.AppPairIcon;
import com.android.launcher3.celllayout.CellLayoutLayoutParams;
import com.android.launcher3.graphics.PathWrapper;
import com.android.launcher3.keyboard.ViewGroupFocusHelper;
import com.android.launcher3.model.data.AppInfo;
import com.android.launcher3.model.data.AppPairInfo;
import com.android.launcher3.model.data.FolderInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.ItemInfoWithIcon;
import com.android.launcher3.model.data.LauncherAppWidgetInfo;
import com.android.launcher3.widget.LauncherAppWidgetHostView;
import com.android.launcher3.widget.PendingAppWidgetHostView;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.pageindicators.PageIndicatorDots;
import com.android.launcher3.util.LauncherBindableItemsContainer.ItemOperator;
import com.android.launcher3.util.Thunk;
import com.android.launcher3.util.ViewCache;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.views.ClipPathView;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

public class FolderPagedView extends PagedView<PageIndicatorDots> implements ClipPathView {

    private static final String TAG = "FolderPagedView";

    private static final int REORDER_ANIMATION_DURATION = 230;
    private static final int START_VIEW_REORDER_DELAY = 30;
    private static final float VIEW_REORDER_DELAY_FACTOR = 0.9f;

    /**
     * Fraction of the width to scroll when showing the next page hint.
     */
    private static final float SCROLL_HINT_FRACTION = 0.07f;

    private static final int[] sTmpArray = new int[2];

    public final boolean mIsRtl;

    private final ViewGroupFocusHelper mFocusIndicatorHelper;

    @Thunk final ArrayMap<View, Runnable> mPendingAnimations = new ArrayMap<>();

    private final FolderGridOrganizer mOrganizer;
    private FolderWidgetGridOrganizer.Layout mWidgetLayout;
    private final ViewCache mViewCache;

    private int mAllocatedContentSize;
    @ViewDebug.ExportedProperty(category = "launcher")
    private int mGridCountX;
    @ViewDebug.ExportedProperty(category = "launcher")
    private int mGridCountY;

    private Folder mFolder;

    private PathWrapper mClipPath;

    // If the views are attached to the folder or not. A folder should be bound when its
    // animating or is open.
    private boolean mViewsBound = false;

    private boolean mCanAnnouncePageDescription;
    private boolean mDisallowPagedViewInterceptForIconSwipe; // Lawnchair: Icon swipe gesture feature

    public FolderPagedView(Context context, AttributeSet attrs) {
        this(
                context,
                attrs,
                createFolderGridOrganizer(ActivityContext.lookupContext(context).getDeviceProfile())
        );
    }

    public FolderPagedView(
            Context context,
            AttributeSet attrs,
            FolderGridOrganizer folderGridOrganizer
    ) {
        super(context, attrs);
        ActivityContext activityContext = ActivityContext.lookupContext(context);
        mOrganizer = folderGridOrganizer;

        mIsRtl = Utilities.isRtl(getResources());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);

        mFocusIndicatorHelper = new ViewGroupFocusHelper(this);
        mViewCache = activityContext.getViewCache();
    }

    public void setFolder(Folder folder) {
        mFolder = folder;
        mPageIndicator = folder.findViewById(R.id.folder_page_indicator);
        initParentViews(folder);
    }

    /**
     * Sets up the grid size such that {@param count} items can fit in the grid.
     */
    private void setupContentDimensions(int count) {
        mAllocatedContentSize = count;
        mOrganizer.setContentSize(count);
        mGridCountX = mOrganizer.getCountX();
        mGridCountY = mOrganizer.getCountY();

        // Update grid size
        for (int i = getPageCount() - 1; i >= 0; i--) {
            getPageAt(i).setGridSize(mGridCountX, mGridCountY);
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (mClipPath != null) {
            int count = canvas.save();
            canvas.clipPath(mClipPath.getPath());
            mFocusIndicatorHelper.draw(canvas);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(count);
        } else {
            mFocusIndicatorHelper.draw(canvas);
            super.dispatchDraw(canvas);
        }
    }

    // Lawnchair: Icon swipe gesture feature
    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (shouldSkipPagedViewInterceptionForIconSwipe(ev)) {
            return false;
        }
        return super.onInterceptTouchEvent(ev);
    }

    // Lawnchair: Icon swipe gesture feature
    private boolean shouldSkipPagedViewInterceptionForIconSwipe(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDisallowPagedViewInterceptForIconSwipe = isTouchOnIconWithHorizontalSwipeGesture(
                        ev.getX(), ev.getY());
                if (mDisallowPagedViewInterceptForIconSwipe) {
                    resetTouchState();
                    return true;
                }
                return false;

            case MotionEvent.ACTION_MOVE:
                return mDisallowPagedViewInterceptForIconSwipe;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean shouldSkip = mDisallowPagedViewInterceptForIconSwipe;
                mDisallowPagedViewInterceptForIconSwipe = false;
                if (shouldSkip) {
                    resetTouchState();
                }
                return shouldSkip;

            default:
                return false;
        }
    }

    // Lawnchair: Icon swipe gesture feature
    private boolean isTouchOnIconWithHorizontalSwipeGesture(float x, float y) {
        BubbleTextView touchedIcon = findIconAtPosition(x, y);
        return touchedIcon != null && touchedIcon.hasConfiguredHorizontalIconSwipeGesture();
    }

    /** Lawnchair: Find icon at specific position */
    private BubbleTextView findIconAtPosition(float x, float y) {
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View page = getChildAt(i);
            if (!(page instanceof CellLayout cellLayout)) {
                continue;
            }
            float localX = x - page.getLeft();
            float localY = y - page.getTop();
            if (!Utilities.pointInView(cellLayout, localX, localY, 0)) {
                continue;
            }
            BubbleTextView foundView = findIconInCellLayout(cellLayout, localX, localY);
            if (foundView != null) {
                return foundView;
            }
        }
        return null;
    }

    /** Lawnchair: Find icon in cell layout */
    private BubbleTextView findIconInCellLayout(CellLayout cellLayout, float x, float y) {
        ShortcutAndWidgetContainer container = cellLayout.getShortcutsAndWidgets();
        float containerX = x - container.getLeft();
        float containerY = y - container.getTop();
        for (int i = container.getChildCount() - 1; i >= 0; i--) {
            View child = container.getChildAt(i);
            if (!(child instanceof BubbleTextView bubbleTextView)
                    || child.getVisibility() != View.VISIBLE) {
                continue;
            }
            if (Utilities.pointInView(child,
                    containerX - child.getLeft(),
                    containerY - child.getTop(),
                    0)) {
                return bubbleTextView;
            }
        }
        return null;
    }

    /**
     * Binds items to the layout.
     */
    public void bindItems(List<ItemInfo> items) {
        if (mViewsBound) {
            unbindItems();
        }
        arrangeChildren(items.stream().map(this::createNewView).collect(Collectors.toList()));
        mViewsBound = true;
    }

    void setCanAnnouncePageDescriptionForFolder(boolean canAnnounce) {
        mCanAnnouncePageDescription = canAnnounce;
    }

    private boolean canAnnouncePageDescriptionForFolder() {
        return mCanAnnouncePageDescription;
    }

    @Override
    protected boolean canAnnouncePageDescription() {
        return super.canAnnouncePageDescription() && canAnnouncePageDescriptionForFolder();
    }

    /**
     * Removes all the icons from the folder
     */
    public void unbindItems() {
        for (int i = getChildCount() - 1; i >= 0; i--) {
            CellLayout page = (CellLayout) getChildAt(i);
            ShortcutAndWidgetContainer container = page.getShortcutsAndWidgets();
            for (int j = container.getChildCount() - 1; j >= 0; j--) {
                View iconView = container.getChildAt(j);
                iconView.setVisibility(View.VISIBLE);
                if (iconView instanceof BubbleTextView) {
                    mViewCache.recycleView(R.layout.folder_application, iconView);
                }
            }
            page.removeAllViews();
            mViewCache.recycleView(R.layout.folder_page, page);
        }
        removeAllViews();
        mViewsBound = false;
    }

    /**
     * Returns true if the icons are bound to the folder
     */
    public boolean areViewsBound() {
        return mViewsBound;
    }

    /**
     * Creates and adds an icon corresponding to the provided rank
     * @return the created icon
     */
    public View createAndAddViewForRank(ItemInfo item, int rank) {
        View icon = createNewView(item);
        if (!mViewsBound) {
            return icon;
        }
        ArrayList<View> views = new ArrayList<>(mFolder.getIconsInReadingOrder());
        // The rank was resolved when the drag started and can get out of sync with the bound
        // views when the folder contents change mid-drag, crashing on drop. Clamp it and
        // append at the end when out of range, like Folder#onDropCompleted does.
        rank = Utilities.boundToRange(rank, 0, views.size());
        views.add(rank, icon);
        arrangeChildren(views);
        return icon;
    }

    /** Replaces a pending host view without changing the Folder's rank order. */
    public void replaceWidgetView(
            LauncherAppWidgetHostView replacement, LauncherAppWidgetInfo item) {
        if (!mViewsBound) {
            return;
        }
        ArrayList<View> views = new ArrayList<>(mFolder.getIconsInReadingOrder());
        for (int rank = 0; rank < views.size(); rank++) {
            View oldView = views.get(rank);
            ItemInfo oldItem = (ItemInfo) oldView.getTag();
            if (oldItem instanceof LauncherAppWidgetInfo oldWidget
                    && oldWidget.appWidgetId == item.appWidgetId) {
                if (oldView.getParent() instanceof ViewGroup parent) {
                    parent.removeView(oldView);
                }
                replacement.setTag(item);
                replacement.setOnLongClickListener(mFolder);
                replacement.setOnFocusChangeListener(mFocusIndicatorHelper);
                replacement.setLayoutParams(new CellLayoutLayoutParams(
                        0, 0, item.spanX, item.spanY));
                views.set(rank, replacement);
                arrangeChildren(views);
                return;
            }
        }
    }

    /** Adds the already prepared host view for a newly configured Folder widget. */
    public void addConfiguredWidgetView(View widgetView, LauncherAppWidgetInfo item, int rank) {
        widgetView.setOnLongClickListener(mFolder);
        widgetView.setOnFocusChangeListener(mFocusIndicatorHelper);
        widgetView.setLayoutParams(new CellLayoutLayoutParams(
                0, 0, item.spanX, item.spanY));
        if (!mViewsBound) {
            return;
        }
        ArrayList<View> views = new ArrayList<>(mFolder.getIconsInReadingOrder());
        rank = Utilities.boundToRange(rank, 0, views.size());
        views.add(rank, widgetView);
        arrangeChildren(views);
    }

    /**
     * Adds the {@param view} to the layout based on {@param rank} and updated the position
     * related attributes. It assumes that {@param item} is already attached to the view.
     */
    public void addViewForRank(View view, ItemInfo item, int rank) {
        if (mWidgetLayout != null || item instanceof LauncherAppWidgetInfo) {
            ArrayList<View> views = new ArrayList<>(mFolder.getIconsInReadingOrder());
            if (!views.contains(view)) {
                views.add(Utilities.boundToRange(rank, 0, views.size()), view);
            }
            arrangeChildren(views);
            return;
        }
        int pageNo = rank / mOrganizer.getMaxItemsPerPage();
        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) view.getLayoutParams();
        lp.setCellXY(mOrganizer.getPosForRank(rank));
        getPageAt(pageNo).addViewToCellLayout(view, -1, item.getViewId(), lp, true);
    }

    @SuppressLint("InflateParams")
    public View createNewView(ItemInfo item) {
        if (item == null) {
            return null;
        }

        if (item instanceof LauncherAppWidgetInfo widgetInfo) {
            if (mFolder.isInAppDrawer()) {
                return null;
            }
            View widget = Launcher.getLauncher(getContext()).getItemInflater()
                    .inflateItem(item, this, mFolder.getInfo().id);
            if (widget == null) {
                return null;
            }
            widget.setOnLongClickListener(mFolder);
            widget.setOnFocusChangeListener(mFocusIndicatorHelper);
            widget.setLayoutParams(new CellLayoutLayoutParams(
                    0, 0, widgetInfo.spanX, widgetInfo.spanY));
            return widget;
        }

        final View icon;
        if (item instanceof FolderInfo nested && !mFolder.isInAppDrawer()) {
            // Lunch Heir: a nested folder shows as a folder icon that opens its own folder.
            icon = FolderIcon.inflateFolderAndIcon(
                    R.layout.folder_icon, ActivityContext.lookupContext(getContext()), null, nested);
            icon.setTag(nested);
        } else if (item instanceof AppPairInfo api) {
            // TODO (b/332607759): Make view cache work with app pair icons
            icon = AppPairIcon.inflateIcon(R.layout.folder_app_pair, ActivityContext.lookupContext(
                    getContext()), null , api, BubbleTextView.DISPLAY_FOLDER);
        } else {
            if (mFolder.isInAppDrawer()) {
                icon = mViewCache.getView(R.layout.all_apps_folder_application, getContext(), null);
                if (item instanceof AppInfo appInfo) {
                    ((BubbleTextView) icon).applyFromApplicationInfo(appInfo);
                } else {
                    ((BubbleTextView) icon).applyFromItemInfoWithIcon((ItemInfoWithIcon) item);
                }
            } else {
                icon = mViewCache.getView(R.layout.folder_application, getContext(), null);
                // LC-Note: Allow creation of item from workspace and from other places
                if (item instanceof WorkspaceItemInfo workspaceItemInfo) {
                    ((BubbleTextView) icon).applyFromWorkspaceItem(workspaceItemInfo);
                } else if (item instanceof AppInfo appInfo) {
                    ((BubbleTextView) icon).applyFromApplicationInfo(appInfo);
                } else {
                    ((BubbleTextView) icon).applyFromItemInfoWithIcon((ItemInfoWithIcon) item);
                }
            }
        }

        icon.setOnClickListener(mFolder.mActivityContext.getItemOnClickListener());
        icon.setOnLongClickListener(mFolder);
        icon.setOnFocusChangeListener(mFocusIndicatorHelper);

        CellLayoutLayoutParams lp = (CellLayoutLayoutParams) icon.getLayoutParams();
        Point pos = mOrganizer.getPosForRank(item.rank);
        if (lp == null) {
            icon.setLayoutParams(new CellLayoutLayoutParams(pos.x, pos.y, 1, 1));
        } else {
            lp.setCellXY(pos);
            lp.cellHSpan = lp.cellVSpan = 1;
        }

        return icon;
    }

    @Nullable
    @Override
    public CellLayout getPageAt(int index) {
        return (CellLayout) getChildAt(index);
    }

    @Nullable
    public CellLayout getCurrentCellLayout() {
        return getPageAt(getNextPage());
    }

    private CellLayout createAndAddNewPage() {
        DeviceProfile grid = mFolder.mActivityContext.getDeviceProfile();
        CellLayout page = mViewCache.getView(R.layout.folder_page, getContext(), this);
        // Lawnchair: Find the correct folder size depending on which parent owned them
        if (mFolder.isInAppDrawer()) {
            page.setCellDimensions(grid.getAllAppsProfile().getCellWidthPx(), grid.getAllAppsProfile().getCellHeightPx());
        } else {
            page.setCellDimensions(grid.folderCellWidthPx, grid.folderCellHeightPx);
        }
        page.getShortcutsAndWidgets().setMotionEventSplittingEnabled(false);
        page.setInvertIfRtl(true);
        page.setGridSize(mGridCountX, mGridCountY);

        addView(page, -1, generateDefaultLayoutParams());
        return page;
    }

    @Override
    protected int getChildGap(int fromIndex, int toIndex) {
        return getPaddingLeft() + getPaddingRight();
    }

    public void setFixedSize(int width, int height) {
        width -= (getPaddingLeft() + getPaddingRight());
        height -= (getPaddingTop() + getPaddingBottom());
        for (int i = getChildCount() - 1; i >= 0; i --) {
            ((CellLayout) getChildAt(i)).setFixedSize(width, height);
        }
    }

    public void removeItem(View v) {
        for (int i = getChildCount() - 1; i >= 0; i --) {
            getPageAt(i).removeView(v);
        }
    }

    @Override
    protected void onScrollChanged(int l, int t, int oldl, int oldt) {
        super.onScrollChanged(l, t, oldl, oldt);
        if (mMaxScroll > 0) mPageIndicator.setScroll(l, mMaxScroll);
    }

    /**
     * Updates position and rank of all the children in the view.
     * It essentially removes all views from all the pages and then adds them again in appropriate
     * page.
     *
     * @param list the ordered list of children.
     */
    @SuppressLint("RtlHardcoded")
    public void arrangeChildren(List<View> list) {
        ArrayList<CellLayout> pages = new ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) {
            CellLayout page = (CellLayout) getChildAt(i);
            page.removeAllViews();
            pages.add(page);
        }
        mOrganizer.setFolderInfo(mFolder.getInfo());

        boolean containsWidgets = list.stream()
                .anyMatch(view -> ((ItemInfo) view.getTag()) instanceof LauncherAppWidgetInfo);
        if (containsWidgets) {
            arrangeChildrenWithWidgets(list, pages);
        } else {
            mWidgetLayout = null;
            setupContentDimensions(list.size());
            Iterator<CellLayout> pageItr = pages.iterator();
            CellLayout currentPage = null;
            int position = 0;
            int rank = 0;
            for (View view : list) {
                if (currentPage == null || position >= mOrganizer.getMaxItemsPerPage()) {
                    currentPage = pageItr.hasNext() ? pageItr.next() : createAndAddNewPage();
                    position = 0;
                }
                CellLayoutLayoutParams lp = (CellLayoutLayoutParams) view.getLayoutParams();
                ItemInfo info = (ItemInfo) view.getTag();
                lp.setCellXY(mOrganizer.getPosForRank(rank));
                lp.cellHSpan = lp.cellVSpan = 1;
                currentPage.addViewToCellLayout(view, -1, info.getViewId(), lp, true);
                if (mOrganizer.isItemInPreview(rank) && view instanceof BubbleTextView) {
                    ((BubbleTextView) view).verifyHighRes();
                }
                rank++;
                position++;
            }
            boolean removedPages = false;
            while (pageItr.hasNext()) {
                removeView(pageItr.next());
                removedPages = true;
            }
            if (removedPages) {
                setCurrentPage(0);
            }
        }

        setEnableOverscroll(getPageCount() > 1);
        mPageIndicator.setVisibility(getPageCount() > 1 ? View.VISIBLE : View.GONE);
        if (enableLauncherVisualRefresh()) {
            mFolder.onIndicatorVisibilityChanged();
        }
        int horizontalGravity = getPageCount() > 1
                ? (mIsRtl ? Gravity.RIGHT : Gravity.LEFT) : Gravity.CENTER_HORIZONTAL;
        mFolder.getFolderName().setGravity(horizontalGravity | Gravity.CENTER_VERTICAL);
    }

    private void arrangeChildrenWithWidgets(List<View> list, List<CellLayout> existingPages) {
        ArrayList<ItemInfo> items = new ArrayList<>(list.size());
        for (View view : list) {
            items.add((ItemInfo) view.getTag());
        }
        FolderWidgetGridOrganizer.Layout layout = new FolderWidgetGridOrganizer(
                mOrganizer.getMaxCountX(), mOrganizer.getMaxCountY()).arrange(items);
        arrangeChildrenWithLayout(list, layout, false);
    }

    private void arrangeChildrenWithLayout(
            List<View> list, FolderWidgetGridOrganizer.Layout layout, boolean preview) {
        for (int i = 0; i < getChildCount(); i++) {
            getPageAt(i).removeAllViews();
            getPageAt(i).setGridSize(mOrganizer.getMaxCountX(), mOrganizer.getMaxCountY());
        }
        mWidgetLayout = layout;
        mAllocatedContentSize = list.size();
        mGridCountX = mOrganizer.getMaxCountX();
        mGridCountY = mOrganizer.getMaxCountY();

        while (getChildCount() < layout.getPageCount()) {
            createAndAddNewPage();
        }
        boolean removedPages = false;
        while (getChildCount() > layout.getPageCount()) {
            removeViewAt(getChildCount() - 1);
            removedPages = true;
        }
        if (removedPages) {
            setCurrentPage(0);
        }

        for (int rank = 0; rank < list.size(); rank++) {
            FolderWidgetGridOrganizer.Placement placement = layout.getPlacement(rank);
            View view = list.get(rank);
            ItemInfo info = (ItemInfo) view.getTag();
            CellLayoutLayoutParams lp = (CellLayoutLayoutParams) view.getLayoutParams();
            int cellX = mIsRtl
                    ? mGridCountX - placement.cellX - placement.spanX : placement.cellX;
            lp.setCellX(cellX);
            lp.setCellY(placement.cellY);
            lp.setTmpCellX(cellX);
            lp.setTmpCellY(placement.cellY);
            lp.cellHSpan = placement.spanX;
            lp.cellVSpan = placement.spanY;
            lp.useTmpCoords = preview;
            getPageAt(placement.page).addViewToCellLayout(
                    view, -1, info.getViewId(), lp, true);
            if (mOrganizer.isItemInPreview(rank) && view instanceof BubbleTextView) {
                ((BubbleTextView) view).verifyHighRes();
            }
        }
        requestLayout();
    }

    public void showResizeFrameForWidget(LauncherAppWidgetInfo item) {
        View view = mFolder.getViewForInfo(item);
        if (view instanceof LauncherAppWidgetHostView widgetView
                && !(widgetView instanceof PendingAppWidgetHostView)) {
            AppWidgetResizeFrame.showForWidget(widgetView, this);
        }
    }

    public int getWidgetGridColumnCount() {
        return mOrganizer.getMaxCountX();
    }

    public int getWidgetGridRowCount() {
        return mOrganizer.getMaxCountY();
    }

    public int getWidgetCellWidth(View widgetView) {
        return getCellLayoutForWidget(widgetView).getCellWidth();
    }

    public int getWidgetCellHeight(View widgetView) {
        return getCellLayoutForWidget(widgetView).getCellHeight();
    }

    private CellLayout getCellLayoutForWidget(View widgetView) {
        return (CellLayout) ((View) widgetView.getParent().getParent());
    }

    /** Validates a resize preview against rank-ordered Folder packing and commits only the span. */
    public boolean applyWidgetResize(
            LauncherAppWidgetInfo widget, int cellX, int cellY,
            int spanX, int spanY, boolean commit) {
        if (!mViewsBound) {
            return false;
        }
        ArrayList<View> views = new ArrayList<>(mFolder.getIconsInReadingOrder());
        int widgetRank = -1;
        ArrayList<ItemInfo> items = new ArrayList<>(views.size());
        for (int rank = 0; rank < views.size(); rank++) {
            ItemInfo item = (ItemInfo) views.get(rank).getTag();
            items.add(item);
            if (item == widget || (item instanceof LauncherAppWidgetInfo current
                    && current.appWidgetId == widget.appWidgetId)) {
                widgetRank = rank;
            }
        }
        if (widgetRank < 0) {
            return false;
        }

        FolderWidgetGridOrganizer.Layout layout = new FolderWidgetGridOrganizer(
                mOrganizer.getMaxCountX(), mOrganizer.getMaxCountY())
                .arrange(items, widget, spanX, spanY);
        FolderWidgetGridOrganizer.Placement placement = layout.getPlacement(widgetRank);
        int expectedCellX = mIsRtl
                ? mGridCountX - placement.cellX - placement.spanX : placement.cellX;
        if (expectedCellX != cellX || placement.cellY != cellY) {
            return false;
        }

        if (commit) {
            widget.spanX = spanX;
            widget.spanY = spanY;
            Launcher.getLauncher(getContext()).getModelWriter().updateItemInDatabase(widget);
        }
        arrangeChildrenWithLayout(views, layout, !commit);
        return true;
    }

    public int getDesiredWidth() {
        return getPageCount() > 0 ?
                (getPageAt(0).getDesiredWidth() + getPaddingLeft() + getPaddingRight()) : 0;
    }

    public int getDesiredHeight()  {
        if (getPageCount() <= 0) {
            return 0;
        }
        int maxPageHeight = 0;
        for (int i = 0; i < getPageCount(); i++) {
            maxPageHeight = Math.max(maxPageHeight, getPageAt(i).getDesiredHeightForOccupiedRows());
        }
        return maxPageHeight + getPaddingTop() + getPaddingBottom();
    }

    /**
     * @return the rank of the cell nearest to the provided pixel position.
     */
    public int findNearestArea(int pixelX, int pixelY) {
        int pageIndex = getNextPage();
        CellLayout page = getPageAt(pageIndex);
        page.findNearestAreaIgnoreOccupied(pixelX, pixelY, 1, 1, sTmpArray);
        if (mFolder.isLayoutRtl()) {
            sTmpArray[0] = page.getCountX() - sTmpArray[0] - 1;
        }
        if (mWidgetLayout != null) {
            int rank = mWidgetLayout.getRankAt(pageIndex, sTmpArray[0], sTmpArray[1]);
            return rank >= 0 ? rank
                    : mWidgetLayout.getNearestRank(pageIndex, sTmpArray[0], sTmpArray[1]);
        }
        return Math.min(mAllocatedContentSize - 1,
                pageIndex * mOrganizer.getMaxItemsPerPage()
                        + sTmpArray[1] * mGridCountX + sTmpArray[0]);
    }

    public View getFirstItem() {
        return getViewInCurrentPage(c -> 0);
    }

    public View getLastItem() {
        return getViewInCurrentPage(c -> c.getChildCount() - 1);
    }

    private View getViewInCurrentPage(ToIntFunction<ShortcutAndWidgetContainer> rankProvider) {
        if (getChildCount() < 1 || getCurrentCellLayout() == null) {
            return null;
        }
        ShortcutAndWidgetContainer container = getCurrentCellLayout().getShortcutsAndWidgets();
        if (mWidgetLayout != null) {
            ArrayList<View> items = mFolder.getIconsInReadingOrder();
            boolean first = rankProvider.applyAsInt(container) == 0;
            for (int i = first ? 0 : items.size() - 1;
                    first ? i < items.size() : i >= 0; i += first ? 1 : -1) {
                if (mWidgetLayout.getPageForRank(i) == getNextPage()) {
                    return items.get(i);
                }
            }
            return null;
        }
        int rank = rankProvider.applyAsInt(container);
        return mGridCountX > 0
                ? container.getChildAt(rank % mGridCountX, rank / mGridCountX)
                : container.getChildAt(rank);
    }

    /**
     * Iterates over all its items in a reading order.
     * @return the view for which the operator returned true.
     */
    public View iterateOverItems(ItemOperator op) {
        for (int pageIndex = 0; pageIndex < getChildCount(); pageIndex++) {
            CellLayout page = getPageAt(pageIndex);
            if (mWidgetLayout != null) {
                ShortcutAndWidgetContainer container = page.getShortcutsAndWidgets();
                for (int i = 0; i < container.getChildCount(); i++) {
                    View view = container.getChildAt(i);
                    if (op.evaluate((ItemInfo) view.getTag(), view)) {
                        return view;
                    }
                }
            } else {
                for (int y = 0; y < page.getCountY(); y++) {
                    for (int x = 0; x < page.getCountX(); x++) {
                        View view = page.getChildAt(x, y);
                        if (view != null && op.evaluate((ItemInfo) view.getTag(), view)) {
                            return view;
                        }
                    }
                }
            }
        }
        return null;
    }

    public String getAccessibilityDescription() {
        return getContext().getString(R.string.folder_opened, mGridCountX, mGridCountY);
    }

    /**
     * Sets the focus on the first visible child.
     */
    public void setFocusOnFirstChild() {
        CellLayout currentCellLayout = getCurrentCellLayout();
        if (currentCellLayout == null) {
            return;
        }
        View firstChild = currentCellLayout.getChildAt(0, 0);
        if (firstChild == null) {
            return;
        }
        firstChild.requestFocus();
    }

    @Override
    protected void notifyPageSwitchListener(int prevPage) {
        super.notifyPageSwitchListener(prevPage);
        if (mFolder != null) {
            mFolder.updateTextViewFocus();
            mFolder.updateArrowAlphas();
        }
    }

    /**
     * Scrolls the current view by a fraction
     */
    public void showScrollHint(int direction) {
        float fraction = (direction == Folder.SCROLL_LEFT) ^ mIsRtl
                ? -SCROLL_HINT_FRACTION : SCROLL_HINT_FRACTION;
        int hint = (int) (fraction * getWidth());
        int scroll = getScrollForPage(getNextPage()) + hint;
        int delta = scroll - getScrollX();
        if (delta != 0) {
            mScroller.startScroll(getScrollX(), 0, delta, 0, Folder.SCROLL_HINT_DURATION);
            invalidate();
        }
    }

    public void clearScrollHint() {
        if (getScrollX() != getScrollForPage(getNextPage())) {
            snapToPage(getNextPage());
        }
    }

    /**
     * Finish animation all the views which are animating across pages
     */
    public void completePendingPageChanges() {
        if (!mPendingAnimations.isEmpty()) {
            ArrayMap<View, Runnable> pendingViews = new ArrayMap<>(mPendingAnimations);
            for (Map.Entry<View, Runnable> e : pendingViews.entrySet()) {
                e.getKey().animate().cancel();
                e.getValue().run();
            }
        }
    }

    public boolean rankOnCurrentPage(int rank) {
        if (mWidgetLayout != null) {
            if (rank < 0 || rank >= mAllocatedContentSize) {
                return getNextPage() == getPageCount() - 1;
            }
            return mWidgetLayout.getPageForRank(rank) == getNextPage();
        }
        return rank / mOrganizer.getMaxItemsPerPage() == getNextPage();
    }

    public List<View> getItemsOnPage(int page) {
        ArrayList<View> items = new ArrayList<>(mFolder.getIconsInReadingOrder());
        int start = mWidgetLayout != null
                ? mWidgetLayout.getPageStartRank(page)
                : page * mOrganizer.getMaxItemsPerPage();
        int count = mWidgetLayout != null
                ? mWidgetLayout.getPageItemCount(page)
                : Math.min(mOrganizer.getMaxItemsPerPage(), items.size() - start);
        int end = Math.min(start + count, items.size());
        return new ArrayList<>(items.subList(Math.min(start, end), end));
    }

    @Override
    protected void onPageBeginTransition() {
        super.onPageBeginTransition();
        // Ensure that adjacent pages have high resolution icons
        verifyVisibleHighResIcons(getCurrentPage() - 1);
        verifyVisibleHighResIcons(getCurrentPage() + 1);
    }

    int getTotalChildCount() {
        AtomicInteger count = new AtomicInteger();
        iterateOverItems((i, v) -> {
            count.getAndIncrement();
            return false;
        });

        return count.get();
    }

    /**
     * Ensures that all the icons on the given page are of high-res
     */
    public void verifyVisibleHighResIcons(int pageNo) {
        CellLayout page = getPageAt(pageNo);
        if (page != null) {
            ShortcutAndWidgetContainer parent = page.getShortcutsAndWidgets();
            for (int i = parent.getChildCount() - 1; i >= 0; i--) {
                View iconView = parent.getChildAt(i);
                if (iconView instanceof BubbleTextView btv) {
                    btv.verifyHighRes();
                } else if (iconView instanceof AppPairIcon api) {
                    api.verifyHighRes();
                }
            }
        }
    }

    public int getAllocatedContentSize() {
        return mAllocatedContentSize;
    }

    /**
     * Reorders the items such that the {@param empty} spot moves to {@param target}
     */
    public void realTimeReorder(int empty, int target) {
        if (!mViewsBound || mWidgetLayout != null) {
            return;
        }
        completePendingPageChanges();
        int delay = 0;
        float delayAmount = START_VIEW_REORDER_DELAY;

        // Animation only happens on the current page.
        int pageToAnimate = getNextPage();
        int maxItemsPerPage = mOrganizer.getMaxItemsPerPage();

        int pageT = target / maxItemsPerPage;
        int pagePosT = target % maxItemsPerPage;

        if (pageT != pageToAnimate) {
            Log.e(TAG, "Cannot animate when the target cell is invisible");
        }
        int pagePosE = empty % maxItemsPerPage;
        int pageE = empty / maxItemsPerPage;

        int startPos, endPos;
        int moveStart, moveEnd;
        int direction;

        if (target == empty) {
            // No animation
            return;
        } else if (target > empty) {
            // Items will move backwards to make room for the empty cell.
            direction = 1;

            // If empty cell is in a different page, move them instantly.
            if (pageE < pageToAnimate) {
                moveStart = empty;
                // Instantly move the first item in the current page.
                moveEnd = pageToAnimate * maxItemsPerPage;
                // Animate the 2nd item in the current page, as the first item was already moved to
                // the last page.
                startPos = 0;
            } else {
                moveStart = moveEnd = -1;
                startPos = pagePosE;
            }

            endPos = pagePosT;
        } else {
            // The items will move forward.
            direction = -1;

            if (pageE > pageToAnimate) {
                // Move the items immediately.
                moveStart = empty;
                // Instantly move the last item in the current page.
                moveEnd = (pageToAnimate + 1) * maxItemsPerPage - 1;

                // Animations start with the second last item in the page
                startPos = maxItemsPerPage - 1;
            } else {
                moveStart = moveEnd = -1;
                startPos = pagePosE;
            }

            endPos = pagePosT;
        }

        // Instant moving views.
        while (moveStart != moveEnd) {
            int rankToMove = moveStart + direction;
            int p = rankToMove / maxItemsPerPage;
            int pagePos = rankToMove % maxItemsPerPage;
            int x = pagePos % mGridCountX;
            int y = pagePos / mGridCountX;

            final CellLayout page = getPageAt(p);
            final View v = page.getChildAt(x, y);
            if (v != null) {
                if (pageToAnimate != p) {
                    page.removeView(v);
                    addViewForRank(v, (ItemInfo) v.getTag(), moveStart);
                } else {
                    // Do a fake animation before removing it.
                    final int newRank = moveStart;
                    final float oldTranslateX = v.getTranslationX();

                    Runnable endAction = new Runnable() {

                        @Override
                        public void run() {
                            mPendingAnimations.remove(v);
                            v.setTranslationX(oldTranslateX);
                            ((CellLayout) v.getParent().getParent()).removeView(v);
                            addViewForRank(v, (ItemInfo) v.getTag(), newRank);
                        }
                    };
                    v.animate()
                        .translationXBy((direction > 0 ^ mIsRtl) ? -v.getWidth() : v.getWidth())
                        .setDuration(REORDER_ANIMATION_DURATION)
                        .setStartDelay(0)
                        .withEndAction(endAction);
                    mPendingAnimations.put(v, endAction);
                }
            }
            moveStart = rankToMove;
        }

        if ((endPos - startPos) * direction <= 0) {
            // No animation
            return;
        }

        CellLayout page = getPageAt(pageToAnimate);
        for (int i = startPos; i != endPos; i += direction) {
            int nextPos = i + direction;
            View v = page.getChildAt(nextPos % mGridCountX, nextPos / mGridCountX);
            if (page.animateChildToPosition(v, i % mGridCountX, i / mGridCountX,
                    REORDER_ANIMATION_DURATION, delay, true, true)) {
                delay += delayAmount;
                delayAmount *= VIEW_REORDER_DELAY_FACTOR;
            }
        }
    }

    @Override
    protected boolean canScroll(float absVScroll, float absHScroll) {
        return AbstractFloatingView.getTopOpenViewWithType(mFolder.mActivityContext,
                TYPE_ALL & ~TYPE_FOLDER) == null;
    }

    public int itemsPerPage() {
        return mOrganizer.getMaxItemsPerPage();
    }

    @Override
    public void setClipPath(PathWrapper clipPath) {
        mClipPath = clipPath;
        invalidate();
    }
}
