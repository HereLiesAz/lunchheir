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
import android.view.ViewDebug;

import androidx.annotation.Nullable;

import com.android.launcher3.AbstractFloatingView;
import com.android.launcher3.BubbleTextView;
import com.android.launcher3.CellLayout;
import com.android.launcher3.DeviceProfile;
import com.android.launcher3.Launcher;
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
import com.android.launcher3.model.data.CollectionInfo;
import com.android.launcher3.model.data.FolderInfo;
import com.android.launcher3.model.data.ItemInfo;
import com.android.launcher3.model.data.LauncherAppWidgetInfo;
import com.android.launcher3.model.data.ItemInfoWithIcon;
import com.android.launcher3.model.data.WorkspaceItemInfo;
import com.android.launcher3.pageindicators.PageIndicatorDots;
import com.android.launcher3.util.LauncherBindableItemsContainer.ItemOperator;
import com.android.launcher3.util.Thunk;
import com.android.launcher3.util.ViewCache;
import com.android.launcher3.views.ActivityContext;
import com.android.launcher3.views.ClipPathView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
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

    private FolderGridOrganizer mOrganizer;
    private final ViewCache mViewCache;

    private int mAllocatedContentSize;
    @ViewDebug.ExportedProperty(category = "launcher")
    private int mGridCountX;
    @ViewDebug.ExportedProperty(category = "launcher")
    private int mGridCountY;

    /**
     * What these pages show: an open Folder, or (Lunch Heir) an Area on the workspace.
     */
    public interface Host {
        CollectionInfo getInfo();

        boolean isLayoutRtl();

        /** The bound item views, in rank order. */
        ArrayList<View> getIconsInReadingOrder();

        ActivityContext getActivityContext();

        /** Sizes a newly added page. */
        void sizePage(CellLayout page);

        /** Saves the items after a widget among them was resized. */
        void persistResizedItems();

        /** Whether touches on the pages are for paging, rather than for what is around them. */
        default boolean consumesTouch() {
            return true;
        }

        default void onPagesChanged(int pageCount) {}

        default void onPageSwitched() {}
    }

    private Host mHost;
    /** Null for an Area. */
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
        setHost(folder, folder);
    }

    /** {@code indicatorParent} holds the page indicator. */
    public void setHost(Host host, View indicatorParent) {
        mHost = host;
        mPageIndicator = indicatorParent.findViewById(R.id.folder_page_indicator);
        initParentViews(indicatorParent);
    }

    /** Changes the page grid. Takes effect at the next {@link #arrangeChildren}. */
    public void setOrganizer(FolderGridOrganizer organizer) {
        mOrganizer = organizer;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        return (mHost == null || mHost.consumesTouch()) && super.onTouchEvent(ev);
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
        if (mHost != null && !mHost.consumesTouch()) {
            return false;
        }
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
        return createAndAddViewForRank(createNewView(item), item, rank);
    }

    public View createAndAddViewForRank(View icon, ItemInfo item, int rank) {
        if (!mViewsBound) {
            return icon;
        }
        ArrayList<View> views = new ArrayList<>(mHost.getIconsInReadingOrder());
        // A dragged child may still be present in the current page hierarchy.
        views.remove(icon);
        // The rank was resolved when the drag started and can get out of sync with the bound
        // views when the folder contents change mid-drag, crashing on drop. Clamp it and
        // append at the end when out of range, like Folder#onDropCompleted does.
        rank = Utilities.boundToRange(rank, 0, views.size());
        views.add(rank, icon);
        arrangeChildren(views);
        return icon;
    }

    /**
     * Adds the {@param view} to the layout based on {@param rank} and updated the position
     * related attributes. It assumes that {@param item} is already attached to the view.
     */
    public void addViewForRank(View view, ItemInfo item, int rank) {
        if (item instanceof LauncherAppWidgetInfo) {
            createAndAddViewForRank(view, item, rank);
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

        if (item instanceof LauncherAppWidgetInfo) {
            Launcher launcher = mFolder.mLauncherDelegate.getLauncher();
            if (launcher == null) {
                return null;
            }
            View widget = launcher.getItemInflater().inflateItem(item);
            if (widget == null) {
                return null;
            }
            widget.setTag(item);
            Point widgetPos = mOrganizer.getPosForRank(item.rank);
            int spanX = Math.max(1, item.spanX);
            int spanY = Math.max(1, item.spanY);
            CellLayoutLayoutParams widgetLp =
                    (CellLayoutLayoutParams) widget.getLayoutParams();
            if (widgetLp == null) {
                widget.setLayoutParams(new CellLayoutLayoutParams(
                        widgetPos.x, widgetPos.y, spanX, spanY));
            } else {
                widgetLp.setCellXY(widgetPos);
                widgetLp.cellHSpan = spanX;
                widgetLp.cellVSpan = spanY;
            }
            widget.setOnLongClickListener(mFolder);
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
        CellLayout page = mViewCache.getView(R.layout.folder_page, getContext(), this);
        mHost.sizePage(page);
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

    @Nullable
    public CellLayout getPageForView(View view) {
        if (view == null || !(view.getParent() instanceof ShortcutAndWidgetContainer container)
                || !(container.getParent() instanceof CellLayout page)) {
            return null;
        }
        return page;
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
        int itemCount = list.size();
        boolean hasWidgets = list.stream().anyMatch(view ->
                view != null && view.getTag() instanceof LauncherAppWidgetInfo);
        ArrayList<CellLayout> pages = new ArrayList<>();
        for (int i = 0; i < getChildCount(); i++) {
            CellLayout page = (CellLayout) getChildAt(i);
            page.removeAllViews();
            pages.add(page);
        }
        mOrganizer.setContentSize(mHost.getInfo().getContents().size());
        setupContentDimensions(
                hasWidgets ? mOrganizer.getMaxItemsPerPage() : Math.max(1, itemCount));
        mAllocatedContentSize = itemCount;

        ArrayList<ItemInfo> items = new ArrayList<>(itemCount);
        for (View view : list) {
            items.add(view == null ? null : (ItemInfo) view.getTag());
        }
        ArrayList<FolderWidgetPacker.Placement> placements =
                FolderWidgetPacker.pack(items, mGridCountX, mGridCountY);
        int lastPageNo = 0;
        for (int rank = 0; rank < itemCount; rank++) {
            View view = list.get(rank);
            FolderWidgetPacker.Placement placement = placements.get(rank);
            if (view == null || placement == null) {
                continue;
            }
            lastPageNo = Math.max(lastPageNo, placement.page);
            while (placement.page >= pages.size()) {
                pages.add(createAndAddNewPage());
            }

            ItemInfo info = (ItemInfo) view.getTag();
            CellLayoutLayoutParams lp = (CellLayoutLayoutParams) view.getLayoutParams();
            lp.setCellXY(new Point(placement.cellX, placement.cellY));
            lp.cellHSpan = placement.spanX;
            lp.cellVSpan = placement.spanY;
            pages.get(placement.page).addViewToCellLayout(
                    view, -1, info.getViewId(), lp, true);

            if (mOrganizer.isItemInPreview(rank) && view instanceof BubbleTextView) {
                ((BubbleTextView) view).verifyHighRes();
            }
        }

        // An empty slot can start a page of its own, and there is always one page to drop onto.
        if (!hasWidgets && itemCount > 0) {
            lastPageNo = Math.max(lastPageNo, (itemCount - 1) / mOrganizer.getMaxItemsPerPage());
        }
        while (lastPageNo >= pages.size()) {
            pages.add(createAndAddNewPage());
        }

        // Remove pages no longer needed after span-aware packing.
        boolean removed = false;
        while (pages.size() > lastPageNo + 1) {
            removeView(pages.remove(pages.size() - 1));
            removed = true;
        }
        if (removed) {
            setCurrentPage(0);
        }

        setEnableOverscroll(getPageCount() > 1);

        // Update footer
        mPageIndicator.setVisibility(getPageCount() > 1 ? View.VISIBLE : View.GONE);
        mHost.onPagesChanged(getPageCount());
    }

    public int getWidgetCellWidth(View widget) {
        CellLayout page = getPageForView(widget);
        return page != null ? page.getCellWidth() : getCurrentCellLayout().getCellWidth();
    }

    public int getWidgetCellHeight(View widget) {
        CellLayout page = getPageForView(widget);
        return page != null ? page.getCellHeight() : getCurrentCellLayout().getCellHeight();
    }

    public int getWidgetGridColumnCount() {
        return mGridCountX;
    }

    public int getWidgetGridRowCount() {
        return mGridCountY;
    }

    /**
     * Moves or resizes a widget on its page, refusing (false) to leave the grid or overlap. With
     * {@code commit} the pages are repacked and the host saves its items.
     */
    public boolean applyWidgetResize(LauncherAppWidgetInfo widget, int cellX, int cellY,
            int spanX, int spanY, boolean commit) {
        List<ItemInfo> orderedItems = mHost.getInfo().getContents();
        int widgetIndex = orderedItems.indexOf(widget);
        if (widgetIndex < 0 || cellX < 0 || cellY < 0 || spanX < 1 || spanY < 1
                || cellX + spanX > mGridCountX || cellY + spanY > mGridCountY) {
            return false;
        }

        View widgetView = iterateOverItems((item, view) -> item == widget);
        CellLayout page = getPageForView(widgetView);
        if (page == null) {
            return false;
        }
        ShortcutAndWidgetContainer children = page.getShortcutsAndWidgets();
        for (int i = 0; i < children.getChildCount(); i++) {
            View child = children.getChildAt(i);
            if (child == widgetView
                    || !(child.getLayoutParams() instanceof CellLayoutLayoutParams otherLp)) {
                continue;
            }
            int otherX = otherLp.useTmpCoords ? otherLp.getTmpCellX() : otherLp.getCellX();
            int otherY = otherLp.useTmpCoords ? otherLp.getTmpCellY() : otherLp.getCellY();
            boolean overlaps = cellX < otherX + otherLp.cellHSpan
                    && otherX < cellX + spanX
                    && cellY < otherY + otherLp.cellVSpan
                    && otherY < cellY + spanY;
            if (overlaps) {
                return false;
            }
        }

        widget.cellX = cellX;
        widget.cellY = cellY;
        widget.spanX = spanX;
        widget.spanY = spanY;
        if (widgetView.getLayoutParams() instanceof CellLayoutLayoutParams lp) {
            lp.setCellX(cellX);
            lp.setTmpCellX(cellX);
            lp.setCellY(cellY);
            lp.setTmpCellY(cellY);
            lp.cellHSpan = spanX;
            lp.cellVSpan = spanY;
            widgetView.requestLayout();
        }
        if (commit) {
            // Repack only after the resize frame is dismissed. Reparenting a live AppWidgetHostView
            // during pointer movement can interrupt its host lifecycle.
            arrangeChildren(mHost.getIconsInReadingOrder());
            mHost.persistResizedItems();
        }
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
        if (mHost.isLayoutRtl()) {
            sTmpArray[0] = page.getCountX() - sTmpArray[0] - 1;
        }
        if (mHost.getInfo().getContents().stream()
                .anyMatch(item -> item instanceof LauncherAppWidgetInfo)) {
            View target = page.getChildAt(sTmpArray[0], sTmpArray[1]);
            if (target != null && target.getTag() instanceof ItemInfo targetInfo) {
                int targetRank = mHost.getInfo().getContents().indexOf(targetInfo);
                if (targetRank >= 0) {
                    return targetRank;
                }
            }
            return mAllocatedContentSize;
        }
        return Math.max(0, Math.min(mAllocatedContentSize - 1,
                pageIndex * mOrganizer.getMaxItemsPerPage()
                        + sTmpArray[1] * mGridCountX + sTmpArray[0]));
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
        int rank = rankProvider.applyAsInt(container);
        if (mGridCountX > 0) {
            return container.getChildAt(rank % mGridCountX, rank / mGridCountX);
        } else {
            return container.getChildAt(rank);
        }
    }

    /**
     * Iterates over all its items in a reading order.
     * @return the view for which the operator returned true.
     */
    public View iterateOverItems(ItemOperator op) {
        Set<View> visited = new HashSet<>();
        for (int k = 0; k < getChildCount(); k++) {
            CellLayout page = getPageAt(k);
            for (int j = 0; j < page.getCountY(); j++) {
                for (int i = 0; i < page.getCountX(); i++) {
                    View view = page.getChildAt(i, j);
                    if (view != null && visited.add(view)
                            && op.evaluate((ItemInfo) view.getTag(), view)) {
                        return view;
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
        if (mHost != null) {
            mHost.onPageSwitched();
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
        if (mHost.getInfo().getContents().stream()
                .anyMatch(item -> item instanceof LauncherAppWidgetInfo)) {
            return getPageForRank(rank) == getNextPage();
        }
        int p = rank / mOrganizer.getMaxItemsPerPage();
        return p == getNextPage();
    }

    public int getPageForRank(int rank) {
        ArrayList<View> items = mHost.getIconsInReadingOrder();
        if (items.isEmpty()) {
            return 0;
        }
        if (rank >= items.size()) {
            return Math.max(0, getPageCount() - 1);
        }
        CellLayout page = getPageForView(items.get(Math.max(0, rank)));
        return page == null ? 0 : indexOfChild(page);
    }

    public ArrayList<View> getItemsOnPage(int pageNo) {
        ArrayList<View> items = new ArrayList<>();
        CellLayout page = getPageAt(pageNo);
        if (page == null) {
            return items;
        }
        for (int y = 0; y < page.getCountY(); y++) {
            for (int x = 0; x < page.getCountX(); x++) {
                View child = page.getChildAt(x, y);
                if (child != null && !items.contains(child)) {
                    items.add(child);
                }
            }
        }
        return items;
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
        if (!mViewsBound || mHost.getInfo().getContents().stream()
                .anyMatch(item -> item instanceof LauncherAppWidgetInfo)) {
            // Native rank-shift animation assumes one-cell children. Span-aware Folder pages are
            // repacked after the drop instead of animating through occupied widget cells.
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
        return AbstractFloatingView.getTopOpenViewWithType(mHost.getActivityContext(),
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
