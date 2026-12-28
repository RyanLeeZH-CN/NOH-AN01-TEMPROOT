package com.noh.root;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.OverScroller;

public class M3SwipePager extends ViewGroup {
  public interface OnPageChangeListener {
    void onPageSelected(int index);
  }

  private final OverScroller scroller;
  private final int touchSlop;
  private final float flingVelocityThresholdPx;
  private VelocityTracker velocityTracker;

  private int currentPage = 0;
  private float downX = 0f;
  private float downY = 0f;
  private float lastX = 0f;
  private boolean dragging = false;
  private boolean touchBlockedByChild = false;
  private OnPageChangeListener listener;

  private static final PathInterpolator SETTLE_INTERPOLATOR =
      new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);

  public M3SwipePager(Context ctx) {
    super(ctx);
    scroller = new OverScroller(ctx, SETTLE_INTERPOLATOR);
    ViewConfiguration vc = ViewConfiguration.get(ctx);
    touchSlop = vc.getScaledTouchSlop();
    flingVelocityThresholdPx = 600f * ctx.getResources().getDisplayMetrics().density;
    setClipChildren(true);
    setClipToPadding(true);
  }

  public void setOnPageChangeListener(OnPageChangeListener l) {
    this.listener = l;
  }

  public int getCurrentPage() {
    return currentPage;
  }

  public void setCurrentPage(int index, boolean smooth) {
    int count = getChildCount();
    if (count == 0) return;
    if (index < 0) index = 0;
    if (index >= count) index = count - 1;
    boolean changed = (index != currentPage);
    currentPage = index;

    int w = getWidth();
    if (w <= 0) {
      if (changed && listener != null) listener.onPageSelected(currentPage);
      return;
    }

    int targetX = currentPage * w;
    int startX = getScrollX();
    int dx = targetX - startX;
    if (smooth && dx != 0) {
      scroller.abortAnimation();
      scroller.startScroll(startX, 0, dx, 0, 280);
      postInvalidateOnAnimation();
    } else {
      scroller.abortAnimation();
      scrollTo(targetX, 0);
      applyParallax(targetX, w);
    }
    if (changed && listener != null) {
      listener.onPageSelected(currentPage);
    }
  }

  @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
    int w = MeasureSpec.getSize(widthMeasureSpec);
    int h = MeasureSpec.getSize(heightMeasureSpec);
    int childW = MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY);
    int childH = MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY);
    int count = getChildCount();
    for (int i = 0; i < count; i++) {
      View child = getChildAt(i);
      if (child != null && child.getVisibility() != GONE) {
        child.measure(childW, childH);
      }
    }
    setMeasuredDimension(w, h);
  }

  @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
    int w = r - l;
    int h = b - t;
    int count = getChildCount();
    for (int i = 0; i < count; i++) {
      View child = getChildAt(i);
      if (child != null && child.getVisibility() != GONE) {
        child.layout(i * w, 0, (i + 1) * w, h);
      }
    }
    int targetX = currentPage * w;
    if (getScrollX() != targetX && !dragging && scroller.isFinished()) {
      scrollTo(targetX, 0);
    }
    applyParallax(getScrollX(), w);
  }

  @Override public void computeScroll() {
    if (scroller.computeScrollOffset()) {
      int cx = scroller.getCurrX();
      scrollTo(cx, 0);
      applyParallax(cx, getWidth());
      postInvalidateOnAnimation();
    } else if (!dragging) {
      int w = getWidth();
      if (w > 0) {
        applyParallax(currentPage * w, w);
      }
    }
  }

  private void applyParallax(int scrollX, int pageWidth) {
    if (pageWidth <= 0) return;
    int count = getChildCount();
    for (int i = 0; i < count; i++) {
      View child = getChildAt(i);
      if (child == null) continue;
      float offset = (scrollX - i * pageWidth) / (float) pageWidth;
      float absOff = Math.abs(offset);
      if (absOff >= 1f) {
        child.setAlpha(0.90f);
        child.setScaleX(0.985f);
        child.setScaleY(0.985f);
      } else if (absOff < 0.002f) {
        child.setAlpha(1.0f);
        child.setScaleX(1.0f);
        child.setScaleY(1.0f);
      } else {
        float t = Math.min(1f, absOff);
        child.setAlpha(1.0f - 0.10f * t);
        float sc = 1.0f - 0.015f * t;
        child.setScaleX(sc);
        child.setScaleY(sc);
      }
    }
  }

  private boolean canScrollHorizontallyRecursive(View v, boolean checkV, int dx, int x, int y) {
    if (v instanceof ViewGroup) {
      ViewGroup vg = (ViewGroup) v;
      int sx = vg.getScrollX();
      int sy = vg.getScrollY();
      for (int i = vg.getChildCount() - 1; i >= 0; i--) {
        View child = vg.getChildAt(i);
        if (child.getVisibility() != VISIBLE) continue;
        if (x + sx >= child.getLeft() && x + sx < child.getRight()
            && y + sy >= child.getTop() && y + sy < child.getBottom()) {
          if (canScrollHorizontallyRecursive(child, true, dx,
              x + sx - child.getLeft(), y + sy - child.getTop())) {
            return true;
          }
        }
      }
    }
    return checkV && v.canScrollHorizontally(-dx);
  }

  @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
    if (getChildCount() <= 1 || getWidth() <= 0) return false;
    int action = ev.getActionMasked();

    if (action == MotionEvent.ACTION_DOWN) {
      downX = lastX = ev.getX();
      downY = ev.getY();
      dragging = false;
      touchBlockedByChild = false;
      if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
      else velocityTracker.clear();
      velocityTracker.addMovement(ev);
      if (!scroller.isFinished()) {
        scroller.abortAnimation();
        dragging = true;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        return true;
      }
      return false;
    }

    if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
      dragging = false;
      touchBlockedByChild = false;
      recycleVelocityTracker();
      return false;
    }

    if (action == MotionEvent.ACTION_MOVE) {
      if (touchBlockedByChild) return false;
      float x = ev.getX();
      float y = ev.getY();
      float dx = x - downX;
      float dy = y - downY;
      float absDx = Math.abs(dx);
      float absDy = Math.abs(dy);

      if (absDx > touchSlop && absDx > absDy * 1.25f) {
        if (canScrollHorizontallyRecursive(this, false, (int) dx, (int) x, (int) y)) {
          touchBlockedByChild = true;
          return false;
        }
        dragging = true;
        lastX = x;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        if (velocityTracker != null) velocityTracker.addMovement(ev);
        return true;
      }
      if (absDy > touchSlop && absDy > absDx) {
        touchBlockedByChild = true;
      }
    }
    return dragging;
  }

  @Override public boolean onTouchEvent(MotionEvent ev) {
    if (getChildCount() <= 1 || getWidth() <= 0) return false;
    if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
    velocityTracker.addMovement(ev);

    int action = ev.getActionMasked();
    int w = getWidth();
    int maxScroll = (getChildCount() - 1) * w;

    switch (action) {
      case MotionEvent.ACTION_DOWN:
        if (!scroller.isFinished()) scroller.abortAnimation();
        downX = lastX = ev.getX();
        downY = ev.getY();
        return true;

      case MotionEvent.ACTION_MOVE: {
        float x = ev.getX();
        float deltaX = lastX - x;
        lastX = x;
        if (!dragging && Math.abs(x - downX) > touchSlop) {
          dragging = true;
          if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (dragging) {
          int curX = getScrollX();
          float newX = curX + deltaX;
          if (newX < 0f) {
            newX = curX + deltaX * 0.28f;
            if (newX < -w * 0.22f) newX = -w * 0.22f;
          } else if (newX > maxScroll) {
            newX = curX + deltaX * 0.28f;
            if (newX > maxScroll + w * 0.22f) newX = maxScroll + w * 0.22f;
          }
          int rx = Math.round(newX);
          scrollTo(rx, 0);
          applyParallax(rx, w);
        }
        return true;
      }

      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL: {
        velocityTracker.computeCurrentVelocity(1000);
        float vx = velocityTracker.getXVelocity();
        int curX = getScrollX();
        int targetPage = currentPage;
        int pageStartX = currentPage * w;
        int dragged = curX - pageStartX;

        if (Math.abs(vx) > flingVelocityThresholdPx) {
          if (vx < 0 && currentPage < getChildCount() - 1) targetPage = currentPage + 1;
          else if (vx > 0 && currentPage > 0) targetPage = currentPage - 1;
        } else if (dragged > w * 0.32f && currentPage < getChildCount() - 1) {
          targetPage = currentPage + 1;
        } else if (dragged < -w * 0.32f && currentPage > 0) {
          targetPage = currentPage - 1;
        }

        dragging = false;
        touchBlockedByChild = false;
        recycleVelocityTracker();
        setCurrentPage(targetPage, true);
        return true;
      }
    }
    return super.onTouchEvent(ev);
  }

  private void recycleVelocityTracker() {
    if (velocityTracker != null) {
      velocityTracker.recycle();
      velocityTracker = null;
    }
  }
}
