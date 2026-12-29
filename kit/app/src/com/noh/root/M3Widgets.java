package com.noh.root;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

public class M3Widgets {
  // Material Design 3 standard motion curves
  public static final PathInterpolator EMPHASIZED_DECEL =
      new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);
  public static final PathInterpolator EMPHASIZED_ACCEL =
      new PathInterpolator(0.3f, 0.0f, 0.8f, 0.15f);

  public static void attachPressScale(final View v, final float pressedScale) {
    v.setOnTouchListener(new View.OnTouchListener() {
      public boolean onTouch(View view, MotionEvent ev) {
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
          view.animate().scaleX(pressedScale).scaleY(pressedScale)
              .setDuration(90).setInterpolator(EMPHASIZED_DECEL).start();
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
          view.animate().scaleX(1f).scaleY(1f)
              .setDuration(150).setInterpolator(new OvershootInterpolator(1.2f)).start();
        }
        return false;
      }
    });
  }

  public static void animateStaggeredEntrance(ViewGroup container) {
    if (container == null) return;
    int max = Math.min(container.getChildCount(), 6);
    float dy = dp(container.getContext(), 12);
    for (int i = 0; i < max; i++) {
      View child = container.getChildAt(i);
      if (child == null || child.getVisibility() != View.VISIBLE) continue;
      child.setAlpha(0f);
      child.setTranslationY(dy);
      child.animate()
          .alpha(1f)
          .translationY(0f)
          .setStartDelay(i * 28L)
          .setDuration(220)
          .setInterpolator(EMPHASIZED_DECEL)
          .start();
    }
  }

  public static void startSpin(View v) {
    if (v == null) return;
    Object existing = v.getTag(0x7F090001);
    if (existing instanceof ObjectAnimator) {
      ObjectAnimator old = (ObjectAnimator) existing;
      if (old.isRunning()) return;
    }
    ObjectAnimator spin = ObjectAnimator.ofFloat(v, "rotation", 0f, 360f);
    spin.setDuration(850);
    spin.setRepeatCount(ValueAnimator.INFINITE);
    spin.setInterpolator(new LinearInterpolator());
    spin.start();
    v.setTag(0x7F090001, spin);
  }

  public static void stopSpin(View v) {
    if (v == null) return;
    Object existing = v.getTag(0x7F090001);
    if (existing instanceof ObjectAnimator) {
      ((ObjectAnimator) existing).cancel();
      v.setTag(0x7F090001, null);
    }
    v.animate().rotation(0f).setDuration(160).setInterpolator(EMPHASIZED_DECEL).start();
  }

  public static void startPulse(View v) {
    if (v == null) return;
    Object existing = v.getTag(0x7F090002);
    if (existing instanceof ValueAnimator) {
      ValueAnimator old = (ValueAnimator) existing;
      if (old.isRunning()) return;
    }
    final View target = v;
    ValueAnimator pulse = ValueAnimator.ofFloat(0.86f, 1.14f);
    pulse.setDuration(720);
    pulse.setRepeatCount(ValueAnimator.INFINITE);
    pulse.setRepeatMode(ValueAnimator.REVERSE);
    pulse.setInterpolator(EMPHASIZED_DECEL);
    pulse.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
      public void onAnimationUpdate(ValueAnimator anim) {
        float sc = (Float) anim.getAnimatedValue();
        target.setScaleX(sc);
        target.setScaleY(sc);
        float frac = (sc - 0.86f) / 0.28f;
        target.setAlpha(0.76f + 0.24f * frac);
      }
    });
    pulse.start();
    v.setTag(0x7F090002, pulse);
  }

  private static void animateDialogEnter(View card) {
    Context ctx = card.getContext();
    card.setAlpha(0f);
    card.setScaleX(0.88f);
    card.setScaleY(0.88f);
    card.setTranslationY(dp(ctx, 16));
    card.animate()
        .alpha(1f)
        .scaleX(1f)
        .scaleY(1f)
        .translationY(0f)
        .setDuration(240)
        .setInterpolator(EMPHASIZED_DECEL)
        .start();
  }

  private static void dismissDialogAnimated(final Dialog dlg, View card, final Runnable after) {
    card.animate().cancel();
    card.animate()
        .alpha(0f)
        .scaleX(0.92f)
        .scaleY(0.92f)
        .setDuration(130)
        .setInterpolator(EMPHASIZED_ACCEL)
        .setListener(new AnimatorListenerAdapter() {
          @Override public void onAnimationEnd(Animator animation) {
            try { dlg.dismiss(); } catch (Throwable ignored) { }
            if (after != null) after.run();
          }
        })
        .start();
  }
  public static int dp(Context ctx, float v) {
    return (int) (v * ctx.getResources().getDisplayMetrics().density + 0.5f);
  }

  public static int drawableId(Context ctx, String name) {
    try {
      return ctx.getResources().getIdentifier(name, "drawable", ctx.getPackageName());
    } catch (Throwable t) {
      return 0;
    }
  }

  public static GradientDrawable roundRect(Context ctx, int fill, float radiusDp, int strokeColor, float strokeDp) {
    GradientDrawable g = new GradientDrawable();
    g.setShape(GradientDrawable.RECTANGLE);
    g.setCornerRadius(dp(ctx, radiusDp));
    g.setColor(fill);
    if (strokeDp > 0f) {
      g.setStroke(Math.max(1, dp(ctx, strokeDp)), strokeColor);
    }
    return g;
  }

  public static GradientDrawable oval(Context ctx, int fill, int strokeColor, float strokeDp) {
    GradientDrawable g = new GradientDrawable();
    g.setShape(GradientDrawable.OVAL);
    g.setColor(fill);
    if (strokeDp > 0f) {
      g.setStroke(Math.max(1, dp(ctx, strokeDp)), strokeColor);
    }
    return g;
  }

  public static Drawable ripple(Drawable content, int rippleColor) {
    return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, null);
  }

  public static ImageView iconView(Context ctx, String drawableName, int sizeDp, int tintColor) {
    ImageView iv = new ImageView(ctx);
    int res = drawableId(ctx, drawableName);
    if (res != 0) iv.setImageResource(res);
    iv.setColorFilter(tintColor);
    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
    iv.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp)));
    return iv;
  }

  public static TextView sectionTitle(Context ctx, M3Palette p, String text) {
    TextView tv = new TextView(ctx);
    tv.setText(text);
    tv.setTextColor(p.primary);
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
    tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tv.setLetterSpacing(0.04f);
    return tv;
  }

  public static LinearLayout filledCard(Context ctx, int fillColor, float radiusDp, int padH, int padV) {
    LinearLayout box = new LinearLayout(ctx);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(ctx, padH), dp(ctx, padV), dp(ctx, padH), dp(ctx, padV));
    box.setBackground(roundRect(ctx, fillColor, radiusDp, 0, 0f));
    return box;
  }

  public static TextView badgePill(Context ctx, String text, int bgColor, int textColor) {
    TextView tv = new TextView(ctx);
    tv.setText(text);
    tv.setTextColor(textColor);
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
    tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tv.setSingleLine(true);
    tv.setGravity(Gravity.CENTER);
    tv.setPadding(dp(ctx, 8), dp(ctx, 2.5f), dp(ctx, 8), dp(ctx, 2.5f));
    tv.setBackground(roundRect(ctx, bgColor, 12f, 0, 0f));
    return tv;
  }

  public static LinearLayout pillButton(
      Context ctx, M3Palette p, String iconName, String label,
      int fillColor, int contentColor, int strokeColor, float strokeDp,
      boolean isHeroLarge) {
    LinearLayout btn = new LinearLayout(ctx);
    btn.setOrientation(LinearLayout.HORIZONTAL);
    btn.setGravity(Gravity.CENTER);
    btn.setClickable(true);
    btn.setFocusable(true);
    float radius = isHeroLarge ? 28f : 20f;
    int padH = isHeroLarge ? 20 : 14;
    int padV = isHeroLarge ? 16 : 10;
    btn.setPadding(dp(ctx, padH), dp(ctx, padV), dp(ctx, padH), dp(ctx, padV));
    btn.setMinimumHeight(dp(ctx, isHeroLarge ? 56 : 40));
    int rip = (fillColor == p.primary || fillColor == p.error) ? p.rippleOnPrimary : p.rippleOnSurface;
    btn.setBackground(ripple(roundRect(ctx, fillColor, radius, strokeColor, strokeDp), rip));

    if (iconName != null && iconName.length() > 0) {
      ImageView iv = iconView(ctx, iconName, isHeroLarge ? 20 : 16, contentColor);
      LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
          dp(ctx, isHeroLarge ? 20 : 16), dp(ctx, isHeroLarge ? 20 : 16));
      ilp.rightMargin = dp(ctx, isHeroLarge ? 8 : 6);
      btn.addView(iv, ilp);
    }

    TextView tv = new TextView(ctx);
    tv.setText(label);
    tv.setTextColor(contentColor);
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, isHeroLarge ? 15f : 12.5f);
    tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tv.setSingleLine(true);
    tv.setEllipsize(TextUtils.TruncateAt.END);
    btn.addView(tv);
    attachPressScale(btn, 0.97f);
    return btn;
  }

  public static LinearLayout filledButton(Context ctx, M3Palette p, String iconName, String label, boolean isHeroLarge) {
    return pillButton(ctx, p, iconName, label, p.primary, p.onPrimary, 0, 0f, isHeroLarge);
  }

  public static LinearLayout tonalButton(Context ctx, M3Palette p, String iconName, String label) {
    return pillButton(ctx, p, iconName, label, p.secondaryContainer, p.onSecondaryContainer, 0, 0f, false);
  }

  public static LinearLayout outlinedButton(Context ctx, M3Palette p, String iconName, String label) {
    return pillButton(ctx, p, iconName, label, Color.TRANSPARENT, p.primary, p.outline, 1f, false);
  }

  public static FrameLayout iconButton(Context ctx, M3Palette p, String iconName, String contentDesc, int tintColor) {
    FrameLayout box = new FrameLayout(ctx);
    box.setClickable(true);
    box.setFocusable(true);
    box.setContentDescription(contentDesc);
    box.setBackground(ripple(oval(ctx, Color.TRANSPARENT, 0, 0f), p.rippleOnSurface));
    ImageView iv = iconView(ctx, iconName, 22, tintColor);
    box.addView(iv, new FrameLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22), Gravity.CENTER));
    box.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40)));
    return box;
  }

  public static LinearLayout assistChip(Context ctx, M3Palette p, String iconName, String label) {
    LinearLayout chip = new LinearLayout(ctx);
    chip.setOrientation(LinearLayout.HORIZONTAL);
    chip.setGravity(Gravity.CENTER_VERTICAL);
    chip.setClickable(true);
    chip.setFocusable(true);
    chip.setPadding(dp(ctx, 11), dp(ctx, 6), dp(ctx, 11), dp(ctx, 6));
    chip.setMinimumHeight(dp(ctx, 32));
    chip.setBackground(ripple(roundRect(ctx, p.surfaceContainerLow, 8f, p.outlineVariant, 1f), p.rippleOnSurface));
    if (iconName != null && iconName.length() > 0) {
      ImageView iv = iconView(ctx, iconName, 14, p.primary);
      LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(ctx, 14), dp(ctx, 14));
      ilp.rightMargin = dp(ctx, 5);
      chip.addView(iv, ilp);
    }
    TextView tv = new TextView(ctx);
    tv.setText(label);
    tv.setTextColor(p.onSurface);
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    tv.setSingleLine(true);
    chip.addView(tv);
    attachPressScale(chip, 0.96f);
    return chip;
  }

  // ---------- Animated Material 3 Switch (52dp x 32dp) ----------
  public static class M3Switch {
    public final FrameLayout root;
    private final Context ctx;
    private final M3Palette p;
    private final FrameLayout thumb;
    private final ImageView checkIcon;
    private boolean checked;
    private boolean enabled = true;
    private OnCheckedChangeListener listener;

    public interface OnCheckedChangeListener {
      void onCheckedChanged(M3Switch sw, boolean isChecked);
    }

    public M3Switch(Context ctx, M3Palette p, boolean initial) {
      this.ctx = ctx;
      this.p = p;
      this.checked = initial;
      root = new FrameLayout(ctx);
      root.setClickable(true);
      root.setFocusable(true);
      root.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 52), dp(ctx, 32)));

      thumb = new FrameLayout(ctx);
      checkIcon = iconView(ctx, "ic_check", 14, p.primary);
      thumb.addView(checkIcon, new FrameLayout.LayoutParams(dp(ctx, 14), dp(ctx, 14), Gravity.CENTER));
      root.addView(thumb, new FrameLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24), Gravity.CENTER_VERTICAL | Gravity.START));

      applyVisual(false);
      root.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          if (!enabled) return;
          setChecked(!checked, true);
          if (listener != null) listener.onCheckedChanged(M3Switch.this, checked);
        }
      });
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener l) {
      this.listener = l;
    }

    public void setEnabled(boolean en) {
      this.enabled = en;
      root.setEnabled(en);
      root.setAlpha(en ? 1f : 0.45f);
    }

    public boolean isChecked() {
      return checked;
    }

    public void setChecked(boolean value, boolean animate) {
      this.checked = value;
      applyVisual(animate);
    }

    private void applyVisual(boolean animate) {
      root.setBackground(checked
          ? roundRect(ctx, p.primary, 16f, 0, 0f)
          : roundRect(ctx, p.surfaceContainerHighest, 16f, p.outline, 2f));
      int thumbSize = dp(ctx, checked ? 24 : 16);
      FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) thumb.getLayoutParams();
      lp.width = thumbSize;
      lp.height = thumbSize;
      thumb.setLayoutParams(lp);
      thumb.setBackground(oval(ctx, checked ? p.onPrimary : p.outline, 0, 0f));
      checkIcon.setVisibility(checked ? View.VISIBLE : View.GONE);
      float targetX = dp(ctx, checked ? 24 : 8);
      if (animate) {
        ObjectAnimator anim = ObjectAnimator.ofFloat(thumb, "translationX", thumb.getTranslationX(), targetX);
        anim.setDuration(160);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.start();
      } else {
        thumb.setTranslationX(targetX);
      }
    }
  }

  // ---------- Material 3 Linear Progress Bar ----------
  public static class M3ProgressBar {
    public final FrameLayout root;
    private final View fill;
    private final Context ctx;
    private float fraction = 0f;
    private boolean indeterminate = false;
    private ValueAnimator widthAnim;
    private ValueAnimator indAnim;

    public M3ProgressBar(Context ctx, M3Palette p, int heightDp) {
      this.ctx = ctx;
      root = new FrameLayout(ctx);
      root.setBackground(roundRect(ctx, p.secondaryContainer, heightDp / 2f, 0, 0f));
      root.setClipToOutline(true);
      fill = new View(ctx);
      fill.setBackground(roundRect(ctx, p.primary, heightDp / 2f, 0, 0f));
      root.addView(fill, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
      root.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp)));
      root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
        public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
          if (indeterminate) {
            startIndeterminateAnim();
          } else {
            updateWidth(false);
          }
        }
      });
    }

    public void setProgress(float frac) {
      setProgress(frac, false);
    }

    public void setProgress(float frac, boolean animate) {
      if (indeterminate) setIndeterminate(false);
      if (frac < 0f) frac = 0f;
      if (frac > 1f) frac = 1f;
      this.fraction = frac;
      updateWidth(animate);
    }

    public void setIndeterminate(boolean active) {
      this.indeterminate = active;
      if (active) {
        if (widthAnim != null) widthAnim.cancel();
        root.post(new Runnable() {
          public void run() {
            if (indeterminate) startIndeterminateAnim();
          }
        });
      } else {
        if (indAnim != null) {
          indAnim.cancel();
          indAnim = null;
        }
        fill.setTranslationX(0f);
        updateWidth(false);
      }
    }

    private void startIndeterminateAnim() {
      int w = root.getWidth();
      if (w <= 0) return;
      if (indAnim != null) {
        indAnim.cancel();
        indAnim = null;
      }
      final int barW = Math.max(dp(ctx, 48), Math.round(w * 0.36f));
      ViewGroup.LayoutParams lp = fill.getLayoutParams();
      lp.width = barW;
      fill.setLayoutParams(lp);
      indAnim = ValueAnimator.ofFloat(-barW, w);
      indAnim.setDuration(1150);
      indAnim.setRepeatCount(ValueAnimator.INFINITE);
      indAnim.setInterpolator(EMPHASIZED_DECEL);
      indAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
        public void onAnimationUpdate(ValueAnimator anim) {
          fill.setTranslationX((Float) anim.getAnimatedValue());
        }
      });
      indAnim.start();
    }

    private void updateWidth(boolean animate) {
      int w = root.getWidth();
      if (w <= 0) return;
      int targetW = Math.max(fraction > 0f ? dp(ctx, 6) : 0, (int) (w * fraction));
      final ViewGroup.LayoutParams lp = fill.getLayoutParams();
      if (widthAnim != null) widthAnim.cancel();
      if (animate && lp.width != targetW) {
        int fromW = Math.max(0, lp.width);
        widthAnim = ValueAnimator.ofInt(fromW, targetW);
        widthAnim.setDuration(320);
        widthAnim.setInterpolator(EMPHASIZED_DECEL);
        widthAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
          public void onAnimationUpdate(ValueAnimator anim) {
            lp.width = (Integer) anim.getAnimatedValue();
            fill.setLayoutParams(lp);
          }
        });
        widthAnim.start();
      } else {
        lp.width = targetW;
        fill.setLayoutParams(lp);
      }
    }
  }

  // ---------- Material 3 Segmented Selector ----------
  public interface OnSegmentSelected {
    void onSelect(int index);
  }

  public static LinearLayout segmentedSelector(
      Context ctx, M3Palette p, String[] labels, int selectedIndex, final OnSegmentSelected cb) {
    LinearLayout wrap = new LinearLayout(ctx);
    wrap.setOrientation(LinearLayout.HORIZONTAL);
    wrap.setBackground(roundRect(ctx, Color.TRANSPARENT, 20f, p.outline, 1f));
    wrap.setClipToOutline(true);
    wrap.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 40)));

    for (int i = 0; i < labels.length; i++) {
      final int idx = i;
      boolean active = (i == selectedIndex);
      if (i > 0) {
        View div = new View(ctx);
        div.setBackgroundColor(p.outline);
        wrap.addView(div, new LinearLayout.LayoutParams(Math.max(1, dp(ctx, 1)), ViewGroup.LayoutParams.MATCH_PARENT));
      }
      LinearLayout seg = new LinearLayout(ctx);
      seg.setOrientation(LinearLayout.HORIZONTAL);
      seg.setGravity(Gravity.CENTER);
      seg.setClickable(true);
      seg.setFocusable(true);
      seg.setPadding(dp(ctx, 6), 0, dp(ctx, 6), 0);
      GradientDrawable bg = new GradientDrawable();
      bg.setColor(active ? p.secondaryContainer : Color.TRANSPARENT);
      seg.setBackground(ripple(bg, p.rippleOnSurface));
      if (active) {
        ImageView ck = iconView(ctx, "ic_check", 14, p.onSecondaryContainer);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(ctx, 14), dp(ctx, 14));
        clp.rightMargin = dp(ctx, 4);
        seg.addView(ck, clp);
      }
      TextView tv = new TextView(ctx);
      tv.setText(labels[i]);
      tv.setTextColor(active ? p.onSecondaryContainer : p.onSurface);
      tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
      tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
      tv.setSingleLine(true);
      seg.addView(tv);
      seg.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          if (cb != null) cb.onSelect(idx);
        }
      });
      wrap.addView(seg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
    }
    return wrap;
  }

  // ---------- Material 3 Bottom Navigation Bar ----------
  public static class NavDest {
    public final String key;
    public final String label;
    public final String iconOutlined;
    public final String iconFilled;
    public LinearLayout item;
    public FrameLayout pillWrap;
    public View pillBg;
    public ImageView icon;
    public View badgeDot;
    public TextView labelView;

    public NavDest(String key, String label, String iconOutlined, String iconFilled) {
      this.key = key;
      this.label = label;
      this.iconOutlined = iconOutlined;
      this.iconFilled = iconFilled;
    }
  }

  public interface OnNavSelect {
    void onNavSelected(String key);
  }

  public static LinearLayout buildNavBar(
      final Context ctx, final M3Palette p, final NavDest[] dests, final OnNavSelect listener) {
    LinearLayout bar = new LinearLayout(ctx);
    bar.setOrientation(LinearLayout.HORIZONTAL);
    bar.setGravity(Gravity.CENTER);
    bar.setBackgroundColor(p.surfaceContainer);
    bar.setPadding(dp(ctx, 6), dp(ctx, 10), dp(ctx, 6), dp(ctx, 12));
    bar.setMinimumHeight(dp(ctx, 76));

    for (int i = 0; i < dests.length; i++) {
      final NavDest d = dests[i];
      LinearLayout item = new LinearLayout(ctx);
      item.setOrientation(LinearLayout.VERTICAL);
      item.setGravity(Gravity.CENTER);
      item.setClickable(true);
      item.setFocusable(true);
      item.setContentDescription(d.label);
      item.setPadding(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2));
      item.setBackground(ripple(roundRect(ctx, Color.TRANSPARENT, 16f, 0, 0f), p.rippleOnSurface));

      d.pillWrap = new FrameLayout(ctx);
      item.addView(d.pillWrap, new LinearLayout.LayoutParams(dp(ctx, 60), dp(ctx, 32)));

      d.pillBg = new View(ctx);
      d.pillBg.setBackground(roundRect(ctx, p.secondaryContainer, 16f, 0, 0f));
      d.pillBg.setAlpha(0f);
      d.pillWrap.addView(d.pillBg, new FrameLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

      d.icon = iconView(ctx, d.iconOutlined, 22, p.onSurfaceVariant);
      d.pillWrap.addView(d.icon, new FrameLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22), Gravity.CENTER));

      d.badgeDot = new View(ctx);
      d.badgeDot.setBackground(oval(ctx, p.error, 0, 0f));
      d.badgeDot.setVisibility(View.GONE);
      FrameLayout.LayoutParams bdl = new FrameLayout.LayoutParams(dp(ctx, 7), dp(ctx, 7), Gravity.TOP | Gravity.END);
      bdl.topMargin = dp(ctx, 3);
      bdl.rightMargin = dp(ctx, 13);
      d.pillWrap.addView(d.badgeDot, bdl);

      d.labelView = new TextView(ctx);
      d.labelView.setText(d.label);
      d.labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
      d.labelView.setSingleLine(true);
      d.labelView.setGravity(Gravity.CENTER);
      LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      llp.topMargin = dp(ctx, 4);
      item.addView(d.labelView, llp);

      d.item = item;
      item.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          if (listener != null) listener.onNavSelected(d.key);
        }
      });
      bar.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }
    return bar;
  }

  public static void updateNavBar(Context ctx, M3Palette p, NavDest[] dests, String activeKey, boolean animate) {
    for (int i = 0; i < dests.length; i++) {
      NavDest d = dests[i];
      boolean active = d.key.equals(activeKey);
      int res = drawableId(ctx, active ? d.iconFilled : d.iconOutlined);
      if (res != 0) d.icon.setImageResource(res);
      d.icon.setColorFilter(active ? p.onSecondaryContainer : p.onSurfaceVariant);
      d.labelView.setTextColor(active ? p.onSurface : p.onSurfaceVariant);
      d.labelView.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
      if (active) {
        if (animate && d.pillBg.getAlpha() < 0.9f) {
          d.pillBg.setScaleX(0.55f);
          d.pillBg.setAlpha(0.2f);
          d.pillBg.animate().scaleX(1f).alpha(1f).setDuration(180)
              .setInterpolator(new DecelerateInterpolator()).start();
        } else {
          d.pillBg.setScaleX(1f);
          d.pillBg.setAlpha(1f);
        }
      } else {
        d.pillBg.animate().cancel();
        d.pillBg.setAlpha(0f);
      }
    }
  }

  public static int linkBlue(M3Palette p) {
    return p.isDark ? 0xFF8AB4F8 : 0xFF1A73E8;
  }

  public static SpannableStringBuilder appendBlueLink(
      SpannableStringBuilder sb, M3Palette p, String linkText, final Runnable onClick) {
    int start = sb.length();
    sb.append(linkText);
    int end = sb.length();
    final int color = linkBlue(p);
    sb.setSpan(new ClickableSpan() {
      @Override public void onClick(View widget) {
        if (onClick != null) onClick.run();
      }
      @Override public void updateDrawState(TextPaint ds) {
        super.updateDrawState(ds);
        ds.setColor(color);
        ds.setUnderlineText(true);
      }
    }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return sb;
  }

  // ---------- Material 3 Rounded Dialogs (28dp radius) ----------
  public static void showDialog(
      Context ctx, M3Palette p, String iconName, int iconTint,
      String title, CharSequence message,
      String negativeText, final Runnable onNegative,
      String positiveText, boolean positiveDanger, final Runnable onPositive) {
    final Dialog dlg = new Dialog(ctx);
    dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
    dlg.setCanceledOnTouchOutside(true);

    final LinearLayout card = new LinearLayout(ctx);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(dp(ctx, 24), dp(ctx, 22), dp(ctx, 24), dp(ctx, 20));
    card.setBackground(roundRect(ctx, p.surfaceContainerHigh, 28f, 0, 0f));

    if (iconName != null && iconName.length() > 0) {
      ImageView iv = iconView(ctx, iconName, 26, iconTint);
      LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(ctx, 26), dp(ctx, 26));
      ilp.gravity = Gravity.CENTER_HORIZONTAL;
      ilp.bottomMargin = dp(ctx, 12);
      card.addView(iv, ilp);
    }

    TextView tvTitle = new TextView(ctx);
    tvTitle.setText(title);
    tvTitle.setTextColor(p.onSurface);
    tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
    tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tvTitle.setGravity(iconName != null ? Gravity.CENTER_HORIZONTAL : Gravity.START);
    card.addView(tvTitle);

    if (message != null && message.length() > 0) {
      ScrollView sv = new ScrollView(ctx);
      sv.setVerticalScrollBarEnabled(true);
      TextView tvMsg = new TextView(ctx);
      if (message instanceof Spanned) {
        tvMsg.setText(message, TextView.BufferType.SPANNABLE);
        tvMsg.setMovementMethod(LinkMovementMethod.getInstance());
        tvMsg.setLinksClickable(true);
        tvMsg.setHighlightColor(M3Palette.withAlpha(linkBlue(p), 38));
      } else {
        tvMsg.setText(message);
      }
      tvMsg.setTextColor(p.onSurfaceVariant);
      tvMsg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
      tvMsg.setLineSpacing(dp(ctx, 3.5f), 1.0f);
      sv.addView(tvMsg);
      LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
      slp.topMargin = dp(ctx, 14);
      card.addView(sv, slp);
    }

    LinearLayout btnRow = new LinearLayout(ctx);
    btnRow.setOrientation(LinearLayout.HORIZONTAL);
    btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    brlp.topMargin = dp(ctx, 20);
    card.addView(btnRow, brlp);

    if (negativeText != null && negativeText.length() > 0) {
      LinearLayout neg = pillButton(ctx, p, null, negativeText, Color.TRANSPARENT, p.primary, 0, 0f, false);
      neg.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          dismissDialogAnimated(dlg, card, onNegative);
        }
      });
      btnRow.addView(neg);
    }

    if (positiveText != null && positiveText.length() > 0) {
      int bg = positiveDanger ? p.error : p.primary;
      int fg = positiveDanger ? p.onError : p.onPrimary;
      LinearLayout pos = pillButton(ctx, p, null, positiveText, bg, fg, 0, 0f, false);
      LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      plp.leftMargin = dp(ctx, 8);
      pos.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          dismissDialogAnimated(dlg, card, onPositive);
        }
      });
      btnRow.addView(pos, plp);
    }

    FrameLayout wrap = new FrameLayout(ctx);
    wrap.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 20));
    wrap.addView(card, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    dlg.setContentView(wrap);
    Window w = dlg.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      w.setDimAmount(0.48f);
    }
    dlg.show();
    animateDialogEnter(card);
  }

  public static class ActionOption {
    public final String iconName;
    public final String title;
    public final String subtitle;
    public final boolean danger;
    public final Runnable action;

    public ActionOption(String iconName, String title, String subtitle, boolean danger, Runnable action) {
      this.iconName = iconName;
      this.title = title;
      this.subtitle = subtitle;
      this.danger = danger;
      this.action = action;
    }
  }

  public static void showActionDialog(
      Context ctx, M3Palette p, String iconName, String title, String subtitle, List<ActionOption> options) {
    final Dialog dlg = new Dialog(ctx);
    dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
    dlg.setCanceledOnTouchOutside(true);

    final LinearLayout card = new LinearLayout(ctx);
    card.setOrientation(LinearLayout.VERTICAL);
    card.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16));
    card.setBackground(roundRect(ctx, p.surfaceContainerHigh, 28f, 0, 0f));

    if (iconName != null) {
      ImageView iv = iconView(ctx, iconName, 24, p.primary);
      LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24));
      ilp.gravity = Gravity.CENTER_HORIZONTAL;
      ilp.bottomMargin = dp(ctx, 10);
      card.addView(iv, ilp);
    }

    TextView tvTitle = new TextView(ctx);
    tvTitle.setText(title);
    tvTitle.setTextColor(p.onSurface);
    tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
    tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tvTitle.setGravity(Gravity.CENTER_HORIZONTAL);
    card.addView(tvTitle);

    if (subtitle != null && subtitle.length() > 0) {
      TextView tvSub = new TextView(ctx);
      tvSub.setText(subtitle);
      tvSub.setTextColor(p.onSurfaceVariant);
      tvSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
      tvSub.setGravity(Gravity.CENTER_HORIZONTAL);
      LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      slp.topMargin = dp(ctx, 4);
      slp.bottomMargin = dp(ctx, 12);
      card.addView(tvSub, slp);
    }

    for (int i = 0; i < options.size(); i++) {
      final ActionOption opt = options.get(i);
      LinearLayout row = new LinearLayout(ctx);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setClickable(true);
      row.setFocusable(true);
      row.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
      int rowBg = opt.danger ? M3Palette.withAlpha(p.errorContainer, 150) : p.surfaceContainerLow;
      row.setBackground(ripple(roundRect(ctx, rowBg, 16f, 0, 0f), p.rippleOnSurface));

      int icColor = opt.danger ? p.error : p.primary;
      ImageView iv = iconView(ctx, opt.iconName, 20, icColor);
      row.addView(iv, new LinearLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20)));

      LinearLayout col = new LinearLayout(ctx);
      col.setOrientation(LinearLayout.VERTICAL);
      LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
      clp.leftMargin = dp(ctx, 12);
      row.addView(col, clp);

      TextView t1 = new TextView(ctx);
      t1.setText(opt.title);
      t1.setTextColor(opt.danger ? p.error : p.onSurface);
      t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
      t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      col.addView(t1);

      if (opt.subtitle != null && opt.subtitle.length() > 0) {
        TextView t2 = new TextView(ctx);
        t2.setText(opt.subtitle);
        t2.setTextColor(p.onSurfaceVariant);
        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        t2lp.topMargin = dp(ctx, 2);
        col.addView(t2, t2lp);
      }

      row.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          dismissDialogAnimated(dlg, card, opt.action);
        }
      });
      attachPressScale(row, 0.98f);
      row.setAlpha(0f);
      row.setTranslationY(dp(ctx, 8));
      row.animate().alpha(1f).translationY(0f)
          .setStartDelay(55L + i * 25L)
          .setDuration(200)
          .setInterpolator(EMPHASIZED_DECEL)
          .start();

      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      rlp.topMargin = dp(ctx, 8);
      card.addView(row, rlp);
    }

    LinearLayout cancel = pillButton(ctx, p, null, I18n.s(ctx, "取消", "Cancel"), Color.TRANSPARENT, p.primary, 0, 0f, false);
    LinearLayout.LayoutParams cnlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    cnlp.gravity = Gravity.END;
    cnlp.topMargin = dp(ctx, 12);
    cancel.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { dismissDialogAnimated(dlg, card, null); }
    });
    card.addView(cancel, cnlp);

    FrameLayout wrap = new FrameLayout(ctx);
    wrap.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 20));
    wrap.addView(card, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    dlg.setContentView(wrap);
    Window w = dlg.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
      w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      w.setDimAmount(0.48f);
    }
    dlg.show();
    animateDialogEnter(card);
  }
}
