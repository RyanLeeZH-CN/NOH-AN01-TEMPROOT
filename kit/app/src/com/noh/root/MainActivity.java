package com.noh.root;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;

public class MainActivity extends Activity {
  static final String SOCK = "/data/local/tmp/noh_root.sock";
  static final String MODE_MAGISK = "magisk";
  static final String MODE_KSU = "ksu";

  // ---------- palette (Material light / Android default light) ----------
  static final int C_BG       = 0xFFF5F5F5;
  static final int C_CARD     = 0xFFFFFFFF;
  static final int C_CARD_SEL_M = 0xFFE7F6EE;
  static final int C_CARD_SEL_K = 0xFFE8EEFF;
  static final int C_SURFACE2 = 0xFFEEF1F5;
  static final int C_STROKE   = 0xFFDADCE0;
  static final int C_TEXT     = 0xFF212121;
  static final int C_MUTED    = 0xFF6B7280;
  static final int C_MAGISK   = 0xFF128F5A;
  static final int C_KSU      = 0xFF2F6BFF;
  static final int C_PRIMARY  = 0xFF2F6BFF;
  static final int C_RED      = 0xFFD93025;
  static final int C_TERM_BG  = 0xFFF7F8FA;
  static final int C_TERM_TX  = 0xFF1F2937;
  static final int C_INPUT    = 0xFFF1F3F4;
  static final int C_WARN     = 0xFF8A5A00;
  static final int C_WARN_BG  = 0xFFFFF7E6;
  static final int C_WARN_ST  = 0xFFE8CE93;
  static final int C_NAV      = 0xFFFFFFFF;
  static final int C_DIVIDER  = 0xFFE0E0E0;

  static final String MAGISK_WARN_TEXT =
      "Magisk 模式是实验性的用户态方案，不如内核级 KernelSU 模式完善，仅建议在 KernelSU 模式失败后再尝试。\n\n"
      + "已知缺陷：\n"
      + "• 非内核级 root：只是 root 服务 + OverlayFS 把 su 挂到 /system/bin，没有内核模块。\n"
      + "• 无模块系统：/data/adb/modules 是空目录，post-fs-data.sh / service.sh 不会执行。\n"
      + "• 无授权管理：任意本地进程都能连命令服务拿 root，无授权弹窗/白名单。\n"
      + "• 挂载受限：/data（f2fs）不能作 OverlayFS upperdir，只能用 8MB tmpfs，对权限敏感，出错会导致 shell 找不到 su。\n"
      + "• 成功率较低：触发阶段竞态重启概率高于 KernelSU 模式。\n\n"
      + "如果坚持使用：\n"
      + "• 确认 KernelSU 模式失败后再退回；在重启后的干净状态尝试，保持前台亮屏。\n"
      + "• 成功后不要杀 App 或清后台；切模式请用「重启手机」。\n"
      + "• 全局 su 只用于 su -c 执行命令，不要依赖模块脚本或持久化挂载。";

  // ---------- views ----------
  TextView statusTitle, statusSub, logView, btnStart, btnRun, btnReboot, btnSoftReboot, btnManager, exportBtn, clearBtn;
  EditText input;
  ScrollView logScroll, rootScroll;
  View statusDot;
  ModeCard cardMagisk, cardKsu;
  LinearLayout cmdCard;
  LinearLayout logCard, logPage;
  LinearLayout headerDetail;
  TextView headerInfoLine, headerChevron;
  NavItem navRoot, navLog;
  boolean detailOpen = false;

  static final int REQ_EXPORT = 1001;
  boolean exporting = false;
  File pendingExportFile;
  String pendingExportMime = "application/gzip";

  final Handler ui = new Handler(Looper.getMainLooper());
  String selectedMode = MODE_MAGISK;
  String activeMode = "";
  String currentPage = "root";
  boolean busy = false;
  boolean rooted = false;
  boolean commandBusy = false;
  boolean announced = false;

  // ---------- helpers ----------
  int dp(float v) {
    return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
  }

  GradientDrawable roundRect(int fill, float radiusDp, int strokeColor, float strokeDp) {
    GradientDrawable g = new GradientDrawable();
    g.setShape(GradientDrawable.RECTANGLE);
    g.setCornerRadius(dp(radiusDp));
    g.setColor(fill);
    if (strokeDp > 0f) g.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
    return g;
  }

  GradientDrawable gradient(int c1, int c2, float radiusDp) {
    GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c1, c2});
    g.setShape(GradientDrawable.RECTANGLE);
    g.setCornerRadius(dp(radiusDp));
    return g;
  }

  Drawable ripple(Drawable content, int color) {
    return new RippleDrawable(ColorStateList.valueOf(color), content, null);
  }

  int alphaColor(int color, int alpha) {
    return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
  }

  int blendColor(int accent) {
    int r = (Color.red(accent) + 24) / 4;
    int g = (Color.green(accent) + 24) / 4;
    int b = (Color.blue(accent) + 24) / 4;
    return Color.rgb(r, g, b);
  }

  static String modeLabel(String mode) {
    return MODE_KSU.equals(mode) ? "KernelSU" : "Magisk";
  }

  static int modeAccent(String mode) {
    return MODE_KSU.equals(mode) ? C_KSU : C_MAGISK;
  }

  // ---------- device info ----------
  static String sysProp(String key, String def) {
    try {
      Class<?> c = Class.forName("android.os.SystemProperties");
      java.lang.reflect.Method m = c.getMethod("get", String.class, String.class);
      Object v = m.invoke(null, key, def);
      return v == null ? def : String.valueOf(v);
    } catch (Throwable t) { return def; }
  }

  static String readSmall(String path, int max) {
    StringBuilder sb = new StringBuilder();
    try {
      Reader r = new FileReader(path);
      char[] b = new char[4096];
      int n;
      while ((n = r.read(b)) > 0 && sb.length() < max) sb.append(b, 0, n);
      r.close();
    } catch (Throwable t) { }
    return sb.toString();
  }

  String emuiShort() {
    String e = sysProp("ro.build.version.emui", "");
    // EmotionUI_11.0.0 / EmotionUI 11.0.0 ...
    if (e.length() > 0) {
      String num = "";
      for (int k = 0; k < e.length(); k++) {
        char ch = e.charAt(k);
        if (ch >= '0' && ch <= '9') {
          int s = k;
          while (k + 1 < e.length() && ((e.charAt(k + 1) >= '0' && e.charAt(k + 1) <= '9') || e.charAt(k + 1) == '.')) k++;
          String seg = e.substring(s, k + 1);
          if (seg.indexOf('.') >= 0) { num = seg.substring(0, seg.indexOf('.')); break; }
        }
      }
      if (num.length() > 0) return "EMUI " + num;
      return e;
    }
    return "Android " + Build.VERSION.RELEASE;
  }

  String memTotalText() {
    String s = readSmall("/proc/meminfo", 2048);
    int i = s.indexOf("MemTotal:");
    if (i >= 0) {
      int j = s.indexOf('\n', i);
      String line = s.substring(i + 9, j < 0 ? s.length() : j).trim();
      String[] p = line.split("\\s+");
      try {
        long kb = Long.parseLong(p[0]);
        return String.format(java.util.Locale.US, "%.1f GB", kb / 1024.0 / 1024.0);
      } catch (Throwable t) { }
    }
    return "未知";
  }

  String kernelShort() {
    String v = System.getProperty("os.version", "");
    return v.length() == 0 ? "4.14.116" : v;
  }

  String kernelFullText() {
    String v = readSmall("/proc/version", 512).trim();
    if (v.startsWith("Linux version ")) v = v.substring(14);
    if (v.length() == 0) {
      // 未 root 时华为 SELinux 禁止读 /proc/version，回退到 JVM 属性
      String arch = System.getProperty("os.arch", "aarch64");
      return "Linux " + kernelShort() + " · " + arch;
    }
    int p = v.indexOf(" (");
    int q = v.lastIndexOf(") ");
    if (p > 0 && q > p) return v.substring(0, p) + " · " + v.substring(q + 2).trim();
    return v;
  }

  String uptimeText() {
    long min = SystemClock.elapsedRealtime() / 60000L;
    if (min < 60) return min + " 分钟";
    return (min / 60) + " 小时 " + (min % 60) + " 分钟";
  }

  String screenText() {
    try {
      DisplayMetrics dm = new DisplayMetrics();
      getWindowManager().getDefaultDisplay().getRealMetrics(dm);
      return dm.widthPixels + " × " + dm.heightPixels;
    } catch (Throwable t) { return "未知"; }
  }

  String abiText() {
    try {
      if (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0) return Build.SUPPORTED_ABIS[0];
    } catch (Throwable t) { }
    return "arm64-v8a";
  }

  void uiPost(Runnable r) { ui.post(r); }

  String trimLog(String s) {
    if (s == null) return "";
    if (s.length() > 60000) return s.substring(s.length() - 60000);
    return s;
  }

  void setLog(final String s) {
    persistUiLog(true, s);
    uiPost(new Runnable() { public void run() {
      logView.setText(s);
      scrollLogDown();
    }});
  }

  void appendLog(final String s) {
    persistUiLog(false, s);
    uiPost(new Runnable() { public void run() {
      logView.append(s);
      if (logView.getText().length() > 80000) {
        logView.setText(logView.getText().subSequence(10000, logView.getText().length()));
      }
      scrollLogDown();
    }});
  }

  synchronized void persistUiLog(boolean replace, String s) {
    if (s == null) return;
    try {
      File f = new File(getFilesDir(), "noh_ui.log");
      FileOutputStream fo = new FileOutputStream(f, !replace);
      fo.write(s.getBytes("UTF-8"));
      fo.close();
      if (f.length() > 400000) {
        String all = readFile(f);
        String cut = all.length() > 200000 ? all.substring(all.length() - 200000) : all;
        FileOutputStream fo2 = new FileOutputStream(f, false);
        fo2.write(cut.getBytes("UTF-8"));
        fo2.close();
      }
    } catch (Throwable t) { }
  }

  void scrollLogDown() {
    logScroll.post(new Runnable() { public void run() { logScroll.fullScroll(View.FOCUS_DOWN); }});
  }

  void setStatus(final String title, final String sub, final int dotColor, final boolean ok) {
    uiPost(new Runnable() { public void run() {
      statusTitle.setText(title);
      statusTitle.setTextColor(ok ? C_TEXT : C_TEXT);
      statusSub.setText(sub);
      GradientDrawable d = new GradientDrawable();
      d.setShape(GradientDrawable.OVAL);
      d.setColor(dotColor);
      statusDot.setBackground(d);
    }});
  }

  static String readFile(File f) {
    StringBuilder sb = new StringBuilder();
    try {
      Reader r = new FileReader(f);
      char[] b = new char[4096];
      int n;
      while ((n = r.read(b)) > 0) sb.append(b, 0, n);
      r.close();
    } catch (Throwable t) { }
    return sb.toString();
  }

  void copyAsset(String name, File dst, boolean executable) throws Exception {
    InputStream in = getAssets().open(name);
    FileOutputStream fo = new FileOutputStream(dst);
    byte[] buf = new byte[65536];
    int n;
    while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
    fo.close();
    in.close();
    dst.setReadable(true, false);
    if (executable) dst.setExecutable(true, false);
  }

  boolean probeSocket() {
    LocalSocket s = new LocalSocket();
    try {
      s.connect(new LocalSocketAddress(SOCK, LocalSocketAddress.Namespace.FILESYSTEM));
      s.close();
      return true;
    } catch (Throwable t) {
      try { s.close(); } catch (Throwable t2) { }
      return false;
    }
  }

  // send a command line to root daemon, return output (with __RC stripped)
  static String rootCmd(String command) throws Exception {
    LocalSocket s = new LocalSocket();
    s.connect(new LocalSocketAddress(SOCK, LocalSocketAddress.Namespace.FILESYSTEM));
    OutputStream os = s.getOutputStream();
    os.write((command + "\n").getBytes("UTF-8"));
    os.flush();
    try { s.shutdownOutput(); } catch (Throwable t) { }
    InputStream in = s.getInputStream();
    ByteArrayOutputStream bo = new ByteArrayOutputStream();
    byte[] buf = new byte[8192];
    int n;
    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
    s.close();
    String r = new String(bo.toByteArray(), "UTF-8");
    int idx = r.lastIndexOf("__RC=");
    if (idx >= 0) {
      int cut = idx;
      if (cut > 0 && r.charAt(cut - 1) == '\n') cut--;
      r = r.substring(0, cut);
    }
    return r;
  }

  class ModeCard {
    LinearLayout root;
    TextView title;
    TextView desc;
    TextView check;
    int accent;
  }

  ModeCard buildModeCard(String titleText, String descText, int accent, String tagText) {
    ModeCard mc = new ModeCard();
    mc.accent = accent;

    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(15), dp(14), dp(15), dp(13));
    box.setGravity(Gravity.START);
    box.setClickable(true);
    box.setFocusable(true);
    box.setElevation(dp(1));

    LinearLayout titleRow = new LinearLayout(this);
    titleRow.setOrientation(LinearLayout.HORIZONTAL);
    titleRow.setGravity(Gravity.CENTER_VERTICAL);
    box.addView(titleRow, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    mc.title = new TextView(this);
    mc.title.setText(titleText);
    mc.title.setTextColor(C_TEXT);
    mc.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
    mc.title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    mc.title.setSingleLine(true);
    mc.title.setEllipsize(android.text.TextUtils.TruncateAt.END);
    titleRow.addView(mc.title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    if (tagText != null && tagText.length() > 0) {
      TextView tag = new TextView(this);
      tag.setText(tagText);
      int tagColor = accent == C_MAGISK ? C_WARN : accent;
      tag.setTextColor(tagColor);
      tag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
      tag.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      tag.setGravity(Gravity.CENTER);
      tag.setPadding(dp(7), dp(2), dp(7), dp(2));
      GradientDrawable td = new GradientDrawable();
      td.setShape(GradientDrawable.RECTANGLE);
      td.setCornerRadius(dp(20));
      td.setColor(alphaColor(tagColor, 40));
      td.setStroke(Math.max(1, dp(1.0f)), tagColor);
      tag.setBackground(td);
      LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      tagLp.leftMargin = dp(4);
      titleRow.addView(tag, tagLp);
    }

    mc.desc = new TextView(this);
    mc.desc.setText(descText);
    mc.desc.setTextColor(C_MUTED);
    mc.desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    mc.desc.setLineSpacing(dp(2), 1.0f);
    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    dlp.topMargin = dp(8);
    box.addView(mc.desc, dlp);

    mc.check = new TextView(this);
    mc.check.setText("● 已选择");
    mc.check.setTextColor(accent);
    mc.check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    mc.check.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    clp.topMargin = dp(10);
    box.addView(mc.check, clp);

    mc.root = box;
    return mc;
  }

  // ---------- ui ----------
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().setStatusBarColor(C_BG);
    getWindow().setNavigationBarColor(C_NAV);
    try {
      getWindow().getDecorView().setSystemUiVisibility(
          View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    } catch (Throwable t) { }

    SharedPreferences sp = getSharedPreferences("noh", MODE_PRIVATE);
    selectedMode = sp.getString("mode", MODE_KSU);
    if (!MODE_KSU.equals(selectedMode) && !MODE_MAGISK.equals(selectedMode)) selectedMode = MODE_KSU;

    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setBackgroundColor(C_BG);

    // ===== Material top app bar =====
    LinearLayout topBar = new LinearLayout(this);
    topBar.setOrientation(LinearLayout.VERTICAL);
    topBar.setPadding(dp(20), dp(14), dp(20), dp(6));

    TextView title = new TextView(this);
    title.setText("NOH Root");
    title.setTextColor(C_TEXT);
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    title.setLetterSpacing(0.01f);
    topBar.addView(title);

    LinearLayout infoRow = new LinearLayout(this);
    infoRow.setOrientation(LinearLayout.HORIZONTAL);
    infoRow.setGravity(Gravity.CENTER_VERTICAL);
    infoRow.setPadding(dp(6), dp(5), dp(6), dp(5));
    infoRow.setClickable(true);
    infoRow.setFocusable(true);
    infoRow.setBackground(ripple(roundRect(0x00000000, 10, 0, 0), 0x1F000000));
    LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    infoLp.topMargin = dp(2);
    infoLp.leftMargin = -dp(6);
    topBar.addView(infoRow, infoLp);

    headerInfoLine = new TextView(this);
    headerInfoLine.setText("Kirin 9000 · " + Build.MODEL + " · " + emuiShort() + " · " + kernelShort());
    headerInfoLine.setTextColor(C_MUTED);
    headerInfoLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    headerInfoLine.setSingleLine(true);
    headerInfoLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
    infoRow.addView(headerInfoLine, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    headerChevron = new TextView(this);
    headerChevron.setText("详情 ▾");
    headerChevron.setTextColor(C_PRIMARY);
    headerChevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    headerChevron.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    headerChevron.setPadding(dp(8), dp(2), dp(2), dp(2));
    infoRow.addView(headerChevron);
    infoRow.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { toggleHeaderDetail(); }
    });

    headerDetail = new LinearLayout(this);
    headerDetail.setOrientation(LinearLayout.VERTICAL);
    headerDetail.setPadding(dp(14), dp(10), dp(14), dp(11));
    headerDetail.setBackground(roundRect(C_CARD, 16, C_STROKE, 1.0f));
    headerDetail.setVisibility(View.GONE);
    LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    hdLp.topMargin = dp(8);
    topBar.addView(headerDetail, hdLp);
    root.addView(topBar);

    // ===== 内容区：主页 / 运行日志 两页 =====
    FrameLayout content = new FrameLayout(this);
    LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    root.addView(content, contentLp);

    // ----- 主页（可上下滑动）-----
    rootScroll = new ScrollView(this);
    rootScroll.setFillViewport(true);
    rootScroll.setVerticalScrollBarEnabled(true);
    rootScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

    LinearLayout rootContent = new LinearLayout(this);
    rootContent.setOrientation(LinearLayout.VERTICAL);
    rootContent.setPadding(dp(16), dp(6), dp(16), dp(24));
    rootScroll.addView(rootContent, new ScrollView.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    // 状态卡
    LinearLayout statusCard = new LinearLayout(this);
    statusCard.setOrientation(LinearLayout.HORIZONTAL);
    statusCard.setGravity(Gravity.CENTER_VERTICAL);
    statusCard.setPadding(dp(16), dp(14), dp(12), dp(14));
    statusCard.setBackground(roundRect(C_CARD, 20, C_STROKE, 1.0f));
    statusCard.setElevation(dp(1));
    rootContent.addView(statusCard, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    statusDot = new View(this);
    GradientDrawable dotBg = new GradientDrawable();
    dotBg.setShape(GradientDrawable.OVAL);
    dotBg.setColor(C_MUTED);
    statusDot.setBackground(dotBg);
    statusCard.addView(statusDot, new LinearLayout.LayoutParams(dp(11), dp(11)));

    LinearLayout statusTexts = new LinearLayout(this);
    statusTexts.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    stLp.leftMargin = dp(12);
    statusCard.addView(statusTexts, stLp);

    statusTitle = new TextView(this);
    statusTitle.setText("检测中...");
    statusTitle.setTextColor(C_TEXT);
    statusTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
    statusTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    statusTexts.addView(statusTitle);

    statusSub = new TextView(this);
    statusSub.setText("正在检查本次开机的 root 状态");
    statusSub.setTextColor(C_MUTED);
    statusSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    LinearLayout.LayoutParams stSubLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    stSubLp.topMargin = dp(3);
    statusTexts.addView(statusSub, stSubLp);

    btnReboot = new TextView(this);
    btnReboot.setText("重启手机");
    btnReboot.setTextColor(C_TEXT);
    btnReboot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
    btnReboot.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    btnReboot.setGravity(Gravity.CENTER);
    btnReboot.setSingleLine(true);
    btnReboot.setMinWidth(dp(60));
    btnReboot.setPadding(dp(8), dp(7), dp(8), dp(7));
    btnReboot.setBackground(ripple(roundRect(C_SURFACE2, 16, C_STROKE, 1.0f), 0x1F000000));
    btnReboot.setVisibility(View.GONE);

    btnSoftReboot = new TextView(this);
    btnSoftReboot.setText("软重启");
    btnSoftReboot.setTextColor(C_TEXT);
    btnSoftReboot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
    btnSoftReboot.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    btnSoftReboot.setGravity(Gravity.CENTER);
    btnSoftReboot.setSingleLine(true);
    btnSoftReboot.setMinWidth(dp(60));
    btnSoftReboot.setPadding(dp(8), dp(7), dp(8), dp(7));
    btnSoftReboot.setBackground(ripple(roundRect(alphaColor(C_PRIMARY, 36), 16, C_PRIMARY, 1.0f), 0x1F000000));
    btnSoftReboot.setVisibility(View.GONE);

    LinearLayout actionCol = new LinearLayout(this);
    actionCol.setOrientation(LinearLayout.VERTICAL);
    actionCol.setGravity(Gravity.CENTER);
    actionCol.addView(btnReboot, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    srLp.topMargin = dp(5);
    actionCol.addView(btnSoftReboot, srLp);
    LinearLayout.LayoutParams acLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    acLp.leftMargin = dp(6);
    statusCard.addView(actionCol, acLp);

    // 模式区标题
    TextView modeLabel = new TextView(this);
    modeLabel.setText("选择模式");
    modeLabel.setTextColor(C_MUTED);
    modeLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    modeLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    modeLabel.setLetterSpacing(0.08f);
    LinearLayout.LayoutParams mlLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    mlLp.topMargin = dp(20);
    mlLp.leftMargin = dp(4);
    rootContent.addView(modeLabel, mlLp);

    LinearLayout modeRow = new LinearLayout(this);
    modeRow.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    rowLp.topMargin = dp(10);
    rootContent.addView(modeRow, rowLp);

    cardMagisk = buildModeCard("Magisk 模式", "全局 su · OverlayFS 挂载\n无模块/授权 · 成功率低", C_MAGISK, "不完善");
    LinearLayout.LayoutParams cmLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    cmLp.rightMargin = dp(6);
    modeRow.addView(cardMagisk.root, cmLp);

    cardKsu = buildModeCard("KernelSU 模式", "内核 LKM 模块 + 管理器\n源码编译 .ko · 签名加载", C_KSU, "推荐");
    LinearLayout.LayoutParams ckLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    ckLp.leftMargin = dp(6);
    modeRow.addView(cardKsu.root, ckLp);

    // 风险提示
    TextView warn = new TextView(this);
    warn.setText("⚠ 注意：触发阶段有概率失败，失败时内核崩溃、手机会自动重启。重启完成后重新打开 App 再点启动即可（所选模式会记住）；同一开机只需成功一次，成功后请勿关闭本 App。");
    warn.setTextColor(C_WARN);
    warn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    warn.setLineSpacing(dp(2), 1.0f);
    warn.setPadding(dp(14), dp(11), dp(14), dp(11));
    warn.setBackground(roundRect(C_WARN_BG, 14, C_WARN_ST, 1.0f));
    LinearLayout.LayoutParams warnLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    warnLp.topMargin = dp(14);
    rootContent.addView(warn, warnLp);

    // 启动按钮（Material 药丸按钮）
    btnStart = new Button(this);
    btnStart.setAllCaps(false);
    btnStart.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    btnStart.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    btnStart.setTextColor(Color.WHITE);
    btnStart.setMinHeight(0);
    btnStart.setMinimumHeight(0);
    btnStart.setMinWidth(0);
    btnStart.setMinimumWidth(0);
    btnStart.setPadding(dp(16), dp(15), dp(16), dp(15));
    btnStart.setStateListAnimator(null);
    btnStart.setElevation(dp(2));
    LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    startLp.topMargin = dp(16);
    rootContent.addView(btnStart, startLp);

    // 打开 KernelSU 管理器
    btnManager = new Button(this);
    btnManager.setAllCaps(false);
    btnManager.setText("打开 KernelSU 管理器");
    btnManager.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    btnManager.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    btnManager.setTextColor(C_TEXT);
    btnManager.setMinHeight(0);
    btnManager.setMinimumHeight(0);
    btnManager.setMinWidth(0);
    btnManager.setMinimumWidth(0);
    btnManager.setPadding(dp(14), dp(12), dp(14), dp(12));
    btnManager.setStateListAnimator(null);
    btnManager.setBackground(ripple(roundRect(alphaColor(C_PRIMARY, 30), 20, C_PRIMARY, 1.0f), 0x1F000000));
    LinearLayout.LayoutParams bmLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    bmLp.topMargin = dp(10);
    btnManager.setVisibility(View.GONE);
    rootContent.addView(btnManager, bmLp);

    // 命令卡片
    cmdCard = new LinearLayout(this);
    cmdCard.setOrientation(LinearLayout.HORIZONTAL);
    cmdCard.setGravity(Gravity.CENTER_VERTICAL);
    cmdCard.setPadding(dp(10), dp(10), dp(10), dp(10));
    cmdCard.setBackground(roundRect(C_CARD, 20, C_STROKE, 1.0f));
    cmdCard.setElevation(dp(1));
    cmdCard.setVisibility(View.GONE);
    // 命令输入栏放到「运行日志」页底部（见下方 logPage）

    input = new EditText(this);
    input.setHint("以 root 执行命令，例如 id");
    input.setHintTextColor(0xFF6F819A);
    input.setTextColor(C_TEXT);
    input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    input.setSingleLine(true);
    input.setImeOptions(EditorInfo.IME_ACTION_GO);
    input.setBackground(roundRect(C_INPUT, 14, C_STROKE, 1.0f));
    input.setPadding(dp(14), dp(11), dp(14), dp(11));
    input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
      public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
        if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
            || (event != null && event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER && event.getAction() == android.view.KeyEvent.ACTION_DOWN)) {
          if (!commandBusy) runCommand(input.getText().toString());
          return true;
        }
        return false;
      }
    });
    cmdCard.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    btnRun = new Button(this);
    btnRun.setAllCaps(false);
    btnRun.setText("执行");
    btnRun.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    btnRun.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    btnRun.setTextColor(Color.WHITE);
    btnRun.setMinHeight(0);
    btnRun.setMinimumHeight(0);
    btnRun.setMinWidth(0);
    btnRun.setMinimumWidth(0);
    btnRun.setStateListAnimator(null);
    btnRun.setPadding(dp(18), dp(11), dp(18), dp(11));
    btnRun.setBackground(ripple(roundRect(C_PRIMARY, 16, 0, 0), 0x44FFFFFF));
    LinearLayout.LayoutParams runLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    runLp.leftMargin = dp(8);
    cmdCard.addView(btnRun, runLp);

    content.addView(rootScroll, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

    // ----- 运行日志页 -----
    logPage = new LinearLayout(this);
    logPage.setOrientation(LinearLayout.VERTICAL);
    logPage.setPadding(dp(16), dp(6), dp(16), dp(16));
    logPage.setVisibility(View.GONE);

    logCard = new LinearLayout(this);
    logCard.setOrientation(LinearLayout.VERTICAL);
    logCard.setPadding(dp(14), dp(12), dp(14), dp(14));
    logCard.setBackground(roundRect(C_CARD, 20, C_STROKE, 1.0f));
    logCard.setElevation(dp(1));
    logPage.addView(logCard, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

    LinearLayout logHeader = new LinearLayout(this);
    logHeader.setOrientation(LinearLayout.HORIZONTAL);
    logHeader.setGravity(Gravity.CENTER_VERTICAL);
    logCard.addView(logHeader, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    TextView logTitle = new TextView(this);
    logTitle.setText("运行日志");
    logTitle.setTextColor(C_TEXT);
    logTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
    logTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    logHeader.addView(logTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    clearBtn = new TextView(this);
    clearBtn.setText("清空");
    clearBtn.setTextColor(C_TEXT);
    clearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    clearBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    clearBtn.setGravity(Gravity.CENTER);
    clearBtn.setPadding(dp(12), dp(8), dp(12), dp(8));
    clearBtn.setBackground(ripple(roundRect(C_SURFACE2, 16, C_STROKE, 1.0f), 0x1F000000));
    clearBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { setLog(""); }
    });
    logHeader.addView(clearBtn);

    exportBtn = new TextView(this);
    exportBtn.setText("导出日志");
    exportBtn.setTextColor(Color.WHITE);
    exportBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    exportBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    exportBtn.setGravity(Gravity.CENTER);
    exportBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
    exportBtn.setBackground(ripple(roundRect(C_PRIMARY, 16, 0, 0), 0x44FFFFFF));
    exportBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { startExportLog(); }
    });
    LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    exLp.leftMargin = dp(8);
    logHeader.addView(exportBtn, exLp);

    logScroll = new ScrollView(this);
    logScroll.setBackground(roundRect(C_TERM_BG, 14, C_STROKE, 1.0f));
    logScroll.setPadding(dp(12), dp(10), dp(12), dp(10));
    logScroll.setVerticalScrollBarEnabled(true);
    LinearLayout.LayoutParams lsLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    lsLp.topMargin = dp(12);
    logCard.addView(logScroll, lsLp);

    logView = new TextView(this);
    logView.setTextColor(C_TERM_TX);
    logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    logView.setTypeface(Typeface.MONOSPACE);
    logView.setTextIsSelectable(true);
    logView.setLineSpacing(dp(1.5f), 1.08f);
    String prevLog = readFile(new File(getFilesDir(), "noh_ui.log"));
    logView.setText(prevLog.length() > 0 ? trimLog(prevLog) : "等待选择模式并启动…\n");
    logScroll.addView(logView);
    LinearLayout.LayoutParams logCmdLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    logCmdLp.topMargin = dp(12);
    logPage.addView(cmdCard, logCmdLp);
    content.addView(logPage, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

    // ===== Material 底部导航栏 =====
    LinearLayout bottomWrap = new LinearLayout(this);
    bottomWrap.setOrientation(LinearLayout.VERTICAL);
    bottomWrap.setBackgroundColor(C_NAV);
    bottomWrap.setElevation(dp(8));

    View divider = new View(this);
    divider.setBackgroundColor(C_DIVIDER);
    bottomWrap.addView(divider, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.5f))));

    LinearLayout bottomBar = new LinearLayout(this);
    bottomBar.setOrientation(LinearLayout.HORIZONTAL);
    bottomBar.setGravity(Gravity.CENTER);
    bottomBar.setPadding(dp(8), dp(6), dp(8), dp(6));
    bottomWrap.addView(bottomBar, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    navRoot = buildNavItem(drawableId("ic_home"), "主页");
    navLog = buildNavItem(drawableId("ic_log"), "运行日志");
    bottomBar.addView(navRoot.item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    bottomBar.addView(navLog.item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    navRoot.item.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { showPage("root"); }
    });
    navLog.item.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { showPage("log"); }
    });
    root.addView(bottomWrap);

    setContentView(root);

    // listeners
    cardMagisk.root.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { selectMode(MODE_MAGISK); }
    });
    cardKsu.root.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { selectMode(MODE_KSU); }
    });
    btnStart.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { if (!busy && !rooted) startSelectedMode(); }
    });
    btnRun.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { if (!commandBusy) runCommand(input.getText().toString()); }
    });
    btnReboot.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { confirmReboot(); }
    });
    btnSoftReboot.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { confirmSoftReboot(); }
    });
    btnManager.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { openManager(); }
    });

    applyModeStyle();
    showPage("root");
    refreshState();
  }

  int drawableId(String name) {
    try { return getResources().getIdentifier(name, "drawable", getPackageName()); }
    catch (Throwable t) { return 0; }
  }

  class NavItem {
    LinearLayout item;
    FrameLayout pill;
    ImageView icon;
    TextView label;
  }

  NavItem buildNavItem(int iconRes, String labelText) {
    NavItem ni = new NavItem();
    LinearLayout item = new LinearLayout(this);
    item.setOrientation(LinearLayout.VERTICAL);
    item.setGravity(Gravity.CENTER);
    item.setPadding(dp(4), dp(3), dp(4), dp(2));
    item.setClickable(true);
    item.setFocusable(true);
    item.setContentDescription(labelText);
    item.setBackground(ripple(roundRect(0x00000000, 16, 0, 0), 0x1F000000));

    ni.pill = new FrameLayout(this);
    item.addView(ni.pill, new LinearLayout.LayoutParams(dp(64), dp(30)));

    ni.icon = new ImageView(this);
    ni.icon.setImageResource(iconRes);
    ni.pill.addView(ni.icon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));

    ni.label = new TextView(this);
    ni.label.setText(labelText);
    ni.label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    ni.label.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    tlp.topMargin = dp(2);
    item.addView(ni.label, tlp);

    ni.item = item;
    return ni;
  }

  void styleNavItem(NavItem ni, boolean active, int accent) {
    ni.pill.setBackground(active ? roundRect(alphaColor(accent, 58), 15, 0, 0)
        : roundRect(0x00000000, 15, 0, 0));
    ni.icon.setColorFilter(active ? accent : C_MUTED);
    ni.label.setTextColor(active ? C_TEXT : C_MUTED);
    ni.label.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
  }

  void showPage(String page) {
    boolean rootP = !"log".equals(page);
    currentPage = rootP ? "root" : "log";
    rootScroll.setVisibility(rootP ? View.VISIBLE : View.GONE);
    logPage.setVisibility(rootP ? View.GONE : View.VISIBLE);
    styleNavItem(navRoot, rootP, C_PRIMARY);
    styleNavItem(navLog, !rootP, C_PRIMARY);
    if (!rootP) scrollLogDown();
  }

  void startExportLog() {
    if (exporting) return;
    exporting = true;
    exportBtn.setEnabled(false);
    exportBtn.setAlpha(0.6f);
    exportBtn.setText("正在收集…");
    final String uiSnap = logView.getText().toString();
    final String stamp = new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date());
    new Thread(new Runnable() { public void run() {
      File outFile = null;
      String mime = "application/gzip";
      String note = "";
      try {
        if (probeSocket()) {
          File script = new File(getFilesDir(), "noh_softreboot_log.sh");
          copyAsset("noh_softreboot_log.sh", script, true);
          String out = rootCmd("sh " + shellQuote(script.getAbsolutePath()) + " 2>&1");
          String tmp = null;
          if (out != null) {
            String[] lines = out.split("\\r?\\n");
            for (int i = 0; i < lines.length; i++) {
              if (lines[i].startsWith("LOG_TMP=")) tmp = lines[i].substring(8).trim();
            }
          }
          if (tmp != null && tmp.length() > 0) {
            File dest = new File(getFilesDir(), "noh_log_" + stamp + ".tgz");
            rootCmd("cp " + shellQuote(tmp) + " " + shellQuote(dest.getAbsolutePath())
                + " && chmod 644 " + shellQuote(dest.getAbsolutePath()) + " && echo EXPORT_COPY_OK");
            if (dest.exists() && dest.length() > 100) outFile = dest;
            else note = "复制日志包失败";
          } else {
            note = "采集脚本未返回日志路径";
          }
        } else {
          note = "root 服务未运行";
        }
      } catch (Throwable t) { note = String.valueOf(t); }
      if (outFile == null) {
        try {
          File txt = new File(getFilesDir(), "noh_log_" + stamp + ".txt");
          StringBuilder sb = new StringBuilder();
          sb.append("=== NOH Root 日志（文本兜底）===\n");
          sb.append("时间: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date())).append("\n");
          sb.append("设备: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
          sb.append("系统: Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
          sb.append("App: 3.9 (12)\n");
          sb.append("root 状态: ").append(rooted ? "已Root (" + activeMode + ")" : "未Root").append("\n");
          sb.append("采集备注: ").append(note.length() == 0 ? "root 日志采集失败" : note).append("\n\n");
          sb.append("===== 运行日志 =====\n").append(uiSnap).append("\n");
          String agent = readFile(new File(getFilesDir(), "noh_agent.log"));
          if (agent.length() > 0) sb.append("\n===== noh_agent.log =====\n").append(trimLog(agent)).append("\n");
          FileOutputStream fo = new FileOutputStream(txt);
          fo.write(sb.toString().getBytes("UTF-8"));
          fo.close();
          outFile = txt;
          mime = "text/plain";
        } catch (Throwable t) { note = note + " / " + t; }
      }
      final File f = outFile;
      final String fm = mime;
      final String fe = note;
      uiPost(new Runnable() { public void run() {
        exporting = false;
        exportBtn.setEnabled(true);
        exportBtn.setAlpha(1.0f);
        exportBtn.setText("导出日志");
        if (f == null || !f.exists()) {
          Toast.makeText(MainActivity.this, "日志收集失败: " + fe, Toast.LENGTH_LONG).show();
          return;
        }
        pendingExportFile = f;
        pendingExportMime = fm;
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType(fm);
        it.putExtra(Intent.EXTRA_TITLE, f.getName());
        try {
          startActivityForResult(it, REQ_EXPORT);
        } catch (Throwable t) {
          Toast.makeText(MainActivity.this, "无法打开文件管理器: " + t, Toast.LENGTH_LONG).show();
        }
      }});
    }}).start();
  }

  void toggleHeaderDetail() {
    detailOpen = !detailOpen;
    if (detailOpen) {
      headerDetail.removeAllViews();
      fillHeaderDetail();
      headerChevron.setText("收起 ▴");
      headerDetail.setVisibility(View.VISIBLE);
    } else {
      headerChevron.setText("详情 ▾");
      headerDetail.setVisibility(View.GONE);
    }
  }

  void addDetailRow(String label, String value) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setPadding(0, dp(3), 0, dp(3));
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    headerDetail.addView(row, rlp);

    TextView l = new TextView(this);
    l.setText(label);
    l.setTextColor(C_MUTED);
    l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    row.addView(l, new LinearLayout.LayoutParams(dp(50), ViewGroup.LayoutParams.WRAP_CONTENT));

    TextView v = new TextView(this);
    v.setText(value == null ? "未知" : value);
    v.setTextColor(C_TEXT);
    v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    v.setTextIsSelectable(true);
    row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
  }

  void fillHeaderDetail() {
    String mfr = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
    String model = Build.MODEL == null ? "未知" : Build.MODEL;
    String dev = Build.DEVICE == null ? "" : Build.DEVICE;
    String modelLine = model + (dev.length() > 0 && !dev.equals(model) ? "（" + dev + "）" : "")
        + (mfr.length() > 0 ? " · " + mfr : "");
    String sysLine = emuiShort() + " · Android " + Build.VERSION.RELEASE + " · SDK " + Build.VERSION.SDK_INT;
    String patch = Build.VERSION.SECURITY_PATCH == null ? "未知" : Build.VERSION.SECURITY_PATCH;
    String disp = Build.DISPLAY == null ? "未知" : Build.DISPLAY;
    if (disp.startsWith(model + " ")) disp = disp.substring(model.length() + 1);

    addDetailRow("机型", modelLine);
    addDetailRow("系统", sysLine);
    addDetailRow("版本", disp + " · 补丁 " + patch);
    addDetailRow("内核", kernelFullText());
  }

  void selectMode(String mode) {
    if (busy || rooted) return;
    if (mode.equals(selectedMode)) return;
    if (MODE_MAGISK.equals(mode)) {
      showMagiskWarning();
      return;
    }
    applySelection(mode);
  }

  void applySelection(String mode) {
    selectedMode = mode;
    getSharedPreferences("noh", MODE_PRIVATE).edit().putString("mode", selectedMode).apply();
    applyModeStyle();
  }

  void showMagiskWarning() {
    new AlertDialog.Builder(this)
        .setTitle("建议使用 KernelSU 模式")
        .setMessage(MAGISK_WARN_TEXT)
        .setNegativeButton("改用 KernelSU", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) { applySelection(MODE_KSU); }
        })
        .setPositiveButton("坚持使用 Magisk", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) { applySelection(MODE_MAGISK); }
        })
        .show();
  }

  void applyModeStyle() {
    final boolean mag = MODE_MAGISK.equals(selectedMode);
    final boolean ksu = !mag;

    cardMagisk.check.setVisibility(mag ? View.VISIBLE : View.INVISIBLE);
    cardKsu.check.setVisibility(ksu ? View.VISIBLE : View.INVISIBLE);
    cardMagisk.root.setBackground(ripple(roundRect(
        mag ? C_CARD_SEL_M : C_CARD, 20, mag ? C_MAGISK : C_STROKE, mag ? 1.8f : 1.0f), 0x1F000000));
    cardKsu.root.setBackground(ripple(roundRect(
        ksu ? C_CARD_SEL_K : C_CARD, 20, ksu ? C_KSU : C_STROKE, ksu ? 1.8f : 1.0f), 0x1F000000));
    float unlockAlpha = (busy || rooted) ? 0.55f : 1.0f;
    cardMagisk.root.setAlpha(unlockAlpha);
    cardKsu.root.setAlpha(unlockAlpha);

    if (rooted) {
      // 已 Root 时顶部状态卡已显示「已 Root · X 模式 ✓」，隐藏下方重复的启动按钮
      btnStart.setVisibility(View.GONE);
      btnStart.setEnabled(false);
    } else if (busy) {
      btnStart.setVisibility(View.VISIBLE);
      btnStart.setText("正在执行，请稍候…");
      btnStart.setEnabled(false);
      btnStart.setAlpha(0.75f);
      int ac = modeAccent(selectedMode);
      btnStart.setBackground(gradient(blendColor(ac), blendColor(ac), 26));
    } else {
      btnStart.setVisibility(View.VISIBLE);
      btnStart.setText("一键启动 " + modeLabel(selectedMode) + " 模式");
      btnStart.setEnabled(true);
      btnStart.setAlpha(1.0f);
      if (mag) btnStart.setBackground(ripple(gradient(0xFF1E9E62, C_MAGISK, 26), 0x44FFFFFF));
      else btnStart.setBackground(ripple(gradient(0xFF3E6FE0, C_KSU, 26), 0x44FFFFFF));
    }
  }

  void refreshState() {
    new Thread(new Runnable() { public void run() {
      final boolean up = probeSocket();
      String mode = "";
      boolean magiskSuReady = false;
      if (up) {
        try {
          String m = rootCmd("cat /proc/modules 2>/dev/null | grep -c kernelsu_noh");
          if (m != null && m.trim().startsWith("1")) mode = MODE_KSU;
          else mode = MODE_MAGISK;
          if (MODE_MAGISK.equals(mode)) {
            try {
              String sv = rootCmd("/system/bin/su -v 2>&1");
              if (sv != null && sv.contains("NOH-Magisk")) magiskSuReady = true;
            } catch (Throwable t2) { }
          }
        } catch (Throwable t) { mode = MODE_MAGISK; }
      }
      final String fm = mode;
      final boolean fSuReady = magiskSuReady;
      uiPost(new Runnable() { public void run() {
        if (up) {
          rooted = true;
          activeMode = fm;
          if (!fm.equals(selectedMode)) {
            selectedMode = fm;
            getSharedPreferences("noh", MODE_PRIVATE).edit().putString("mode", selectedMode).apply();
          }
          int ac = modeAccent(fm);
          setStatus("已 Root · " + modeLabel(fm) + " 模式 ✓",
              MODE_KSU.equals(fm) ? "内核模块 kernelsu_noh 已加载 · 命令服务在线"
                                 : (fSuReady ? "全局 su 与 overlayfs 已就绪 · 命令服务在线"
                                             : "命令服务在线（未检测到 /system/bin/su overlay，可重新启动 Magisk 模式）"),
              ac, true);
          cardMagisk.root.setClickable(false);
          cardKsu.root.setClickable(false);
          applyModeStyle();
          cmdCard.setVisibility(View.VISIBLE);
          btnReboot.setVisibility(View.VISIBLE);
          btnSoftReboot.setVisibility(MODE_KSU.equals(fm) ? View.VISIBLE : View.GONE);
          btnManager.setVisibility(MODE_KSU.equals(fm) ? View.VISIBLE : View.GONE);
          if (!announced) {
            announced = true;
            appendLog("[已检测到本次开机已激活 " + modeLabel(fm) + " 模式]\n");
          }
        } else {
          rooted = false;
          activeMode = "";
          setStatus("未 Root", "推荐 KernelSU 模式，点击按钮开始 · 重启后自动恢复原样", C_MUTED, false);
          cardMagisk.root.setClickable(true);
          cardKsu.root.setClickable(true);
          applyModeStyle();
          cmdCard.setVisibility(View.GONE);
          btnReboot.setVisibility(View.GONE);
          btnSoftReboot.setVisibility(View.GONE);
          btnManager.setVisibility(View.GONE);
        }
      }});
    }}).start();
  }

  void confirmSoftReboot() {
    new AlertDialog.Builder(this)
        .setTitle("软重启？")
        .setMessage("仅重启安卓系统界面（zygote）并重新加载 /data/adb/modules 里的 KernelSU 模块：\n"
            + "• 新安装/更新的模块会生效（Zygisk Next、LSPosed、Device Faker 等）\n"
            + "• 内核模块 kernelsu_noh 与 root 服务保留，不需要重新触发利用链\n"
            + "• 期间本 App 会被系统关闭，完成后重新打开即可")
        .setNegativeButton("取消", null)
        .setPositiveButton("软重启", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) {
            setStatus("正在软重启...", "重新加载模块并重启系统界面，请稍候", C_WARN, false);
            new Thread(new Runnable() { public void run() {
              try {
                File dir = getFilesDir();
                File modSh = new File(dir, "noh_ksu_modules.sh");
                copyAsset("noh_ksu_modules.sh", modSh, true);
                String cmd = "( sh " + shellQuote(modSh.getAbsolutePath())
                    + " </dev/null >/data/local/tmp/.ksumod.out 2>&1 ) </dev/null >/dev/null 2>&1 & echo SOFT_REBOOT_SCHEDULED";
                final String out = rootCmd(cmd);
                uiPost(new Runnable() { public void run() {
                  Toast.makeText(MainActivity.this, "正在软重启系统界面，完成后请重新打开本 App", Toast.LENGTH_LONG).show();
                  appendLog("[软重启] 已调度模块重新加载 + zygote 重启（" + out.trim() + "）；App 会被系统关闭，请稍后重新打开。\n");
                }});
              } catch (Throwable t) {
                uiPost(new Runnable() { public void run() {
                  Toast.makeText(MainActivity.this, "软重启失败: " + t, Toast.LENGTH_SHORT).show();
                }});
              }
            }}).start();
          }
        })
        .show();
  }

  void confirmReboot() {
    new AlertDialog.Builder(this)
        .setTitle("重启手机？")
        .setMessage("重启后会清除本次的临时 root，可重新选择 KernelSU（推荐）或 Magisk 模式。")
        .setNegativeButton("取消", null)
        .setPositiveButton("重启", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int w) {
            new Thread(new Runnable() { public void run() {
              try {
                rootCmd("reboot");
              } catch (Throwable t) {
                uiPost(new Runnable() { public void run() {
                  Toast.makeText(MainActivity.this, "重启失败: " + t, Toast.LENGTH_SHORT).show();
                }});
              }
            }}).start();
            setStatus("正在重启手机...", "请稍候，约 40-60 秒后恢复", C_RED, false);
          }
        })
        .show();
  }

  void openManager() {
    try {
      Intent it = getPackageManager().getLaunchIntentForPackage("me.weishu.kernelsu");
      if (it == null) {
        Toast.makeText(this, "未安装 KernelSU 管理器", Toast.LENGTH_SHORT).show();
        return;
      }
      it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      startActivity(it);
    } catch (Throwable t) {
      Toast.makeText(this, "打开失败: " + t, Toast.LENGTH_SHORT).show();
    }
  }

  void runCommand(final String cmd) {
    final String c = cmd == null ? "" : cmd.trim();
    if (c.length() == 0) return;
    commandBusy = true;
    appendLog("\n$ " + c + "\n");
    new Thread(new Runnable() { public void run() {
      try {
        String r = rootCmd(c);
        appendLog(r + "\n");
      } catch (Throwable t) {
        appendLog("[执行失败] " + t + "\n（请确认 root 服务仍在运行）\n");
      }
      commandBusy = false;
    }}).start();
  }

  void startSelectedMode() {
    if (busy || rooted) return;
    busy = true;
    final String mode = selectedMode;
    final boolean ksu = MODE_KSU.equals(mode);
    final int accent = modeAccent(mode);

    setLog("");
    appendLog("=== 准备启动 " + modeLabel(mode) + " 模式 ===\n");
    applyModeStyle();
    setStatus("准备中...", "正在复制程序与资源", C_MUTED, false);

    new Thread(new Runnable() { public void run() {
      String failReason = null;
      boolean needZygoteRestart = false;
      try {
        File dir = getFilesDir();
        File agent = new File(dir, "noh_agent");
        copyAsset("noh_agent", agent, true);
        File logf = new File(dir, "noh_agent.log");
        if (logf.exists()) logf.delete();

        ProcessBuilder pb = new ProcessBuilder(agent.getAbsolutePath(), logf.getAbsolutePath());
        pb.redirectErrorStream(true);
        pb.environment().put("NOH_APP", "1");
        File ko = null, cert = null;
        if (ksu) {
          ko = new File(dir, "kernelsu_noh.ko");
          cert = new File(dir, "ksu_noh_cert.der");
          copyAsset("kernelsu_noh.ko", ko, false);
          copyAsset("ksu_noh_cert.der", cert, false);
          pb.environment().put("NOH_KSU", "1");
          pb.environment().put("NOH_KSU_KO", ko.getAbsolutePath());
          pb.environment().put("NOH_KSU_CERT", cert.getAbsolutePath());
        }
        Log.i("NOHROOT", "starting agent mode=" + mode + " " + agent.getAbsolutePath());
        final Process p = pb.start();
        new Thread(new Runnable() { public void run() {
          try {
            InputStream in = p.getInputStream();
            byte[] b = new byte[4096];
            while (in.read(b) >= 0) { }
          } catch (Throwable t) { }
        }}).start();

        boolean ok = false;
        String lastStage = "";
        long lastLen = -1;
        long t0 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t0 < 180000) {
          Thread.sleep(1200);
          String log = readFile(logf);
          if (log.length() != lastLen) {
            lastLen = log.length();
            final String snap = trimLog(log);
            uiPost(new Runnable() { public void run() { setLog(snap); }});
          }
          String st = null;
          if (log.contains("leaked mm_struct")) st = "已泄漏内核地址";
          if (log.contains("HIJACKED")) st = "已拿到内核读写";
          if (log.contains("PERM_ARMED")) st = "SELinux 已放行";
          if (ksu && log.contains("NOH_KSU_LOADED")) st = "KernelSU 模块已加载";
          if (log.contains("NOH_ROOT_READY")) {
            if (ksu) {
              if (log.contains("NOH_KSU_LOADED")) { ok = true; break; }
              failReason = "KernelSU 模块加载失败（见日志 ksu: 行）";
              break;
            } else {
              ok = true;
              break;
            }
          }
          if (ksu && log.contains("NOH_KSU_LOAD_FAIL")) {
            failReason = "KernelSU 模块加载失败（NOH_KSU_LOAD_FAIL）";
            break;
          }
          if (log.contains("KASLR slide leak failed") || log.contains("prepare_kernel_page failed")
              || log.contains("stage5 FAIL") || log.contains("stage5 end")) {
            failReason = "利用链未命中";
            break;
          }
          if (!p.isAlive() && log.length() > 0) {
            failReason = "agent 进程已退出";
            break;
          }
          if (st != null && !st.equals(lastStage)) {
            lastStage = st;
            setStatus("运行中...", st, accent, false);
          }
        }

        if (!ok) {
          final String fr = failReason == null ? "本次未成功（没命中会重启手机，等它回来后重试）" : failReason;
          uiPost(new Runnable() { public void run() {
            setStatus("未成功", fr, C_RED, false);
            appendLog("\n[失败] " + fr + "\n");
            busy = false;
            applyModeStyle();
          }});
          return;
        }

        boolean up = false;
        for (int i = 0; i < 30; i++) {
          if (probeSocket()) { up = true; break; }
          Thread.sleep(500);
        }
        if (!up) {
          uiPost(new Runnable() { public void run() {
            setStatus("root 服务未就绪", "可再试一次；若手机重启了，回来后重新打开 App", C_RED, false);
            busy = false;
            applyModeStyle();
          }});
          return;
        }

        uiPost(new Runnable() { public void run() {
          setStatus("正在部署...", ksu ? "部署 /data/adb 与 KernelSU 管理器" : "部署 su 与 Magisk overlay", accent, false);
        }});

        File nohsu = new File(dir, "nohsu");
        copyAsset("nohsu", nohsu, true);
        // 通用：/data/local/tmp 兼容入口
        String common = "cp " + nohsu.getAbsolutePath() + " /data/local/tmp/nohsu; chmod 755 /data/local/tmp/nohsu; "
            + "ln -sf nohsu /data/local/tmp/su; chmod 0777 /data/local/tmp;";
        rootCmd(common);

        final StringBuilder deployLog = new StringBuilder();
        boolean deployOk = true;

        if (!ksu) {
          File mm = new File(dir, "magisk_mount");
          copyAsset("magisk_mount", mm, true);
          String cmd = "cp " + mm.getAbsolutePath() + " /data/local/tmp/magisk_mount; chmod 755 /data/local/tmp/magisk_mount; "
              + "/data/local/tmp/magisk_mount /data/local/tmp/nohsu; echo DEPLOY_OK";
          String r = rootCmd(cmd);
          deployLog.append("[部署 Magisk su]\n").append(r).append("\n");
          if (r == null || !r.contains("DEPLOY_OK")) deployOk = false;
        } else {
          File ksuSu = new File(dir, "ksu_su");
          File ksud = new File(dir, "ksud");
          copyAsset("ksu_su", ksuSu, true);
          copyAsset("ksud", ksud, true);
          File modSh = new File(dir, "noh_ksu_modules.sh");
          copyAsset("noh_ksu_modules.sh", modSh, true);
          String dep = "mkdir -p /data/adb /data/adb/ksu /data/adb/ksu/bin /data/adb/ksu/profile/templates /data/adb/modules; "
              + "cp " + ksuSu.getAbsolutePath() + " /data/adb/su; "
              + "cp " + ksuSu.getAbsolutePath() + " /data/adb/ksu/bin/su; "
              + "cp " + ksud.getAbsolutePath() + " /data/adb/ksu/bin/ksud; "
              + "chown 0:0 /data/adb /data/adb/su /data/adb/ksu /data/adb/ksu/bin /data/adb/ksu/bin/su /data/adb/ksu/bin/ksud 2>/dev/null; "
              + "chmod 0711 /data/adb; chmod 0700 /data/adb/ksu; "
              + "chmod 0755 /data/adb/ksu/bin /data/adb/su /data/adb/ksu/bin/su /data/adb/ksu/bin/ksud; "
              + "ln -sf /data/adb/ksu/bin/ksud /data/adb/ksud; "
              + "chcon u:object_r:system_file:s0 /data/adb /data/adb/su /data/adb/ksu /data/adb/ksu/bin /data/adb/ksu/bin/su /data/adb/ksu/bin/ksud 2>/dev/null; "
              + "echo DEPLOY_OK";
          String r = rootCmd(dep);
          deployLog.append("[部署 KernelSU /data/adb]\n").append(r).append("\n");
          if (r == null || !r.contains("DEPLOY_OK")) deployOk = false;

          // 重新激活 /data/adb/modules 里的 KernelSU 模块（App 模式下不重启 zygote）
          String modOut = rootCmd("NOH_NO_ZYGOTE=1 sh " + shellQuote(modSh.getAbsolutePath())
              + " </dev/null >/data/local/tmp/.ksumod.out 2>&1; cat /data/local/tmp/.ksumod.out; rm -f /data/local/tmp/.ksumod.out");
          deployLog.append("[KernelSU 模块激活]\n").append(modOut).append("\n");
          if (modOut != null && modOut.contains("NEED_ZYGOTE_RESTART=1")) needZygoteRestart = true;

          // 安装 KernelSU 管理器（已打补丁的 32302 APK，静默 pm install）
          File apk = new File(dir, "KernelSU_manager.apk");
          copyAsset("KernelSU_manager.apk", apk, false);
          String prep = "cp " + apk.getAbsolutePath() + " /data/local/tmp/KernelSU_manager.apk; chmod 644 /data/local/tmp/KernelSU_manager.apk;";
          rootCmd("sh -c " + shellQuote(prep));
          String inst = rootCmd("pm install -r /data/local/tmp/KernelSU_manager.apk 2>&1");
          if (inst == null || !inst.contains("Success")) {
            rootCmd("pm uninstall me.weishu.kernelsu 2>&1");
            inst = rootCmd("pm install -r /data/local/tmp/KernelSU_manager.apk 2>&1");
          }
          deployLog.append("[安装 KernelSU 管理器]\n").append(inst).append("\n");

          String ver = rootCmd("cat /proc/modules | grep kernelsu_noh; /data/adb/su -v; /data/adb/ksu/bin/ksud --version 2>&1");
          deployLog.append("[KernelSU 自检]\n").append(ver).append("\n");
          boolean ksuOk = ver != null && ver.contains("kernelsu_noh");
          if (!ksuOk) deployOk = false;
        }

        final boolean fOk = deployOk;
        final String fLog = deployLog.toString();
        final String fMode = mode;
        uiPost(new Runnable() { public void run() {
          appendLog("\n" + fLog);
          if (fOk) {
            rooted = true;
            activeMode = fMode;
            int ac = modeAccent(fMode);
            setStatus("已 Root · " + modeLabel(fMode) + " 模式 ✓",
                MODE_KSU.equals(fMode) ? "内核模块 kernelsu_noh 已加载 · 命令服务在线"
                                       : "全局 su 与 overlayfs 已就绪 · 命令服务在线",
                ac, true);
            cardMagisk.root.setClickable(false);
            cardKsu.root.setClickable(false);
            cmdCard.setVisibility(View.VISIBLE);
            btnReboot.setVisibility(View.VISIBLE);
            btnSoftReboot.setVisibility(MODE_KSU.equals(fMode) ? View.VISIBLE : View.GONE);
            btnManager.setVisibility(MODE_KSU.equals(fMode) ? View.VISIBLE : View.GONE);
            appendLog("[完成] " + modeLabel(fMode) + " 模式已就绪，可在上方执行 root 命令。\n");
          } else {
            setStatus("部署未完成", "root 服务在线但部署步骤有失败，详见日志", C_RED, false);
          }
          busy = false;
          applyModeStyle();
        }});
        if (fOk && needZygoteRestart) {
          Thread.sleep(1200);
          uiPost(new Runnable() { public void run() {
            Toast.makeText(MainActivity.this,
                "正在重启系统界面以激活 Zygisk Next/LSPosed，完成后请重新打开本 App",
                Toast.LENGTH_LONG).show();
            appendLog("[提示] 正在重启系统界面（zygote）以激活 Zygisk/模块；完成后请重新打开本 App。\n");
          }});
          Thread.sleep(1800);
          rootCmd("(sleep 2; setprop ctl.restart zygote) </dev/null >/dev/null 2>&1 & echo RESTART_SCHEDULED");
        }
      } catch (Throwable t) {
        final String msg = String.valueOf(t);
        uiPost(new Runnable() { public void run() {
          setStatus("出错", msg, C_RED, false);
          appendLog("\n[错误] " + msg + "\n");
          busy = false;
          applyModeStyle();
        }});
      }
    }}).start();
  }

  static String shellQuote(String s) {
    return "'" + s.replace("'", "'\\''") + "'";
  }

  @Override protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (req != REQ_EXPORT) return;
    if (res != RESULT_OK || data == null || data.getData() == null || pendingExportFile == null) {
      Toast.makeText(this, "已取消导出", Toast.LENGTH_SHORT).show();
      return;
    }
    final Uri uri = data.getData();
    final File f = pendingExportFile;
    new Thread(new Runnable() { public void run() {
      boolean ok = false;
      String msg = "";
      try {
        InputStream in = new java.io.FileInputStream(f);
        OutputStream out = getContentResolver().openOutputStream(uri);
        if (out == null) throw new Exception("无法写入所选位置");
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
        out.close();
        in.close();
        ok = true;
      } catch (Throwable t) { msg = String.valueOf(t); }
      final boolean fok = ok;
      final String fmsg = msg;
      uiPost(new Runnable() { public void run() {
        if (fok) {
          Toast.makeText(MainActivity.this, "日志已导出：" + f.getName(), Toast.LENGTH_LONG).show();
          appendLog("[导出] 日志已导出到所选位置：" + f.getName() + "\n");
        } else {
          Toast.makeText(MainActivity.this, "导出失败: " + fmsg, Toast.LENGTH_LONG).show();
        }
      }});
    }}).start();
  }

  @Override protected void onResume() {
    super.onResume();
    if (!busy) refreshState();
  }
}
