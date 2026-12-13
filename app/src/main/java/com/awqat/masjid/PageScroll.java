package com.awqat.masjid;

import android.content.Context;
import android.widget.ScrollView;

/** Restore at layout, before drawing. A second render can happen before the first layout. */
final class PageScroll extends ScrollView {
    private int pendingY = -1;

    PageScroll(Context context) {
        super(context);
        setFocusableInTouchMode(true);
        setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);
    }

    int position() { return pendingY >= 0 ? pendingY : getScrollY(); }

    void restore(int y) {
        pendingY = Math.max(0, y);
        requestLayout();
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (pendingY >= 0 && getHeight() > 0 && getChildCount() > 0) {
            int y = pendingY;
            pendingY = -1;
            scrollTo(0, y);
        }
    }
}
