package com.noh.root;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
  static final String PAGE_HOME     = "home";
  static final String PAGE_MODULES  = "modules";
  static final String PAGE_TERMINAL = "terminal";
  static final String PAGE_DEVICE   = "device";

  static final String GITHUB_REPO_URL = "https://github.com/RyanLeeZH-CN/mate-40-pro-root";
  static final String AUTHOR_NAME = "CoolApk@HuyaObserver";

  static final int REQ_EXPORT = 1001;

  static final String[] QUICK_CMDS = new String[] {
      "id",
      "su -v",
      "getenforce",
      "lsmod",
      "/data/adb/ksu/bin/ksud --version",
      "ps -ef | grep -E 'lspd|zygisk|stage5' | grep -v grep",
      "ls -la /data/adb/modules",
      "df -h /data"
  };

  // ---------- state ----------
  final Handler ui = new Handler(Looper.getMainLooper());
  M3Palette palette;
  boolean en = false;
  String themeMode = M3Palette.THEME_SYSTEM;
  String seedKey = M3Palette.SEED_INDIGO;
  boolean keepScreenOn = true;

  String selectedMode = SystemInspector.MODE_KSU;
  String currentPage = PAGE_HOME;
  boolean busy = false;
  int busyStage = 0;
  long busyStartMs = 0L;
  String busyLastLine = "";
  boolean commandBusy = false;
  boolean exporting = false;
  boolean checkingUpdate = false;
  boolean announced = false;
  boolean compatWarnShown = false;
  boolean pendingSoftReboot = false;

  SystemInspector.EnvSnapshot envSnap = new SystemInspector.EnvSnapshot();
  List<SystemInspector.ModuleInfo> modulesList = new ArrayList<SystemInspector.ModuleInfo>();
  final List<String> cmdHistory = new ArrayList<String>();
  int cmdHistoryIdx = -1;

  String logBuffer = "";
  String inputDraft = "";
  File pendingExportFile;

  // ---------- active views ----------
  LinearLayout rootLayout;
  LinearLayout topBar;
  FrameLayout topPowerBtn;
  M3Widgets.M3ProgressBar topLoadingBar;
  M3SwipePager pager;
  ScrollView homeScroll, modulesScroll, deviceScroll;
  LinearLayout homeBody, modulesBody, deviceBody, terminalPage;
  M3Widgets.NavDest[] navDests;
  ImageView homeRefreshIcon;

  // ---------- animation state ----------
  int loadingCount = 0;
  boolean refreshing = false;
  boolean pendingRefreshToast = false;
  boolean topBarScrolled = false;
  ValueAnimator topBarColorAnim;
  boolean animateHomeEntrance = true;
  boolean animateModulesEntrance = false;
  boolean animateDeviceEntrance = false;
  String lastPoppedMode = "";

  // terminal views
  ScrollView logScroll;
  TextView logView;
  EditText cmdInput;
  LinearLayout btnExport, btnRunCmd, quickCmdRow;
  TextView btnExportLabel;

  // live busy stepper views (updated in-place without tearing down animations)
  LinearLayout activeBusyCard;
  TextView busyTimerTv;
  TextView busySnipTv;
  int renderedBusyStage = -1;

  // live timer for exploit progress
  final Runnable busyTicker = new Runnable() {
    public void run() {
      if (!busy) return;
      updateBusyCardInPlace();
      ui.postDelayed(this, 1000);
    }
  };

  String tr(String zh, String enText) {
    return en ? enText : zh;
  }

  String[] exploitStages() {
    if (en) {
      return new String[] {
          "Locate kernel base (KASLR)",
          "Leak mm_struct (KernelSnitch)",
          "Page reclaim & arb-write (GhostLock)",
          "Escalate creds & permissive SELinux",
          "Deploy runtime & activate modules"
      };
    }
    return new String[] {
        "定位内核基址 (KASLR)",
        "侧信道地址泄漏 (KernelSnitch)",
        "页回收与竞态写原语 (GhostLock)",
        "进程提权与 SELinux 放行",
        "部署运行环境与激活模块"
    };
  }

  String[] quickCmdLabels() {
    if (en) {
      return new String[] { "id", "su -v", "SELinux", "lsmod", "ksud", "Daemons", "Modules", "Storage" };
    }
    return new String[] { "id", "su -v", "SELinux", "lsmod", "ksud 版本", "守护进程", "模块目录", "存储空间" };
  }

  String magiskWarnText() {
    if (en) {
      return "Magisk-compatible mode is an experimental userspace fallback. Use KernelSU mode whenever possible.\n\n"
          + "Known limitations:\n"
          + "• Not kernel-level root: only mounts su to /system/bin via OverlayFS + socket daemon.\n"
          + "• No module system: /data/adb/modules scripts (post-fs-data.sh / service.sh) are not executed.\n"
          + "• No authorization policy: any local process connecting to the socket receives root.\n"
          + "• Mount constraints: /data (f2fs) cannot serve as OverlayFS upperdir, falling back to 8MB tmpfs.\n"
          + "• Lower success rate: higher race-reboot probability than KernelSU mode.\n\n"
          + "Tip: Prefer KernelSU mode. If retrying Magisk mode, run on a clean boot while keeping the app in the foreground.";
    }
    return "Magisk 兼容模式是实验性用户态方案，仅建议在 KernelSU 模式失败时作为备选。\n\n"
        + "已知限制：\n"
        + "• 非内核级 Root：仅通过后台命令服务 + OverlayFS 将 su 挂载至 /system/bin。\n"
        + "• 无模块系统：/data/adb/modules 不会自动执行 post-fs-data.sh / service.sh。\n"
        + "• 无授权管控：任意本地进程连接套接字即可获取 root，无白名单。\n"
        + "• 挂载受限：/data（f2fs）不支持作 OverlayFS upperdir，回退至 8MB tmpfs。\n"
        + "• 命中率偏低：触发阶段竞态重启概率高于 KernelSU 模式。\n\n"
        + "建议：优先使用 KernelSU 模式；如需尝试 Magisk 模式，请在干净重启后保持前台亮屏执行。";
  }

  // ---------- lifecycle ----------
  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    SharedPreferences sp = getSharedPreferences("noh", MODE_PRIVATE);
    selectedMode = SystemInspector.MODE_KSU;   // 临时 Root 仅保留临时 (KernelSU) 路线；Magisk 兼容模式已移除选项
    themeMode = sp.getString("theme_mode", M3Palette.THEME_SYSTEM);
    seedKey = sp.getString("seed_theme", M3Palette.SEED_INDIGO);
    keepScreenOn = sp.getBoolean("keep_screen_on", true);
    en = I18n.isEn(this);

    String prevLog = readFile(new File(getFilesDir(), "noh_ui.log"));
    logBuffer = prevLog.length() > 0
        ? trimLog(prevLog)
        : tr("准备就绪。选择模式后点击激活即可查看实时内核与部署日志。\n",
             "Ready. Choose a mode and tap Activate to view live kernel and deployment logs.\n");

    applyScreenOnFlag();
    if (getIntent() != null && getIntent().getBooleanExtra("noh_preview_busy", false)) {
      busy = true;
      busyStage = 0;
      busyStartMs = System.currentTimeMillis() - 16000L;
      busyLastLine = "[  10.622] [*] preview: pulsing dot clipping check";
    }
    rebuildUi(false);
    if (busy) {
      ui.removeCallbacks(busyTicker);
      ui.postDelayed(busyTicker, 1000);
    }
  }

  @Override protected void onResume() {
    super.onResume();
    if (!busy) refreshAll(false);
  }

  @Override public void onConfigurationChanged(Configuration newConfig) {
    super.onConfigurationChanged(newConfig);
    boolean nextEn = I18n.isEn(this);
    if (M3Palette.THEME_SYSTEM.equals(themeMode) || nextEn != en) {
      rebuildUi(true);
    }
  }

  void applyScreenOnFlag() {
    if (keepScreenOn) {
      getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    } else {
      getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
  }

  void applyWindowBars(M3Palette p) {
    getWindow().setStatusBarColor(p.surface);
    getWindow().setNavigationBarColor(p.surfaceContainer);
    try {
      int flags = p.isDark ? 0 : (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
      getWindow().getDecorView().setSystemUiVisibility(flags);
    } catch (Throwable ignored) { }
  }

  // ---------- UI construction & live theme/language rebuild ----------
  void rebuildUi(boolean animate) {
    if (cmdInput != null) inputDraft = cmdInput.getText().toString();
    en = I18n.isEn(this);
    palette = M3Palette.resolve(this, themeMode, seedKey);
    applyWindowBars(palette);

    final M3Palette p = palette;
    rootLayout = new LinearLayout(this);
    rootLayout.setOrientation(LinearLayout.VERTICAL);
    rootLayout.setBackgroundColor(p.background);

    // ===== MD3 Top App Bar: KirinSU | [About] [Language] [Power] =====
    topBar = new LinearLayout(this);
    topBar.setOrientation(LinearLayout.HORIZONTAL);
    topBar.setGravity(Gravity.CENTER_VERTICAL);
    topBar.setBackgroundColor(p.surface);
    topBar.setPadding(M3Widgets.dp(this, 18), M3Widgets.dp(this, 12), M3Widgets.dp(this, 12), M3Widgets.dp(this, 10));
    topBar.setMinimumHeight(M3Widgets.dp(this, 60));

    TextView appTitle = new TextView(this);
    appTitle.setText("KirinSU");
    appTitle.setTextColor(p.onSurface);
    appTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f);
    appTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    appTitle.setSingleLine(true);
    topBar.addView(appTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    // Left-to-right: 1. About, 2. Language, 3. Power
    FrameLayout aboutBtn = M3Widgets.iconButton(this, p, "ic_info", tr("关于本软件", "About"), p.onSurfaceVariant);
    aboutBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { showAboutDialog(); }
    });
    topBar.addView(aboutBtn);

    FrameLayout langBtn = M3Widgets.iconButton(this, p, "ic_language", tr("切换语言", "Language"), p.onSurfaceVariant);
    langBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { showLanguageDialog(); }
    });
    topBar.addView(langBtn);

    topPowerBtn = M3Widgets.iconButton(this, p, "ic_power", tr("电源与高级重启菜单", "Power Menu"), p.onSurfaceVariant);
    topPowerBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        if (envSnap.rooted) showPowerMenuDialog();
      }
    });
    topBar.addView(topPowerBtn);

    rootLayout.addView(topBar, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    // Global M3 indeterminate loading bar directly under Top App Bar
    topLoadingBar = new M3Widgets.M3ProgressBar(this, p, 3);
    topLoadingBar.root.setVisibility(loadingCount > 0 ? View.VISIBLE : View.GONE);
    topLoadingBar.root.setAlpha(loadingCount > 0 ? 1f : 0f);
    if (loadingCount > 0) topLoadingBar.setIndeterminate(true);
    rootLayout.addView(topLoadingBar.root, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, M3Widgets.dp(this, 3)));

    // ===== Swipeable Content Pager (4 Pages) =====
    pager = new M3SwipePager(this);
    rootLayout.addView(pager, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

    // 1. Home
    homeScroll = makePageScroll();
    homeBody = makePageBody();
    homeScroll.addView(homeBody);
    pager.addView(homeScroll);

    // 2. Modules & Toolbox
    modulesScroll = makePageScroll();
    modulesBody = makePageBody();
    modulesScroll.addView(modulesBody);
    pager.addView(modulesScroll);

    // 3. Terminal & Logs
    terminalPage = buildTerminalPage(p);
    pager.addView(terminalPage);

    // 4. Device & Settings
    deviceScroll = makePageScroll();
    deviceBody = makePageBody();
    deviceScroll.addView(deviceBody);
    pager.addView(deviceScroll);

    pager.setOnPageChangeListener(new M3SwipePager.OnPageChangeListener() {
      public void onPageSelected(int index) {
        onPagerPageSelected(index);
      }
    });

    // ===== MD3 Bottom Navigation Bar =====
    navDests = new M3Widgets.NavDest[] {
        new M3Widgets.NavDest(PAGE_HOME, tr("主页", "Home"), "ic_nav_home_outlined", "ic_nav_home_filled"),
        new M3Widgets.NavDest(PAGE_MODULES, tr("模块", "Modules"), "ic_nav_modules_outlined", "ic_nav_modules_filled"),
        new M3Widgets.NavDest(PAGE_TERMINAL, tr("终端", "Terminal"), "ic_nav_terminal_outlined", "ic_nav_terminal_filled"),
        new M3Widgets.NavDest(PAGE_DEVICE, tr("设备", "Device"), "ic_nav_device_outlined", "ic_nav_device_filled")
    };
    LinearLayout navBar = M3Widgets.buildNavBar(this, p, navDests, new M3Widgets.OnNavSelect() {
      public void onNavSelected(String key) { showPage(key, true); }
    });
    rootLayout.addView(navBar, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

    setContentView(rootLayout);
    if (animate) {
      Fade fade = new Fade();
      fade.setDuration(150);
      TransitionManager.beginDelayedTransition(rootLayout, fade);
    }

    animateHomeEntrance = PAGE_HOME.equals(currentPage);
    animateModulesEntrance = PAGE_MODULES.equals(currentPage);
    animateDeviceEntrance = PAGE_DEVICE.equals(currentPage);
    topBarScrolled = false;
    renderAllPages();
    showPage(currentPage, false);
  }

  int pageIndex(String page) {
    if (PAGE_MODULES.equals(page)) return 1;
    if (PAGE_TERMINAL.equals(page)) return 2;
    if (PAGE_DEVICE.equals(page)) return 3;
    return 0;
  }

  String pageKey(int index) {
    if (index == 1) return PAGE_MODULES;
    if (index == 2) return PAGE_TERMINAL;
    if (index == 3) return PAGE_DEVICE;
    return PAGE_HOME;
  }

  void beginLoading() {
    ui.post(new Runnable() {
      public void run() {
        loadingCount++;
        if (topLoadingBar != null && loadingCount == 1) {
          topLoadingBar.root.animate().cancel();
          topLoadingBar.root.setVisibility(View.VISIBLE);
          topLoadingBar.root.setAlpha(0f);
          topLoadingBar.setIndeterminate(true);
          topLoadingBar.root.animate().alpha(1f).setDuration(160).start();
        }
      }
    });
  }

  void endLoading() {
    ui.post(new Runnable() {
      public void run() {
        loadingCount = Math.max(0, loadingCount - 1);
        if (topLoadingBar != null && loadingCount == 0) {
          final M3Widgets.M3ProgressBar bar = topLoadingBar;
          bar.root.animate().cancel();
          bar.root.animate().alpha(0f).setDuration(180)
              .setListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                  if (loadingCount == 0) {
                    bar.setIndeterminate(false);
                    bar.root.setVisibility(View.GONE);
                  }
                }
              }).start();
        }
      }
    });
  }

  ScrollView makePageScroll() {
    ScrollView sv = new ScrollView(this);
    sv.setFillViewport(true);
    sv.setVerticalScrollBarEnabled(true);
    sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    sv.setOnScrollChangeListener(new View.OnScrollChangeListener() {
      public void onScrollChange(View v, int sx, int sy, int osx, int osy) {
        updateTopBarElevation(sy > M3Widgets.dp(MainActivity.this, 6));
      }
    });
    return sv;
  }

  LinearLayout makePageBody() {
    LinearLayout ll = new LinearLayout(this);
    ll.setOrientation(LinearLayout.VERTICAL);
    ll.setPadding(M3Widgets.dp(this, 16), M3Widgets.dp(this, 6), M3Widgets.dp(this, 16), M3Widgets.dp(this, 24));
    ll.setLayoutParams(new ScrollView.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    return ll;
  }

  FrameLayout.LayoutParams matchParams() {
    return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
  }

  void updateTopBarElevation(boolean scrolled) {
    if (topBar == null || palette == null) return;
    if (scrolled == topBarScrolled) return;
    topBarScrolled = scrolled;
    int from = scrolled ? palette.surface : palette.surfaceContainer;
    int to = scrolled ? palette.surfaceContainer : palette.surface;
    if (topBarColorAnim != null) topBarColorAnim.cancel();
    topBarColorAnim = ValueAnimator.ofArgb(from, to);
    topBarColorAnim.setDuration(180);
    topBarColorAnim.setInterpolator(M3Widgets.EMPHASIZED_DECEL);
    topBarColorAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
      public void onAnimationUpdate(ValueAnimator anim) {
        int c = (Integer) anim.getAnimatedValue();
        if (topBar != null) topBar.setBackgroundColor(c);
        getWindow().setStatusBarColor(c);
      }
    });
    topBarColorAnim.start();
  }

  void onPagerPageSelected(int index) {
    String page = pageKey(index);
    currentPage = page;
    M3Widgets.updateNavBar(this, palette, navDests, currentPage, true);

    boolean scrolled = false;
    if (PAGE_HOME.equals(page) && homeScroll != null) scrolled = homeScroll.getScrollY() > M3Widgets.dp(this, 6);
    else if (PAGE_MODULES.equals(page) && modulesScroll != null) scrolled = modulesScroll.getScrollY() > M3Widgets.dp(this, 6);
    else if (PAGE_DEVICE.equals(page) && deviceScroll != null) scrolled = deviceScroll.getScrollY() > M3Widgets.dp(this, 6);
    updateTopBarElevation(scrolled);

    if (PAGE_TERMINAL.equals(page)) {
      scrollLogDown();
    } else if (PAGE_DEVICE.equals(page)) {
      renderDevicePage();
    }
  }

  void showPage(String page, boolean animate) {
    int idx = pageIndex(page);
    boolean same = page.equals(currentPage);
    currentPage = page;
    if (pager != null) {
      pager.setCurrentPage(idx, animate);
    }
    M3Widgets.updateNavBar(this, palette, navDests, currentPage, animate);

    boolean scrolled = false;
    if (PAGE_HOME.equals(page) && homeScroll != null) scrolled = homeScroll.getScrollY() > M3Widgets.dp(this, 6);
    else if (PAGE_MODULES.equals(page) && modulesScroll != null) scrolled = modulesScroll.getScrollY() > M3Widgets.dp(this, 6);
    else if (PAGE_DEVICE.equals(page) && deviceScroll != null) scrolled = deviceScroll.getScrollY() > M3Widgets.dp(this, 6);
    updateTopBarElevation(scrolled);

    if (same || !animate) {
      if (PAGE_TERMINAL.equals(page)) {
        scrollLogDown();
      } else if (PAGE_DEVICE.equals(page)) {
        renderDevicePage();
      }
    }
  }

  void updateNavBadges() {
    if (navDests == null) return;
    boolean showDot = pendingSoftReboot || (envSnap != null && envSnap.hasPendingUpdate);
    for (int i = 0; i < navDests.length; i++) {
      if (PAGE_MODULES.equals(navDests[i].key) && navDests[i].badgeDot != null) {
        navDests[i].badgeDot.setVisibility(showDot ? View.VISIBLE : View.GONE);
      }
    }
  }

  void updateTopBarActions() {
    if (topPowerBtn == null) return;
    boolean rooted = envSnap != null && envSnap.rooted;
    topPowerBtn.setEnabled(rooted);
    topPowerBtn.setClickable(rooted);
    topPowerBtn.setFocusable(rooted);
    topPowerBtn.setAlpha(rooted ? 1.0f : 0.32f);
  }

  void renderAllPages() {
    updateTopBarActions();
    renderHomePage();
    renderModulesPage();
    refreshTerminalControls();
    renderDevicePage();
    updateNavBadges();
  }

  LinearLayout buildHomeRefreshChip(M3Palette p) {
    LinearLayout chip = M3Widgets.assistChip(this, p, "ic_refresh", tr("刷新", "Refresh"));
    homeRefreshIcon = null;
    if (chip.getChildCount() > 0 && chip.getChildAt(0) instanceof ImageView) {
      homeRefreshIcon = (ImageView) chip.getChildAt(0);
      if (refreshing) M3Widgets.startSpin(homeRefreshIcon);
    }
    chip.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        Toast.makeText(MainActivity.this,
            tr("正在刷新设备与 Root 状态…", "Refreshing device & root status…"),
            Toast.LENGTH_SHORT).show();
        refreshAll(true);
      }
    });
    return chip;
  }

  // =========================================================================
  // PAGE 1: HOME DASHBOARD
  // =========================================================================
  void renderHomePage() {
    if (homeBody == null) return;
    homeBody.removeAllViews();
    final M3Palette p = palette;
    final boolean rooted = envSnap.rooted;

    // ----- 1. Hero Status Card (28dp) -----
    if (busy) {
      homeBody.addView(buildBusyStepperCard(p));
    } else {
      activeBusyCard = null;
      busyTimerTv = null;
      busySnipTv = null;
      renderedBusyStage = -1;
      if (rooted) {
        homeBody.addView(buildRootedHeroCard(p));
      } else {
        homeBody.addView(buildUnrootedHeroCard(p));
      }
    }

    // ----- 2. 2x2 Environment Glance Grid -----
    LinearLayout glanceHead = new LinearLayout(this);
    glanceHead.setOrientation(LinearLayout.HORIZONTAL);
    glanceHead.setGravity(Gravity.CENTER_VERTICAL);
    TextView glanceSec = M3Widgets.sectionTitle(this, p,
        rooted ? tr("运行环境状态", "Runtime Status") : tr("设备与就绪概览", "Device Overview"));
    glanceHead.addView(glanceSec, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    if (rooted) {
      glanceHead.addView(buildHomeRefreshChip(p));
    }
    LinearLayout.LayoutParams gslp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    gslp.topMargin = M3Widgets.dp(this, 18);
    gslp.leftMargin = M3Widgets.dp(this, 4);
    gslp.bottomMargin = M3Widgets.dp(this, 8);
    homeBody.addView(glanceHead, gslp);

    if (rooted) {
      LinearLayout row1 = new LinearLayout(this);
      row1.setOrientation(LinearLayout.HORIZONTAL);
      row1.addView(buildGlanceTile(p, "ic_shield_check", tr("SELinux 与守护", "SELinux & Daemon"),
          envSnap.selinux,
          envSnap.permRooted ? tr("su 通道在线（永久 Root）", "su channel online (permanent root)")
                             : tr("命令套接字在线", "Root socket online"), null), tileLp(true));
      row1.addView(buildGlanceTile(p, "ic_layers", tr("Zygisk 环境", "Zygisk Status"),
          envSnap.getZygiskText(en),
          envSnap.zygiskInstalled ? "Zygisk Next" : tr("可按需安装", "Optional module"), null), tileLp(false));
      homeBody.addView(row1);

      LinearLayout row2 = new LinearLayout(this);
      row2.setOrientation(LinearLayout.HORIZONTAL);
      LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      r2lp.topMargin = M3Widgets.dp(this, 10);
      String rtLabel = envSnap.systemRuntime.length() > 0 ? envSnap.systemRuntime : tr("未知", "Unknown");
      String lspdVal = envSnap.lspdPid.length() > 0 ? tr("运行中", "Running") : tr("未运行", "Stopped");
      String lspdSub = (envSnap.lspdPid.length() > 0 ? ("PID " + envSnap.lspdPid + " · ") : "") + rtLabel;
      row2.addView(buildGlanceTile(p, "ic_kernel", tr("LSPosed 框架", "LSPosed"), lspdVal, lspdSub, null), tileLp(true));
      String modVal = envSnap.enabledModules + " / " + envSnap.totalModules;
      row2.addView(buildGlanceTile(p, "ic_nav_modules_outlined", tr("已装模块", "Modules"),
          modVal + tr(" 已启用", " enabled"), tr("点击前往管理 →", "Tap to manage →"), new Runnable() {
            public void run() { showPage(PAGE_MODULES, true); }
          }), tileLp(false));
      homeBody.addView(row2, r2lp);
    } else {
      final SystemInspector.TargetCheck tc = envSnap.targetCheck;
      LinearLayout row1 = new LinearLayout(this);
      row1.setOrientation(LinearLayout.HORIZONTAL);
      String kernelSub = tc.kernelMatch
          ? ("Kirin 9000 · " + Build.MODEL)
          : tr("⚠ 与目标内核不一致", "⚠ Kernel mismatch");
      row1.addView(buildGlanceTile(p, "ic_kernel", tr("目标内核", "Target Kernel"),
          "Linux " + SystemInspector.kernelShort(), kernelSub,
          tc.allMatch ? null : new Runnable() {
            public void run() { showTargetMismatchDialog(tc, false); }
          }), tileLp(true));

      String emuiSub = tc.systemMatch
          ? SystemInspector.firmwareShort()
          : ("⚠ " + SystemInspector.firmwareShort());
      row1.addView(buildGlanceTile(p, "ic_nav_device_outlined", tr("EMUI 版本", "EMUI Version"),
          SystemInspector.emuiShort(), emuiSub, new Runnable() {
            public void run() { showPage(PAGE_DEVICE, true); }
          }), tileLp(false));
      homeBody.addView(row1);

      LinearLayout row2 = new LinearLayout(this);
      row2.setOrientation(LinearLayout.HORIZONTAL);
      LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      r2lp.topMargin = M3Widgets.dp(this, 10);
      String magiskVerVal = envSnap.magiskManagerInstalled
          ? (envSnap.magiskManagerVersion.length() > 0 ? envSnap.magiskManagerVersion : tr("已安装", "Installed"))
          : tr("未安装", "Not installed");
      String magiskVerSub = envSnap.magiskManagerInstalled
          ? tr("点击打开 Magisk 管理器", "Tap to open Magisk Manager")
          : tr("未安装 com.topjohnwu.magisk", "Not installed");
      row2.addView(buildGlanceTile(p, "ic_layers", tr("Magisk 管理器", "Magisk Manager"),
          magiskVerVal, magiskVerSub, new Runnable() {
            public void run() {
              if (envSnap.magiskManagerInstalled) openMagiskManager();
            }
          }), tileLp(true));

      final boolean permTile = SystemInspector.MODE_PERM.equals(envSnap.activeMode);
      final boolean mgrInstalled = permTile ? envSnap.magiskManagerInstalled : envSnap.ksuManagerInstalled;
      row2.addView(buildGlanceTile(p, "ic_open_external",
          permTile ? tr("Magisk 管理器", "Magisk Manager") : tr("KernelSU 管理器", "KernelSU Manager"),
          mgrInstalled ? tr("已安装", "Installed") : tr("未安装", "Not installed"),
          permTile ? (envSnap.magiskManagerVersion.length() > 0 ? envSnap.magiskManagerVersion : tr("可通过 Magisk 应用安装", "Install the Magisk app"))
                   : (envSnap.ksuManagerInstalled ? envSnap.ksuManagerVersion : tr("激活时自动部署", "Auto-installed")),
          new Runnable() {
            public void run() {
              if (permTile) {
                if (envSnap.magiskManagerInstalled) openMagiskManager();
                else showPage(PAGE_MODULES, true);
              } else if (envSnap.ksuManagerInstalled) openManager();
              else showPage(PAGE_MODULES, true);
            }
          }), tileLp(false));
      homeBody.addView(row2, r2lp);
    }

    // ----- 3. Temporary Root CTA (Unrooted only) -----
    if (!rooted) {
      LinearLayout modeHead = new LinearLayout(this);
      modeHead.setOrientation(LinearLayout.HORIZONTAL);
      modeHead.setGravity(Gravity.CENTER_VERTICAL);
      TextView modeSec = M3Widgets.sectionTitle(this, p, tr("获取 Root", "Get Root"));
      modeHead.addView(modeSec, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
      modeHead.addView(buildHomeRefreshChip(p));
      LinearLayout.LayoutParams mslp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      mslp.topMargin = M3Widgets.dp(this, 18);
      mslp.leftMargin = M3Widgets.dp(this, 4);
      mslp.bottomMargin = M3Widgets.dp(this, 8);
      homeBody.addView(modeHead, mslp);

      String ctaText = busy
          ? tr("正在处理，请保持屏幕常亮…", "Working, keep screen on…")
          : tr("临时 Root", "Temporary Root");
      LinearLayout ctaBtn = M3Widgets.filledButton(this, p, "ic_bolt", ctaText, true);
      ctaBtn.setEnabled(!busy);
      ctaBtn.setAlpha(busy ? 0.55f : 1f);
      ctaBtn.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          if (!busy && !envSnap.rooted) {
            selectedMode = SystemInspector.MODE_KSU;
            requestStartSelectedMode();
          }
        }
      });
      LinearLayout.LayoutParams ctalp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      ctalp.topMargin = M3Widgets.dp(this, 10);
      homeBody.addView(ctaBtn, ctalp);
    }

    // ----- 4. Safety & Lifecycle Card -----
    LinearLayout tipCard = M3Widgets.filledCard(this, p.warningContainer, 20f, 16, 13);
    LinearLayout tipRow = new LinearLayout(this);
    tipRow.setOrientation(LinearLayout.HORIZONTAL);
    tipRow.setGravity(Gravity.TOP);
    ImageView warnIc = M3Widgets.iconView(this, "ic_warning", 18, p.onWarningContainer);
    LinearLayout.LayoutParams wilp = new LinearLayout.LayoutParams(M3Widgets.dp(this, 18), M3Widgets.dp(this, 18));
    wilp.topMargin = M3Widgets.dp(this, 2);
    wilp.rightMargin = M3Widgets.dp(this, 10);
    tipRow.addView(warnIc, wilp);

    TextView tipText = new TextView(this);
    tipText.setText(envSnap.permRooted
        ? tr("永久 Root 已生效（FEC 缺陷镜像 + Magisk live-boot）；模块与授权请在 Magisk 管理器中管理；本应用的终端/模块页经 su 执行。可用上方「恢复至原版系统」还原为官方系统。",
             "Permanent root active (FEC image + Magisk live-boot). Manage modules & grants in Magisk Manager; terminal/modules here run via su. Tap \"Restore Stock System\" above to revert.")
        : rooted
        ? tr("保活提醒：当前为单次开机临时 Root，生效期间请勿强行停止（Force Stop）本应用；安装或开关模块后请使用「软重启」；如需更新 APK 或切换模式请先完整重启手机。",
             "Keep Alive: Temporary root resets on reboot. Do not force-stop this app while active. Use Soft Reboot after toggling modules, and full-reboot before updating the APK.")
        : tr("使用须知：触发阶段受内核并发时序影响，若未命中手机将自动重启，开机后重开 App 再试即可（模式会自动记住）。激活成功后请勿强行关闭本 App。",
             "Notice: Kernel race timing may occasionally trigger an automatic reboot; reopen the app after boot and retry. Do not force-stop this app once activated."));
    tipText.setTextColor(p.onWarningContainer);
    tipText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    tipText.setLineSpacing(M3Widgets.dp(this, 2.5f), 1.0f);
    tipRow.addView(tipText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    tipCard.addView(tipRow);

    LinearLayout.LayoutParams tiplp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    tiplp.topMargin = M3Widgets.dp(this, 16);
    homeBody.addView(tipCard, tiplp);

    if (animateHomeEntrance) {
      animateHomeEntrance = false;
      M3Widgets.animateStaggeredEntrance(homeBody);
    }
  }

  LinearLayout.LayoutParams tileLp(boolean isLeft) {
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    if (isLeft) lp.rightMargin = M3Widgets.dp(this, 5);
    else lp.leftMargin = M3Widgets.dp(this, 5);
    return lp;
  }

  LinearLayout buildUnrootedHeroCard(M3Palette p) {
    LinearLayout card = M3Widgets.filledCard(this, p.surfaceContainerHigh, 28f, 18, 18);

    LinearLayout topRow = new LinearLayout(this);
    topRow.setOrientation(LinearLayout.HORIZONTAL);
    topRow.setGravity(Gravity.CENTER_VERTICAL);

    FrameLayout badge = new FrameLayout(this);
    badge.setBackground(M3Widgets.oval(this, p.surfaceContainerHighest, 0, 0f));
    ImageView iv = M3Widgets.iconView(this, "ic_shield_outline", 24, p.onSurfaceVariant);
    badge.addView(iv, new FrameLayout.LayoutParams(M3Widgets.dp(this, 24), M3Widgets.dp(this, 24), Gravity.CENTER));
    topRow.addView(badge, new LinearLayout.LayoutParams(M3Widgets.dp(this, 48), M3Widgets.dp(this, 48)));

    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    clp.leftMargin = M3Widgets.dp(this, 14);
    topRow.addView(col, clp);

    TextView t1 = new TextView(this);
    t1.setText(tr("未激活临时 Root", "Root Inactive"));
    t1.setTextColor(p.onSurface);
    t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
    t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    col.addView(t1);

    TextView t2 = new TextView(this);
    t2.setText(tr("CVE-2026-43499 · 重启后自动无痕恢复", "CVE-2026-43499 · Resets cleanly on reboot"));
    t2.setTextColor(p.onSurfaceVariant);
    t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
    LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    t2lp.topMargin = M3Widgets.dp(this, 3);
    col.addView(t2, t2lp);
    card.addView(topRow);

    // Pre-flight compatibility pill
    final SystemInspector.TargetCheck tc = envSnap.targetCheck;
    TextView pill;
    if (!tc.allMatch) {
      pill = M3Widgets.badgePill(this,
          tr("⚠ 系统或内核与目标版本不一致（点击查看）", "⚠ Target firmware/kernel mismatch (Tap)"),
          p.errorContainer, p.onErrorContainer);
      pill.setClickable(true);
      pill.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { showTargetMismatchDialog(tc, false); }
      });
    } else {
      pill = M3Widgets.badgePill(this,
          tr("目标系统与内核已匹配", "Target system & kernel matched"),
          p.successContainer, p.onSuccessContainer);
    }
    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    plp.topMargin = M3Widgets.dp(this, 14);
    card.addView(pill, plp);
    return card;
  }

  LinearLayout buildRootedHeroCard(M3Palette p) {
    LinearLayout card = M3Widgets.filledCard(this, p.primaryContainer, 28f, 18, 18);
    final boolean ksu = SystemInspector.MODE_KSU.equals(envSnap.activeMode);
    final boolean perm = SystemInspector.MODE_PERM.equals(envSnap.activeMode);

    LinearLayout topRow = new LinearLayout(this);
    topRow.setOrientation(LinearLayout.HORIZONTAL);
    topRow.setGravity(Gravity.CENTER_VERTICAL);

    FrameLayout badge = new FrameLayout(this);
    badge.setBackground(M3Widgets.oval(this, p.primary, 0, 0f));
    ImageView iv = M3Widgets.iconView(this, "ic_shield_check", 24, p.onPrimary);
    badge.addView(iv, new FrameLayout.LayoutParams(M3Widgets.dp(this, 24), M3Widgets.dp(this, 24), Gravity.CENTER));
    topRow.addView(badge, new LinearLayout.LayoutParams(M3Widgets.dp(this, 48), M3Widgets.dp(this, 48)));

    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    clp.leftMargin = M3Widgets.dp(this, 14);
    topRow.addView(col, clp);

    TextView t1 = new TextView(this);
    t1.setText(perm
        ? tr("工作中 · 永久 Root（Magisk）", "Working · Permanent Root (Magisk)")
        : (ksu ? tr("临时 Root 正在工作", "Temporary Root Active")
               : tr("工作中 · " + modeLabel(envSnap.activeMode) + " 模式",
                    "Working · " + modeLabel(envSnap.activeMode) + " Mode")));
    t1.setTextColor(p.onPrimaryContainer);
    t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f);
    t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    col.addView(t1);

    String sub;
    if (perm) {
      sub = tr("FEC 缺陷镜像 · Magisk 31.1", "FEC image · Magisk 31.1");
    } else if (ksu) {
      sub = tr("LKM kernelsu_noh 已加载 · ", "LKM kernelsu_noh loaded · ")
          + (envSnap.ksudVersion.length() > 0 ? envSnap.ksudVersion : "v32302");
    } else {
      sub = envSnap.magiskSuReady
          ? tr("全局 /system/bin/su 与 OverlayFS 已就绪", "Global /system/bin/su & OverlayFS ready")
          : tr("Root 命令服务在线", "Root command daemon online");
    }
    TextView t2 = new TextView(this);
    t2.setText(sub);
    t2.setTextColor(M3Palette.withAlpha(p.onPrimaryContainer, 210));
    t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
    LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    t2lp.topMargin = M3Widgets.dp(this, 3);
    col.addView(t2, t2lp);
    card.addView(topRow);

    if (ksu) {
      LinearLayout permBtn = M3Widgets.filledButton(this, p, "ic_shield_check",
          tr("进行永久 Root", "Convert to Permanent Root"), true);
      permBtn.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { runPermanentRootInstall(); }
      });
      LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      plp.topMargin = M3Widgets.dp(this, 16);
      card.addView(permBtn, plp);
    }
    if (ksu || perm) {
      LinearLayout actRow = new LinearLayout(this);
      actRow.setOrientation(LinearLayout.HORIZONTAL);
      actRow.setGravity(Gravity.CENTER_VERTICAL);
      LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      arlp.topMargin = M3Widgets.dp(this, 16);

      LinearLayout mgrBtn = M3Widgets.pillButton(this, p, "ic_open_external",
          perm ? tr("Magisk 管理器", "Magisk Manager") : tr("打开管理器", "Manager"),
          p.primary, p.onPrimary, 0, 0f, false);
      mgrBtn.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { if (perm) openMagiskManager(); else openManager(); }
      });
      LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
      mlp.rightMargin = M3Widgets.dp(this, 8);
      actRow.addView(mgrBtn, mlp);

      if (ksu) {
        LinearLayout srBtn = M3Widgets.pillButton(this, p, "ic_restart",
            tr("软重启", "Soft Reboot"), p.surfaceContainerLowest, p.onSurface, 0, 0f, false);
        srBtn.setOnClickListener(new View.OnClickListener() {
          public void onClick(View v) { confirmSoftReboot(); }
        });
        actRow.addView(srBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
      }
      card.addView(actRow, arlp);
    }
    if (perm) {
      LinearLayout resBtn = M3Widgets.pillButton(this, p, "ic_refresh",
          tr("恢复至原版系统", "Restore Stock System"), p.surfaceContainerLowest, p.onSurface, 0, 0f, false);
      resBtn.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { runPermanentRootRestore(); }
      });
      LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      rlp.topMargin = M3Widgets.dp(this, 10);
      card.addView(resBtn, rlp);
    }
    return card;
  }

  void updateBusyCardInPlace() {
    if (!busy) return;
    if (activeBusyCard == null || activeBusyCard.getParent() != homeBody || renderedBusyStage != busyStage) {
      renderHomePage();
      return;
    }
    if (busyTimerTv != null) {
      long elapsed = Math.max(0L, (System.currentTimeMillis() - busyStartMs) / 1000L);
      busyTimerTv.setText(String.format(Locale.US, "%02d:%02d", elapsed / 60, elapsed % 60));
    }
    if (busySnipTv != null && busyLastLine != null && busyLastLine.length() > 0) {
      busySnipTv.setVisibility(View.VISIBLE);
      busySnipTv.setText(busyLastLine);
    }
  }

  LinearLayout buildBusyStepperCard(M3Palette p) {
    LinearLayout card = M3Widgets.filledCard(this, p.secondaryContainer, 28f, 18, 18);
    card.setClipChildren(false);
    card.setClipToPadding(false);
    activeBusyCard = card;
    renderedBusyStage = busyStage;
    String[] stages = exploitStages();

    long elapsed = Math.max(0L, (System.currentTimeMillis() - busyStartMs) / 1000L);
    String timerStr = String.format(Locale.US, "%02d:%02d", elapsed / 60, elapsed % 60);

    LinearLayout head = new LinearLayout(this);
    head.setOrientation(LinearLayout.HORIZONTAL);
    head.setGravity(Gravity.CENTER_VERTICAL);

    TextView title = new TextView(this);
    title.setText(tr("正在激活 " + modeLabel(selectedMode) + " 模式…",
                     "Activating " + modeLabel(selectedMode) + " Mode…"));
    title.setTextColor(p.onSecondaryContainer);
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    busyTimerTv = M3Widgets.badgePill(this, timerStr, p.primary, p.onPrimary);
    head.addView(busyTimerTv);
    card.addView(head);

    M3Widgets.M3ProgressBar bar = new M3Widgets.M3ProgressBar(this, p, 6);
    bar.setProgress((busyStage + 0.5f) / stages.length, true);
    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, M3Widgets.dp(this, 6));
    blp.topMargin = M3Widgets.dp(this, 12);
    blp.bottomMargin = M3Widgets.dp(this, 10);
    card.addView(bar.root, blp);

    for (int i = 0; i < stages.length; i++) {
      boolean done = i < busyStage;
      boolean active = i == busyStage;
      LinearLayout row = new LinearLayout(this);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      row.setClipChildren(false);
      row.setClipToPadding(false);
      row.setPadding(0, M3Widgets.dp(this, 2f), 0, M3Widgets.dp(this, 2f));

      // Dedicated 24dp slot gives generous margin on all 4 sides so pulsing dot is never clipped
      FrameLayout dotSlot = new FrameLayout(this);
      dotSlot.setClipChildren(false);
      dotSlot.setClipToPadding(false);

      if (active) {
        View halo = new View(this);
        halo.setBackground(M3Widgets.oval(this, M3Palette.withAlpha(p.primary, 68), 0, 0f));
        dotSlot.addView(halo, new FrameLayout.LayoutParams(
            M3Widgets.dp(this, 20), M3Widgets.dp(this, 20), Gravity.CENTER));
        M3Widgets.startPulse(halo);

        View core = new View(this);
        core.setBackground(M3Widgets.oval(this, p.primary, 0, 0f));
        dotSlot.addView(core, new FrameLayout.LayoutParams(
            M3Widgets.dp(this, 12), M3Widgets.dp(this, 12), Gravity.CENTER));
      } else {
        FrameLayout dot = new FrameLayout(this);
        int dotBg = done ? p.success : M3Palette.withAlpha(p.outline, 100);
        dot.setBackground(M3Widgets.oval(this, dotBg, 0, 0f));
        if (done) {
          ImageView ck = M3Widgets.iconView(this, "ic_check", 12, Color.WHITE);
          dot.addView(ck, new FrameLayout.LayoutParams(
              M3Widgets.dp(this, 12), M3Widgets.dp(this, 12), Gravity.CENTER));
        }
        dotSlot.addView(dot, new FrameLayout.LayoutParams(
            M3Widgets.dp(this, 18), M3Widgets.dp(this, 18), Gravity.CENTER));
      }
      row.addView(dotSlot, new LinearLayout.LayoutParams(M3Widgets.dp(this, 24), M3Widgets.dp(this, 24)));

      TextView st = new TextView(this);
      st.setText(stages[i]);
      st.setTextColor(done || active ? p.onSecondaryContainer : M3Palette.withAlpha(p.onSecondaryContainer, 140));
      st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
      st.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
      LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
      stlp.leftMargin = M3Widgets.dp(this, 8);
      row.addView(st, stlp);
      card.addView(row);
    }

    busySnipTv = new TextView(this);
    busySnipTv.setText(busyLastLine == null ? "" : busyLastLine);
    busySnipTv.setTextColor(p.onSurfaceVariant);
    busySnipTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
    busySnipTv.setTypeface(Typeface.MONOSPACE);
    busySnipTv.setMaxLines(2);
    busySnipTv.setEllipsize(TextUtils.TruncateAt.END);
    busySnipTv.setPadding(M3Widgets.dp(this, 10), M3Widgets.dp(this, 7), M3Widgets.dp(this, 10), M3Widgets.dp(this, 7));
    busySnipTv.setBackground(M3Widgets.roundRect(this, p.surfaceContainerLowest, 12f, 0, 0f));
    busySnipTv.setVisibility(busyLastLine != null && busyLastLine.length() > 0 ? View.VISIBLE : View.GONE);
    LinearLayout.LayoutParams snlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    snlp.topMargin = M3Widgets.dp(this, 10);
    card.addView(busySnipTv, snlp);

    LinearLayout jumpBtn = M3Widgets.pillButton(this, p, "ic_nav_terminal_outlined",
        tr("查看实时日志", "View Live Logs"), p.surfaceContainerLowest, p.primary, 0, 0f, false);
    jumpBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { showPage(PAGE_TERMINAL, true); }
    });
    LinearLayout.LayoutParams jlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    jlp.gravity = Gravity.END;
    jlp.topMargin = M3Widgets.dp(this, 10);
    card.addView(jumpBtn, jlp);
    return card;
  }

  LinearLayout buildGlanceTile(
      M3Palette p, String iconName, String label, String value, String sub, final Runnable onClick) {
    LinearLayout tile = M3Widgets.filledCard(this, p.surfaceContainerLow, 20f, 13, 13);
    if (onClick != null) {
      tile.setClickable(true);
      tile.setFocusable(true);
      tile.setBackground(M3Widgets.ripple(
          M3Widgets.roundRect(this, p.surfaceContainerLow, 20f, 0, 0f), p.rippleOnSurface));
      tile.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { onClick.run(); }
      });
    }

    LinearLayout head = new LinearLayout(this);
    head.setOrientation(LinearLayout.HORIZONTAL);
    head.setGravity(Gravity.CENTER_VERTICAL);
    ImageView iv = M3Widgets.iconView(this, iconName, 16, p.primary);
    head.addView(iv, new LinearLayout.LayoutParams(M3Widgets.dp(this, 16), M3Widgets.dp(this, 16)));
    TextView lbl = new TextView(this);
    lbl.setText(label);
    lbl.setTextColor(p.onSurfaceVariant);
    lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    lbl.setSingleLine(true);
    lbl.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    llp.leftMargin = M3Widgets.dp(this, 6);
    head.addView(lbl, llp);
    tile.addView(head);

    TextView val = new TextView(this);
    val.setText(value);
    val.setTextColor(p.onSurface);
    val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
    val.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    val.setSingleLine(true);
    val.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    vlp.topMargin = M3Widgets.dp(this, 8);
    tile.addView(val, vlp);

    TextView subTv = new TextView(this);
    subTv.setText(sub);
    subTv.setTextColor(p.onSurfaceVariant);
    subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
    subTv.setSingleLine(true);
    subTv.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    slp.topMargin = M3Widgets.dp(this, 2);
    tile.addView(subTv, slp);
    return tile;
  }

  LinearLayout buildModeOptionCard(
      M3Palette p, String iconName, String title, String tag, String desc,
      boolean selected, boolean warnTag, final Runnable onSelect) {
    LinearLayout card = new LinearLayout(this);
    card.setOrientation(LinearLayout.HORIZONTAL);
    card.setGravity(Gravity.CENTER_VERTICAL);
    card.setClickable(!busy);
    card.setFocusable(!busy);
    card.setPadding(M3Widgets.dp(this, 14), M3Widgets.dp(this, 14), M3Widgets.dp(this, 14), M3Widgets.dp(this, 14));
    int fill = selected ? p.secondaryContainer : p.surfaceContainerLowest;
    int stroke = selected ? p.primary : p.outlineVariant;
    float strokeW = selected ? 2f : 1f;
    card.setBackground(M3Widgets.ripple(M3Widgets.roundRect(this, fill, 20f, stroke, strokeW), p.rippleOnSurface));
    card.setAlpha(busy ? 0.6f : 1f);

    FrameLayout iconBox = new FrameLayout(this);
    iconBox.setBackground(M3Widgets.roundRect(this, selected ? p.primary : p.surfaceContainerHigh, 14f, 0, 0f));
    ImageView iv = M3Widgets.iconView(this, iconName, 20, selected ? p.onPrimary : p.onSurfaceVariant);
    iconBox.addView(iv, new FrameLayout.LayoutParams(M3Widgets.dp(this, 20), M3Widgets.dp(this, 20), Gravity.CENTER));
    card.addView(iconBox, new LinearLayout.LayoutParams(M3Widgets.dp(this, 40), M3Widgets.dp(this, 40)));

    LinearLayout mid = new LinearLayout(this);
    mid.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    mlp.leftMargin = M3Widgets.dp(this, 12);
    mlp.rightMargin = M3Widgets.dp(this, 10);
    card.addView(mid, mlp);

    LinearLayout tRow = new LinearLayout(this);
    tRow.setOrientation(LinearLayout.HORIZONTAL);
    tRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView tvTitle = new TextView(this);
    tvTitle.setText(title);
    tvTitle.setTextColor(selected ? p.onSecondaryContainer : p.onSurface);
    tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
    tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tvTitle.setSingleLine(true);
    tvTitle.setEllipsize(TextUtils.TruncateAt.END);
    tRow.addView(tvTitle);

    TextView pill = M3Widgets.badgePill(
        this, tag,
        warnTag ? p.warningContainer : p.primaryContainer,
        warnTag ? p.onWarningContainer : p.onPrimaryContainer);
    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    plp.leftMargin = M3Widgets.dp(this, 6);
    tRow.addView(pill, plp);
    mid.addView(tRow);

    TextView tvDesc = new TextView(this);
    tvDesc.setText(desc);
    tvDesc.setTextColor(p.onSurfaceVariant);
    tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    tvDesc.setLineSpacing(M3Widgets.dp(this, 2f), 1.0f);
    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    dlp.topMargin = M3Widgets.dp(this, 4);
    mid.addView(tvDesc, dlp);

    FrameLayout radio = new FrameLayout(this);
    if (selected) {
      radio.setBackground(M3Widgets.oval(this, p.primary, 0, 0f));
      ImageView ck = M3Widgets.iconView(this, "ic_check", 14, p.onPrimary);
      radio.addView(ck, new FrameLayout.LayoutParams(M3Widgets.dp(this, 14), M3Widgets.dp(this, 14), Gravity.CENTER));
      if (title.equals(lastPoppedMode)) {
        lastPoppedMode = "";
        radio.setScaleX(0.4f);
        radio.setScaleY(0.4f);
        radio.animate().scaleX(1f).scaleY(1f)
            .setDuration(260)
            .setInterpolator(new OvershootInterpolator(2.0f))
            .start();
      }
    } else {
      radio.setBackground(M3Widgets.oval(this, Color.TRANSPARENT, p.outline, 1.5f));
    }
    card.addView(radio, new LinearLayout.LayoutParams(M3Widgets.dp(this, 22), M3Widgets.dp(this, 22)));

    if (!busy) M3Widgets.attachPressScale(card, 0.985f);
    card.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { if (onSelect != null) onSelect.run(); }
    });
    return card;
  }

  // =========================================================================
  // PAGE 2: MODULES & ROOT TOOLBOX
  // =========================================================================
  void renderModulesPage() {
    if (modulesBody == null) return;
    modulesBody.removeAllViews();
    final M3Palette p = palette;
    final boolean rooted = envSnap.rooted;
    final boolean perm = SystemInspector.MODE_PERM.equals(envSnap.activeMode);

    // Pending soft-reboot banner
    if (rooted && (pendingSoftReboot || envSnap.hasPendingUpdate)) {
      LinearLayout banner = M3Widgets.filledCard(this, p.primaryContainer, 20f, 14, 12);
      LinearLayout row = new LinearLayout(this);
      row.setOrientation(LinearLayout.HORIZONTAL);
      row.setGravity(Gravity.CENTER_VERTICAL);
      TextView msg = new TextView(this);
      msg.setText(perm
          ? tr("检测到模块状态变更，重启手机后生效（永久 Root 无需重新激活）。",
               "Module changes pending; reboot the device to apply (no re-activation needed).")
          : tr("检测到模块状态变更或新装更新，点击软重启即可生效（无需重跑提权）。",
               "Module changes or updates pending. Tap Soft Reboot to apply without re-rooting."));
      msg.setTextColor(p.onPrimaryContainer);
      msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
      row.addView(msg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

      if (!perm) {
        LinearLayout btn = M3Widgets.pillButton(this, p, "ic_restart",
            tr("软重启", "Soft Reboot"), p.primary, p.onPrimary, 0, 0f, false);
        btn.setOnClickListener(new View.OnClickListener() {
          public void onClick(View v) { confirmSoftReboot(); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = M3Widgets.dp(this, 8);
        row.addView(btn, blp);
      }
      banner.addView(row);
      LinearLayout.LayoutParams banLp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      banLp.bottomMargin = M3Widgets.dp(this, 14);
      modulesBody.addView(banner, banLp);
    }

    // Section 1: Installed KernelSU Modules
    LinearLayout modHead = new LinearLayout(this);
    modHead.setOrientation(LinearLayout.HORIZONTAL);
    modHead.setGravity(Gravity.CENTER_VERTICAL);
    TextView sec1 = M3Widgets.sectionTitle(this, p,
        perm ? tr("Magisk 模块 (/data/adb/modules)", "Magisk Modules (/data/adb/modules)")
             : tr("KernelSU 模块管理 (/data/adb/modules)", "KernelSU Modules (/data/adb/modules)"));
    modHead.addView(sec1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    if (rooted) {
      TextView cntPill = M3Widgets.badgePill(this,
          modulesList.size() + tr(" 个", ""), p.secondaryContainer, p.onSecondaryContainer);
      modHead.addView(cntPill);
    }
    LinearLayout.LayoutParams mhLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    mhLp.leftMargin = M3Widgets.dp(this, 4);
    mhLp.bottomMargin = M3Widgets.dp(this, 8);
    modulesBody.addView(modHead, mhLp);

    if (!rooted) {
      LinearLayout empty = M3Widgets.filledCard(this, p.surfaceContainerLow, 24f, 18, 20);
      empty.setGravity(Gravity.CENTER_HORIZONTAL);
      ImageView iv = M3Widgets.iconView(this, "ic_nav_modules_outlined", 34, p.onSurfaceVariant);
      empty.addView(iv);
      TextView et = new TextView(this);
      et.setText(tr("激活临时 Root 后可管理模块", "Activate Root to Manage Modules"));
      et.setTextColor(p.onSurface);
      et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
      et.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
      et.setGravity(Gravity.CENTER);
      LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      etlp.topMargin = M3Widgets.dp(this, 10);
      empty.addView(et, etlp);

      TextView es = new TextView(this);
      es.setText(tr("未获取权限时无法访问 /data/adb/modules。返回主页激活 KernelSU 模式后，可在此实时开关 Zygisk Next、LSPosed、Device Faker 等模块。",
                    "Root access is required to read /data/adb/modules. Activate KernelSU mode on Home to toggle Zygisk Next, LSPosed, Device Faker, and other modules."));
      es.setTextColor(p.onSurfaceVariant);
      es.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
      es.setGravity(Gravity.CENTER);
      es.setLineSpacing(M3Widgets.dp(this, 2.5f), 1.0f);
      LinearLayout.LayoutParams eslp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      eslp.topMargin = M3Widgets.dp(this, 6);
      empty.addView(es, eslp);

      LinearLayout goBtn = M3Widgets.tonalButton(this, p, "ic_bolt", tr("前往主页激活", "Go to Home"));
      goBtn.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { showPage(PAGE_HOME, true); }
      });
      LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      glp.topMargin = M3Widgets.dp(this, 14);
      empty.addView(goBtn, glp);
      modulesBody.addView(empty);
    } else if (modulesList.isEmpty()) {
      LinearLayout empty = M3Widgets.filledCard(this, p.surfaceContainerLow, 20f, 16, 16);
      TextView et = new TextView(this);
      et.setText(perm
          ? tr("当前未安装模块（/data/adb/modules 为空）。可通过 Magisk 管理器刷入模块 ZIP 包。",
               "No modules installed (/data/adb/modules is empty). Flash module ZIPs via Magisk Manager.")
          : tr("当前未安装 KernelSU 模块（/data/adb/modules 为空）。可通过 KernelSU 管理器刷入模块 ZIP 包。",
               "No KernelSU modules installed (/data/adb/modules is empty). Flash module ZIPs via KernelSU Manager."));
      et.setTextColor(p.onSurfaceVariant);
      et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
      empty.addView(et);
      modulesBody.addView(empty);
    } else {
      for (int i = 0; i < modulesList.size(); i++) {
        LinearLayout mCard = buildModuleCard(p, modulesList.get(i));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (i > 0) lp.topMargin = M3Widgets.dp(this, 10);
        modulesBody.addView(mCard, lp);
      }
    }

    // Section 2: Root Toolbox
    TextView sec2 = M3Widgets.sectionTitle(this, p, tr("实用工具箱", "Root Toolbox"));
    LinearLayout.LayoutParams s2lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    s2lp.topMargin = M3Widgets.dp(this, 22);
    s2lp.leftMargin = M3Widgets.dp(this, 4);
    s2lp.bottomMargin = M3Widgets.dp(this, 8);
    modulesBody.addView(sec2, s2lp);

    LinearLayout toolCard = M3Widgets.filledCard(this, p.surfaceContainerLow, 24f, 14, 6);

    if (perm) {
      addToolRow(toolCard, p, "ic_open_external",
          tr("打开 Magisk 管理器", "Open Magisk Manager"),
          envSnap.magiskManagerInstalled
              ? (tr("已安装 ", "Installed ") + envSnap.magiskManagerVersion)
              : tr("未安装（com.topjohnwu.magisk）", "Not installed (com.topjohnwu.magisk)"),
          true, false, new Runnable() {
            public void run() { openMagiskManager(); }
          });
    } else {
      addToolRow(toolCard, p, "ic_open_external",
          tr("打开 KernelSU 管理器", "Open KernelSU Manager"),
          envSnap.ksuManagerInstalled
              ? (tr("已安装 ", "Installed ") + envSnap.ksuManagerVersion)
              : tr("未安装（激活 KernelSU 时自动安装）", "Not installed (auto-installed on activation)"),
          true, false, new Runnable() {
            public void run() { openManager(); }
          });

      addToolRow(toolCard, p, "ic_build",
          tr("安装 / 修复兼容版管理器", "Install / Repair Bundled Manager"),
          tr("静默安装内置 v3.1.0 (32302) 补丁版，解决误升级导致无模块页问题",
             "Silently installs bundled v3.1.0 (32302) build matching UAPI v6"),
          rooted, true, new Runnable() {
            public void run() { confirmReinstallManager(); }
          });

      addToolRow(toolCard, p, "ic_refresh",
          tr("重新运行模块激活脚本", "Re-run Module Activation Script"),
          tr("安全执行 ksud post-fs-data / services（不重启系统界面）",
             "Runs ksud post-fs-data / services safely without restarting UI"),
          rooted, true, new Runnable() {
            public void run() { runModuleActivationScript(); }
          });
    }

    String rtLabel = envSnap.systemRuntime.length() > 0 ? envSnap.systemRuntime : tr("未知", "Unknown");
    String mpVal = envSnap.mapleProp.length() == 0 ? "0" : envSnap.mapleProp;
    String mapleSub = tr("当前运行：", "Runtime: ") + rtLabel + " · persist.mygote.ss.disable=" + mpVal
        + ("1".equals(envSnap.mapleProp) ? tr("（已启用 ART）", " (ART enabled)") : tr("（点击写入 ART 配置）", " (Tap to force ART)"));
    addToolRow(toolCard, p, "ic_kernel",
        tr("华为 ART / Maple 运行时适配", "Huawei ART / Maple Runtime"),
        mapleSub, rooted, true, new Runnable() {
          public void run() { toggleMapleArtProp(); }
        });

    addToolRow(toolCard, p, "ic_shield_check",
        tr("SELinux 运行模式切换", "Toggle SELinux Mode"),
        tr("当前状态：", "Current: ") + envSnap.selinux + (perm
            ? tr("（永久 Root（Magisk）模式下不支持切换）", " (Toggle unavailable in Permanent Root mode)")
            : tr("（点击切换 Permissive / Enforcing；本机内核 getenforce 恒显示 Enforcing）", " (Tap to toggle; kernel getenforce is fixed at Enforcing)")),
        rooted && !perm, true, new Runnable() {
          public void run() { toggleSelinuxMode(); }
        });

    modulesBody.addView(toolCard);
    if (animateModulesEntrance) {
      animateModulesEntrance = false;
      M3Widgets.animateStaggeredEntrance(modulesBody);
    }
  }

  LinearLayout buildModuleCard(M3Palette p, final SystemInspector.ModuleInfo mod) {
    LinearLayout card = M3Widgets.filledCard(this, p.surfaceContainerLow, 20f, 14, 13);

    LinearLayout top = new LinearLayout(this);
    top.setOrientation(LinearLayout.HORIZONTAL);
    top.setGravity(Gravity.CENTER_VERTICAL);

    LinearLayout infoCol = new LinearLayout(this);
    infoCol.setOrientation(LinearLayout.VERTICAL);

    TextView tvName = new TextView(this);
    tvName.setText(mod.name);
    tvName.setTextColor(p.onSurface);
    tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
    tvName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    tvName.setSingleLine(true);
    tvName.setEllipsize(TextUtils.TruncateAt.END);
    infoCol.addView(tvName);

    String meta = (mod.version.length() > 0 ? mod.version : "v?")
        + (mod.author.length() > 0 ? (" · " + mod.author) : "");
    TextView tvMeta = new TextView(this);
    tvMeta.setText(meta);
    tvMeta.setTextColor(p.onSurfaceVariant);
    tvMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
    tvMeta.setSingleLine(true);
    tvMeta.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    mlp.topMargin = M3Widgets.dp(this, 2);
    infoCol.addView(tvMeta, mlp);

    top.addView(infoCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    if (!mod.newInstall && !mod.remove) {
      final M3Widgets.M3Switch sw = new M3Widgets.M3Switch(this, p, !mod.disabled);
      LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(
          M3Widgets.dp(this, 52), M3Widgets.dp(this, 32));
      swlp.leftMargin = M3Widgets.dp(this, 10);
      sw.setOnCheckedChangeListener(new M3Widgets.M3Switch.OnCheckedChangeListener() {
        public void onCheckedChanged(final M3Widgets.M3Switch s, final boolean isChecked) {
          s.setEnabled(false);
          new Thread(new Runnable() { public void run() {
            final boolean ok = SystemInspector.setModuleEnabled(mod.id, isChecked);
            ui.post(new Runnable() { public void run() {
              s.setEnabled(true);
              if (ok) {
                mod.disabled = !isChecked;
                pendingSoftReboot = true;
                final boolean permMode = SystemInspector.MODE_PERM.equals(envSnap.activeMode);
                Toast.makeText(MainActivity.this,
                    mod.name + (isChecked
                        ? (permMode ? tr(" 已启用（重启后生效）", " enabled (reboot to apply)")
                                    : tr(" 已启用（软重启生效）", " enabled (soft reboot to apply)"))
                        : (permMode ? tr(" 已禁用（重启后生效）", " disabled (reboot to apply)")
                                    : tr(" 已禁用（软重启生效）", " disabled (soft reboot to apply)"))),
                    Toast.LENGTH_SHORT).show();
                renderModulesPage();
                updateNavBadges();
              } else {
                s.setChecked(!isChecked, true);
                Toast.makeText(MainActivity.this, tr("切换模块状态失败", "Failed to toggle module"), Toast.LENGTH_SHORT).show();
              }
            }});
          }}).start();
        }
      });
      top.addView(sw.root, swlp);
    }
    card.addView(top);

    if (mod.description.length() > 0) {
      TextView tvDesc = new TextView(this);
      tvDesc.setText(mod.description);
      tvDesc.setTextColor(p.onSurfaceVariant);
      tvDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
      tvDesc.setMaxLines(2);
      tvDesc.setEllipsize(TextUtils.TruncateAt.END);
      tvDesc.setLineSpacing(M3Widgets.dp(this, 2f), 1.0f);
      LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      dlp.topMargin = M3Widgets.dp(this, 7);
      card.addView(tvDesc, dlp);
    }

    LinearLayout tags = new LinearLayout(this);
    tags.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    tlp.topMargin = M3Widgets.dp(this, 8);
    if (mod.newInstall || mod.hasUpdate) {
      tags.addView(M3Widgets.badgePill(this, SystemInspector.MODE_PERM.equals(envSnap.activeMode)
          ? tr("待重启生效", "Reboot Required") : tr("待软重启生效", "Reboot Required"), p.primaryContainer, p.onPrimaryContainer));
    } else if (mod.remove) {
      tags.addView(M3Widgets.badgePill(this, tr("待移除", "Pending Removal"), p.errorContainer, p.onErrorContainer));
    } else if (mod.disabled) {
      tags.addView(M3Widgets.badgePill(this, tr("已禁用", "Disabled"), p.surfaceContainerHighest, p.onSurfaceVariant));
    } else {
      tags.addView(M3Widgets.badgePill(this, tr("已启用", "Enabled"), p.successContainer, p.onSuccessContainer));
    }
    if (mod.hasWebUi) {
      TextView web = M3Widgets.badgePill(this, "WebUI", p.tertiaryContainer, p.onTertiaryContainer);
      LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      wlp.leftMargin = M3Widgets.dp(this, 6);
      tags.addView(web, wlp);
    }
    card.addView(tags, tlp);
    return card;
  }

  void addToolRow(
      LinearLayout parent, M3Palette p, String iconName, String title, String subtitle,
      boolean enabled, boolean addDivider, final Runnable onClick) {
    if (addDivider) {
      View div = new View(this);
      div.setBackgroundColor(p.outlineVariant);
      LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, M3Widgets.dp(this, 0.5f)));
      dlp.leftMargin = M3Widgets.dp(this, 44);
      parent.addView(div, dlp);
    }
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setClickable(enabled);
    row.setFocusable(enabled);
    row.setAlpha(enabled ? 1f : 0.45f);
    row.setPadding(M3Widgets.dp(this, 6), M3Widgets.dp(this, 12), M3Widgets.dp(this, 6), M3Widgets.dp(this, 12));
    row.setBackground(M3Widgets.ripple(M3Widgets.roundRect(this, Color.TRANSPARENT, 14f, 0, 0f), p.rippleOnSurface));

    FrameLayout icBox = new FrameLayout(this);
    icBox.setBackground(M3Widgets.roundRect(this, p.secondaryContainer, 12f, 0, 0f));
    ImageView iv = M3Widgets.iconView(this, iconName, 18, p.onSecondaryContainer);
    icBox.addView(iv, new FrameLayout.LayoutParams(M3Widgets.dp(this, 18), M3Widgets.dp(this, 18), Gravity.CENTER));
    row.addView(icBox, new LinearLayout.LayoutParams(M3Widgets.dp(this, 36), M3Widgets.dp(this, 36)));

    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    clp.leftMargin = M3Widgets.dp(this, 12);
    row.addView(col, clp);

    TextView t1 = new TextView(this);
    t1.setText(title);
    t1.setTextColor(p.onSurface);
    t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
    t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    col.addView(t1);

    TextView t2 = new TextView(this);
    t2.setText(enabled ? subtitle : (subtitle + tr(" · 需先激活 Root", " · Requires Root")));
    t2.setTextColor(p.onSurfaceVariant);
    t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
    LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    t2lp.topMargin = M3Widgets.dp(this, 2);
    col.addView(t2, t2lp);

    if (enabled && onClick != null) {
      row.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { onClick.run(); }
      });
    }
    parent.addView(row);
  }

  // =========================================================================
  // PAGE 3: TERMINAL & DIAGNOSTIC LOGS
  // =========================================================================
  LinearLayout buildTerminalPage(final M3Palette p) {
    LinearLayout page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setPadding(M3Widgets.dp(this, 16), M3Widgets.dp(this, 4), M3Widgets.dp(this, 16), M3Widgets.dp(this, 12));

    // Action bar
    LinearLayout header = new LinearLayout(this);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);

    TextView title = new TextView(this);
    title.setText(tr("终端与日志", "Terminal & Logs"));
    title.setTextColor(p.onSurface);
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    FrameLayout copyBtn = M3Widgets.iconButton(this, p, "ic_copy", tr("复制日志", "Copy logs"), p.onSurfaceVariant);
    copyBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { copyText("KirinSU Logs", logBuffer); }
    });
    header.addView(copyBtn);

    FrameLayout clearBtn = M3Widgets.iconButton(this, p, "ic_delete", tr("清空日志", "Clear logs"), p.onSurfaceVariant);
    clearBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { setLog(""); }
    });
    header.addView(clearBtn);

    btnExport = M3Widgets.pillButton(this, p, "ic_download",
        exporting ? tr("采集中…", "Collecting…") : tr("导出", "Export"),
        p.primary, p.onPrimary, 0, 0f, false);
    btnExportLabel = (TextView) btnExport.getChildAt(btnExport.getChildCount() - 1);
    btnExport.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { startExportLog(); }
    });
    LinearLayout.LayoutParams exlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    exlp.leftMargin = M3Widgets.dp(this, 4);
    header.addView(btnExport, exlp);
    page.addView(header);

    // Quick Command Chips
    HorizontalScrollView chipScroll = new HorizontalScrollView(this);
    chipScroll.setHorizontalScrollBarEnabled(false);
    quickCmdRow = new LinearLayout(this);
    quickCmdRow.setOrientation(LinearLayout.HORIZONTAL);
    quickCmdRow.setGravity(Gravity.CENTER_VERTICAL);
    String[] labels = quickCmdLabels();
    for (int i = 0; i < QUICK_CMDS.length; i++) {
      final String cmd = QUICK_CMDS[i];
      LinearLayout chip = M3Widgets.assistChip(this, p, null, labels[i]);
      chip.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          if (envSnap.rooted) {
            if (!commandBusy) runCommand(cmd);
          } else {
            cmdInput.setText(cmd);
            Toast.makeText(MainActivity.this,
                tr("请先在主页激活 Root 后再执行命令", "Activate Root on Home first"),
                Toast.LENGTH_SHORT).show();
          }
        }
      });
      LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      if (i > 0) clp.leftMargin = M3Widgets.dp(this, 6);
      quickCmdRow.addView(chip, clp);
    }
    chipScroll.addView(quickCmdRow);
    LinearLayout.LayoutParams cslp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    cslp.topMargin = M3Widgets.dp(this, 8);
    cslp.bottomMargin = M3Widgets.dp(this, 10);
    page.addView(chipScroll, cslp);

    // Terminal output surface
    logScroll = new ScrollView(this);
    logScroll.setBackground(M3Widgets.roundRect(this, p.surfaceContainerLowest, 20f, p.outlineVariant, 1f));
    logScroll.setPadding(M3Widgets.dp(this, 13), M3Widgets.dp(this, 11), M3Widgets.dp(this, 13), M3Widgets.dp(this, 11));
    logScroll.setVerticalScrollBarEnabled(true);

    logView = new TextView(this);
    logView.setTextColor(p.onSurface);
    logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
    logView.setTypeface(Typeface.MONOSPACE);
    logView.setTextIsSelectable(true);
    logView.setLineSpacing(M3Widgets.dp(this, 2f), 1.08f);
    logView.setText(logBuffer);
    logScroll.addView(logView);
    page.addView(logScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

    // Bottom command bar
    LinearLayout cmdBar = new LinearLayout(this);
    cmdBar.setOrientation(LinearLayout.HORIZONTAL);
    cmdBar.setGravity(Gravity.CENTER_VERTICAL);
    cmdBar.setPadding(M3Widgets.dp(this, 10), M3Widgets.dp(this, 6), M3Widgets.dp(this, 6), M3Widgets.dp(this, 6));
    cmdBar.setBackground(M3Widgets.roundRect(this, p.surfaceContainerHigh, 24f, 0, 0f));

    TextView prompt = new TextView(this);
    prompt.setText("#");
    prompt.setTextColor(p.primary);
    prompt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
    prompt.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
    prompt.setPadding(M3Widgets.dp(this, 4), 0, M3Widgets.dp(this, 6), 0);
    cmdBar.addView(prompt);

    cmdInput = new EditText(this);
    cmdInput.setText(inputDraft);
    cmdInput.setTextColor(p.onSurface);
    cmdInput.setHintTextColor(p.onSurfaceVariant);
    cmdInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
    cmdInput.setSingleLine(true);
    cmdInput.setBackground(null);
    cmdInput.setImeOptions(EditorInfo.IME_ACTION_GO);
    cmdInput.setPadding(M3Widgets.dp(this, 4), M3Widgets.dp(this, 8), M3Widgets.dp(this, 4), M3Widgets.dp(this, 8));
    cmdInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
      public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
        if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
            || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
          if (!commandBusy && envSnap.rooted) runCommand(cmdInput.getText().toString());
          return true;
        }
        return false;
      }
    });
    cmdBar.addView(cmdInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    FrameLayout histBtn = M3Widgets.iconButton(this, p, "ic_history", tr("上一条历史命令", "Previous command"), p.onSurfaceVariant);
    histBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        if (cmdHistory.isEmpty()) {
          Toast.makeText(MainActivity.this, tr("暂无历史命令", "No command history"), Toast.LENGTH_SHORT).show();
          return;
        }
        if (cmdHistoryIdx < 0) cmdHistoryIdx = cmdHistory.size() - 1;
        else cmdHistoryIdx = (cmdHistoryIdx - 1 + cmdHistory.size()) % cmdHistory.size();
        cmdInput.setText(cmdHistory.get(cmdHistoryIdx));
        cmdInput.setSelection(cmdInput.getText().length());
      }
    });
    cmdBar.addView(histBtn);

    btnRunCmd = M3Widgets.pillButton(this, p, "ic_send", tr("执行", "Run"), p.primary, p.onPrimary, 0, 0f, false);
    btnRunCmd.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        if (!envSnap.rooted) {
          Toast.makeText(MainActivity.this, tr("请先激活 Root", "Activate Root first"), Toast.LENGTH_SHORT).show();
          return;
        }
        if (!commandBusy) runCommand(cmdInput.getText().toString());
      }
    });
    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    rlp.leftMargin = M3Widgets.dp(this, 4);
    cmdBar.addView(btnRunCmd, rlp);

    LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    cblp.topMargin = M3Widgets.dp(this, 10);
    page.addView(cmdBar, cblp);
    return page;
  }

  void refreshTerminalControls() {
    if (cmdInput == null || btnRunCmd == null) return;
    boolean rooted = envSnap.rooted;
    cmdInput.setEnabled(rooted);
    cmdInput.setHint(rooted ? tr("输入 root 命令，如 id", "Run root command, e.g. id")
                            : tr("激活 Root 后可执行终端命令", "Activate Root to run commands"));
    btnRunCmd.setEnabled(rooted);
    btnRunCmd.setAlpha(rooted ? 1f : 0.45f);
  }

  // =========================================================================
  // PAGE 4: DEVICE TELEMETRY & MATERIAL YOU SETTINGS
  // =========================================================================
  void renderDevicePage() {
    if (deviceBody == null) return;
    deviceBody.removeAllViews();
    final M3Palette p = palette;

    // Section 1: Material You Appearance
    TextView sec1 = M3Widgets.sectionTitle(this, p, tr("Material You 外观与偏好", "Material You Appearance"));
    LinearLayout.LayoutParams s1lp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    s1lp.leftMargin = M3Widgets.dp(this, 4);
    s1lp.bottomMargin = M3Widgets.dp(this, 8);
    deviceBody.addView(sec1, s1lp);

    LinearLayout prefCard = M3Widgets.filledCard(this, p.surfaceContainerLow, 24f, 16, 16);

    TextView tmLbl = new TextView(this);
    tmLbl.setText(tr("深浅色模式", "Theme Mode"));
    tmLbl.setTextColor(p.onSurface);
    tmLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
    tmLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    prefCard.addView(tmLbl);

    int tmIdx = M3Palette.THEME_LIGHT.equals(themeMode) ? 1 : (M3Palette.THEME_DARK.equals(themeMode) ? 2 : 0);
    String[] tmLabels = en ? new String[] { "System", "Light", "Dark" } : new String[] { "跟随系统", "浅色", "深色" };
    LinearLayout seg = M3Widgets.segmentedSelector(
        this, p, tmLabels, tmIdx,
        new M3Widgets.OnSegmentSelected() {
          public void onSelect(int idx) {
            String next = idx == 1 ? M3Palette.THEME_LIGHT : (idx == 2 ? M3Palette.THEME_DARK : M3Palette.THEME_SYSTEM);
            if (!next.equals(themeMode)) {
              themeMode = next;
              getSharedPreferences("noh", MODE_PRIVATE).edit().putString("theme_mode", themeMode).apply();
              rebuildUi(true);
            }
          }
        });
    LinearLayout.LayoutParams seglp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, M3Widgets.dp(this, 40));
    seglp.topMargin = M3Widgets.dp(this, 10);
    prefCard.addView(seg, seglp);

    TextView sdLbl = new TextView(this);
    sdLbl.setText(tr("主题色板（当前：" + p.seedName + "）", "Color Palette (" + p.seedName + ")"));
    sdLbl.setTextColor(p.onSurface);
    sdLbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
    sdLbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    LinearLayout.LayoutParams sdlblp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    sdlblp.topMargin = M3Widgets.dp(this, 16);
    prefCard.addView(sdLbl, sdlblp);

    LinearLayout swatchRow = new LinearLayout(this);
    swatchRow.setOrientation(LinearLayout.HORIZONTAL);
    swatchRow.setGravity(Gravity.CENTER_VERTICAL);
    String[] seeds = new String[] {
        M3Palette.SEED_INDIGO, M3Palette.SEED_EMERALD, M3Palette.SEED_VIOLET, M3Palette.SEED_CORAL
    };
    for (int i = 0; i < seeds.length; i++) {
      final String sk = seeds[i];
      boolean cur = sk.equals(seedKey);
      LinearLayout swCol = new LinearLayout(this);
      swCol.setOrientation(LinearLayout.VERTICAL);
      swCol.setGravity(Gravity.CENTER_HORIZONTAL);
      swCol.setClickable(true);
      swCol.setFocusable(true);
      swCol.setPadding(M3Widgets.dp(this, 4), M3Widgets.dp(this, 6), M3Widgets.dp(this, 4), M3Widgets.dp(this, 4));
      swCol.setBackground(M3Widgets.ripple(M3Widgets.roundRect(this, Color.TRANSPARENT, 14f, 0, 0f), p.rippleOnSurface));

      FrameLayout circle = new FrameLayout(this);
      circle.setBackground(M3Widgets.oval(this, M3Palette.seedPreviewColor(sk),
          cur ? p.onSurface : Color.TRANSPARENT, cur ? 2.5f : 0f));
      if (cur) {
        ImageView ck = M3Widgets.iconView(this, "ic_check", 18, Color.WHITE);
        circle.addView(ck, new FrameLayout.LayoutParams(M3Widgets.dp(this, 18), M3Widgets.dp(this, 18), Gravity.CENTER));
      }
      swCol.addView(circle, new LinearLayout.LayoutParams(M3Widgets.dp(this, 36), M3Widgets.dp(this, 36)));

      TextView sn = new TextView(this);
      sn.setText(M3Palette.seedDisplayName(sk, en));
      sn.setTextColor(cur ? p.primary : p.onSurfaceVariant);
      sn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
      sn.setTypeface(Typeface.create("sans-serif-medium", cur ? Typeface.BOLD : Typeface.NORMAL));
      LinearLayout.LayoutParams snlp = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
      snlp.topMargin = M3Widgets.dp(this, 5);
      swCol.addView(sn, snlp);

      swCol.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          if (!sk.equals(seedKey)) {
            seedKey = sk;
            getSharedPreferences("noh", MODE_PRIVATE).edit().putString("seed_theme", seedKey).apply();
            rebuildUi(true);
          }
        }
      });
      swatchRow.addView(swCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }
    LinearLayout.LayoutParams swrlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    swrlp.topMargin = M3Widgets.dp(this, 8);
    prefCard.addView(swatchRow, swrlp);

    // Keep screen on switch
    View div = new View(this);
    div.setBackgroundColor(p.outlineVariant);
    LinearLayout.LayoutParams divlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, M3Widgets.dp(this, 0.5f)));
    divlp.topMargin = M3Widgets.dp(this, 12);
    divlp.bottomMargin = M3Widgets.dp(this, 12);
    prefCard.addView(div, divlp);

    LinearLayout keepRow = new LinearLayout(this);
    keepRow.setOrientation(LinearLayout.HORIZONTAL);
    keepRow.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout keepCol = new LinearLayout(this);
    keepCol.setOrientation(LinearLayout.VERTICAL);
    TextView kt1 = new TextView(this);
    kt1.setText(tr("保持屏幕常亮", "Keep Screen On"));
    kt1.setTextColor(p.onSurface);
    kt1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
    kt1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    keepCol.addView(kt1);
    TextView kt2 = new TextView(this);
    kt2.setText(tr("提权或查看日志期间防止自动息屏", "Prevent sleep while activating root or viewing logs"));
    kt2.setTextColor(p.onSurfaceVariant);
    kt2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
    keepCol.addView(kt2);
    keepRow.addView(keepCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    M3Widgets.M3Switch keepSw = new M3Widgets.M3Switch(this, p, keepScreenOn);
    keepSw.setOnCheckedChangeListener(new M3Widgets.M3Switch.OnCheckedChangeListener() {
      public void onCheckedChanged(M3Widgets.M3Switch sw, boolean isChecked) {
        keepScreenOn = isChecked;
        getSharedPreferences("noh", MODE_PRIVATE).edit().putBoolean("keep_screen_on", keepScreenOn).apply();
        applyScreenOnFlag();
      }
    });
    keepRow.addView(keepSw.root);
    prefCard.addView(keepRow);
    deviceBody.addView(prefCard);

    // Section 2: Hardware & Kernel Telemetry
    LinearLayout hwHead = new LinearLayout(this);
    hwHead.setOrientation(LinearLayout.HORIZONTAL);
    hwHead.setGravity(Gravity.CENTER_VERTICAL);
    TextView sec2 = M3Widgets.sectionTitle(this, p, tr("设备与内核指纹", "Device & Kernel Fingerprint"));
    hwHead.addView(sec2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    LinearLayout copyInfoBtn = M3Widgets.assistChip(this, p, "ic_copy", tr("复制摘要", "Copy"));
    copyInfoBtn.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { copyText("Device Info", buildDeviceSummaryText()); }
    });
    hwHead.addView(copyInfoBtn);
    LinearLayout.LayoutParams hhlp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    hhlp.topMargin = M3Widgets.dp(this, 20);
    hhlp.leftMargin = M3Widgets.dp(this, 4);
    hhlp.bottomMargin = M3Widgets.dp(this, 8);
    deviceBody.addView(hwHead, hhlp);

    LinearLayout hwCard = M3Widgets.filledCard(this, p.surfaceContainerLow, 24f, 16, 16);

    if (envSnap.memTotalKb > 0) {
      long used = Math.max(0L, envSnap.memTotalKb - envSnap.memAvailKb);
      float frac = (float) used / (float) envSnap.memTotalKb;
      addProgressMetric(hwCard, p, tr("运行内存 (RAM)", "Memory (RAM)"),
          SystemInspector.formatGb(used) + " / " + SystemInspector.formatGb(envSnap.memTotalKb)
              + " (" + (int) (frac * 100) + "%)", frac);
    }
    if (envSnap.batteryPct >= 0) {
      String bLabel = envSnap.batteryPct + "% · "
          + (envSnap.batteryCharging ? tr("充电中", "Charging") : tr("放电中", "Discharging"))
          + String.format(Locale.US, " · %.1f℃", envSnap.batteryTempC);
      addProgressMetric(hwCard, p, tr("电池状态", "Battery"), bLabel, envSnap.batteryPct / 100f);
    }

    String modelLine = Build.MODEL + " (" + Build.DEVICE + ") · " + Build.MANUFACTURER;
    String disp = Build.DISPLAY == null ? tr("未知", "Unknown") : Build.DISPLAY;
    if (Build.MODEL != null && disp.startsWith(Build.MODEL + " ")) disp = disp.substring(Build.MODEL.length() + 1);
    String patch = Build.VERSION.SECURITY_PATCH == null ? tr("未知", "Unknown") : Build.VERSION.SECURITY_PATCH;
    String wvVal = envSnap.webviewVersion.length() > 0 ? envSnap.webviewVersion : tr("未知", "Unknown");

    addKvRow(hwCard, p, tr("设备机型", "Model"), modelLine);
    addKvRow(hwCard, p, tr("处理器", "SoC / ABI"),
        "Kirin 9000 · " + Runtime.getRuntime().availableProcessors() + tr(" 核 · ", " cores · ") + SystemInspector.abiText());
    addKvRow(hwCard, p, tr("系统版本", "OS"),
        SystemInspector.emuiShort() + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")");
    addKvRow(hwCard, p, tr("固件构建", "Build"), disp + tr(" · 补丁 ", " · Patch ") + patch);
    addKvRow(hwCard, p, tr("内核版本", "Kernel"), SystemInspector.kernelFullText());
    addKvRow(hwCard, p, "WebView", "com.huawei.webview " + wvVal);
    addKvRow(hwCard, p, tr("屏幕参数", "Display"), SystemInspector.screenInfo(this, en));
    addKvRow(hwCard, p, tr("开机时长", "Uptime"), SystemInspector.formatUptime(envSnap.uptimeSeconds, en));
    deviceBody.addView(hwCard);
    if (animateDeviceEntrance) {
      animateDeviceEntrance = false;
      M3Widgets.animateStaggeredEntrance(deviceBody);
    }
  }

  void addProgressMetric(LinearLayout parent, M3Palette p, String label, String valText, float frac) {
    LinearLayout head = new LinearLayout(this);
    head.setOrientation(LinearLayout.HORIZONTAL);
    TextView l = new TextView(this);
    l.setText(label);
    l.setTextColor(p.onSurfaceVariant);
    l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    head.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    TextView v = new TextView(this);
    v.setText(valText);
    v.setTextColor(p.onSurface);
    v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    v.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
    head.addView(v);
    parent.addView(head);

    M3Widgets.M3ProgressBar bar = new M3Widgets.M3ProgressBar(this, p, 6);
    bar.setProgress(frac, true);
    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, M3Widgets.dp(this, 6));
    blp.topMargin = M3Widgets.dp(this, 5);
    blp.bottomMargin = M3Widgets.dp(this, 12);
    parent.addView(bar.root, blp);
  }

  void addKvRow(LinearLayout parent, M3Palette p, String key, String value) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setPadding(0, M3Widgets.dp(this, 4.5f), 0, M3Widgets.dp(this, 4.5f));
    TextView k = new TextView(this);
    k.setText(key);
    k.setTextColor(p.onSurfaceVariant);
    k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    row.addView(k, new LinearLayout.LayoutParams(M3Widgets.dp(this, 68), ViewGroup.LayoutParams.WRAP_CONTENT));

    TextView v = new TextView(this);
    v.setText(value == null ? tr("未知", "Unknown") : value);
    v.setTextColor(p.onSurface);
    v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
    v.setTextIsSelectable(true);
    row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    parent.addView(row);
  }

  String buildDeviceSummaryText() {
    return "KirinSU " + SystemInspector.appVersionLabel(this) + "\n"
        + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.DEVICE + ")\n"
        + "OS: " + SystemInspector.emuiShort() + " / Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
        + "Build: " + Build.DISPLAY + " (Patch " + Build.VERSION.SECURITY_PATCH + ")\n"
        + "Kernel: " + SystemInspector.kernelFullText() + "\n"
        + "WebView: " + envSnap.webviewVersion + "\n"
        + "Root: " + (envSnap.rooted ? ("Active (" + modeLabel(envSnap.activeMode) + ")") : "Inactive") + "\n";
  }

  // =========================================================================
  // DIALOGS & ACTIONS
  // =========================================================================
  void showLanguageDialog() {
    String cur = I18n.getLangPref(this);
    List<M3Widgets.ActionOption> opts = new ArrayList<M3Widgets.ActionOption>();
    opts.add(new M3Widgets.ActionOption("ic_language", "跟随系统 · System",
        I18n.LANG_SYSTEM.equals(cur) ? tr("当前已选", "Selected") : tr("跟随设备系统语言", "Follow device language"),
        false, new Runnable() {
          public void run() { applyLanguage(I18n.LANG_SYSTEM); }
        }));
    opts.add(new M3Widgets.ActionOption("ic_language", "简体中文",
        I18n.LANG_ZH.equals(cur) ? tr("当前已选", "Selected") : "Simplified Chinese",
        false, new Runnable() {
          public void run() { applyLanguage(I18n.LANG_ZH); }
        }));
    opts.add(new M3Widgets.ActionOption("ic_language", "English",
        I18n.LANG_EN.equals(cur) ? tr("当前已选", "Selected") : "Switch interface to English",
        false, new Runnable() {
          public void run() { applyLanguage(I18n.LANG_EN); }
        }));
    M3Widgets.showActionDialog(this, palette, "ic_language",
        tr("语言 / Language", "Language / 语言"),
        tr("选择客户端显示语言", "Select app display language"), opts);
  }

  void applyLanguage(String langPref) {
    I18n.setLangPref(this, langPref);
    rebuildUi(true);
  }

  void showAboutDialog() {
    SpannableStringBuilder msg = new SpannableStringBuilder();
    if (en) {
      msg.append("Version: KirinSU ").append(SystemInspector.appVersionLabel(this)).append(" (Material 3)\n")
          .append("Author: ").append(AUTHOR_NAME).append("\n")
          .append("GitHub Source:\n");
      M3Widgets.appendBlueLink(msg, palette, GITHUB_REPO_URL, new Runnable() {
        public void run() { openUrl(GITHUB_REPO_URL); }
      });
      msg.append("\n\nRoot manager for HUAWEI Mate 40 Pro (NOH-AN00 / NOH-AN01 · EMUI 11.0.0.192 · Linux 4.14.116).\n")
          .append("• Temp Chain: KernelSnitch + CVE-2026-43499 (GhostLock) + KernelSU\n")
          .append("• Perm Chain: AVB FEC Defect + Magisk Live-Boot\n")
          .append("• License: MIT License (third-party components under GPL-3.0)");
    } else {
      msg.append("版本：KirinSU ").append(SystemInspector.appVersionLabel(this)).append(" (Material 3)\n")
          .append("作者：").append(AUTHOR_NAME).append("\n")
          .append("GitHub 开源仓库：\n");
      M3Widgets.appendBlueLink(msg, palette, GITHUB_REPO_URL, new Runnable() {
        public void run() { openUrl(GITHUB_REPO_URL); }
      });
      msg.append("\n\n面向华为 Mate 40 Pro (NOH-AN00 / NOH-AN01 · EMUI 11.0.0.192 · Linux 4.14.116) 的 Root 管理端。\n")
          .append("• 临时利用链：KernelSnitch + CVE-2026-43499 (GhostLock) + KernelSU\n")
          .append("• 永久利用链：AVB FEC Defect + Magisk Live-Boot\n")
          .append("• 开源协议：MIT License（第三方组件遵循 GPL-3.0）");
    }
    M3Widgets.showDialog(this, palette, "ic_info", palette.primary,
        tr("关于 KirinSU", "About KirinSU"), msg,
        tr("关闭", "Close"), null,
        tr("检查更新", "Check for Updates"), false, new Runnable() {
          public void run() { checkForUpdates(); }
        });
  }

  void openUrl(String url) {
    try {
      Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
      it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      startActivity(it);
    } catch (Throwable t) {
      copyText("URL", url);
      Toast.makeText(this, tr("未找到浏览器，已复制链接", "No browser found; link copied"), Toast.LENGTH_LONG).show();
    }
  }

  void openGithubRepo() {
    openUrl(GITHUB_REPO_URL);
  }

  void checkForUpdates() {
    if (checkingUpdate) {
      Toast.makeText(this, tr("正在检查更新，请稍候…", "Checking for updates…"), Toast.LENGTH_SHORT).show();
      return;
    }
    checkingUpdate = true;
    beginLoading();
    Toast.makeText(this,
        tr("正在检查 GitHub Release 更新…", "Checking GitHub Releases…"),
        Toast.LENGTH_SHORT).show();
    final String curVer = SystemInspector.appVersionName(this);
    new Thread(new Runnable() { public void run() {
      UpdateChecker.ReleaseInfo info = null;
      Throwable err = null;
      try {
        info = UpdateChecker.fetchLatest(curVer);
      } catch (Throwable t) {
        err = t;
      }
      final UpdateChecker.ReleaseInfo fInfo = info;
      final Throwable fErr = err;
      ui.post(new Runnable() { public void run() {
        checkingUpdate = false;
        endLoading();
        if (isFinishing() || isDestroyed()) return;
        if (fErr != null || fInfo == null) {
          showUpdateErrorDialog(fErr);
        } else if (fInfo.hasUpdate) {
          showUpdateAvailableDialog(curVer, fInfo);
        } else {
          showUpToDateDialog(curVer, fInfo);
        }
      }});
    }}).start();
  }

  void showUpdateAvailableDialog(String curVer, final UpdateChecker.ReleaseInfo info) {
    SpannableStringBuilder msg = new SpannableStringBuilder();
    String sizeStr = info.apkSizeBytes > 0L
        ? String.format(Locale.US, " · %.1f MB", info.apkSizeBytes / 1024.0 / 1024.0)
        : "";
    String dateStr = info.publishedDate.length() > 0 ? (" (" + info.publishedDate + ")") : "";
    if (en) {
      msg.append("Installed: KirinSU v").append(curVer).append("\n")
          .append("Latest Release: ").append(info.tagName).append(dateStr).append(sizeStr).append("\n");
      if (envSnap != null && envSnap.rooted) {
        msg.append("\n⚠ Temporary root is active. Reboot the device before installing the new APK.\n");
      }
      if (info.body.length() > 0) {
        msg.append("\n").append(info.body).append("\n");
      }
      msg.append("\nRelease Page:\n");
    } else {
      msg.append("当前版本：KirinSU v").append(curVer).append("\n")
          .append("最新版本：").append(info.tagName).append(dateStr).append(sizeStr).append("\n");
      if (envSnap != null && envSnap.rooted) {
        msg.append("\n⚠ 当前已激活临时 Root，下载后请先完整重启手机再覆盖安装，避免直接触发重启。\n");
      }
      if (info.body.length() > 0) {
        msg.append("\n").append(info.body).append("\n");
      }
      msg.append("\n发布页面：\n");
    }
    M3Widgets.appendBlueLink(msg, palette, info.htmlUrl, new Runnable() {
      public void run() { openUrl(info.htmlUrl); }
    });
    final String targetUrl = info.apkDownloadUrl.length() > 0 ? info.apkDownloadUrl : info.htmlUrl;
    String posLabel = info.apkDownloadUrl.length() > 0
        ? tr("下载新版 APK", "Download APK")
        : tr("前往下载", "Open Release");
    M3Widgets.showDialog(this, palette, "ic_download", palette.primary,
        tr("发现新版本 " + info.tagName, "Update Available: " + info.tagName), msg,
        tr("稍后", "Later"), null,
        posLabel, false, new Runnable() {
          public void run() { openUrl(targetUrl); }
        });
  }

  void showUpToDateDialog(String curVer, final UpdateChecker.ReleaseInfo info) {
    SpannableStringBuilder msg = new SpannableStringBuilder();
    String dateStr = info.publishedDate.length() > 0 ? (" (" + info.publishedDate + ")") : "";
    if (en) {
      msg.append("Installed: KirinSU v").append(curVer).append("\n")
          .append("Latest GitHub Release: ").append(info.tagName).append(dateStr).append("\n\n")
          .append("You are already running the latest version.\n\n")
          .append("GitHub Releases:\n");
    } else {
      msg.append("当前版本：KirinSU v").append(curVer).append("\n")
          .append("GitHub 最新版本：").append(info.tagName).append(dateStr).append("\n\n")
          .append("当前已是最新版本，无需更新。\n\n")
          .append("GitHub Releases：\n");
    }
    M3Widgets.appendBlueLink(msg, palette, info.htmlUrl, new Runnable() {
      public void run() { openUrl(info.htmlUrl); }
    });
    M3Widgets.showDialog(this, palette, "ic_check", palette.success,
        tr("当前已是最新版本", "Up to Date"), msg,
        null, null,
        tr("确定", "OK"), false, null);
  }

  void showUpdateErrorDialog(Throwable err) {
    String errDetail = err == null
        ? tr("未知错误", "Unknown error")
        : (err.getClass().getSimpleName() + (err.getMessage() != null ? (": " + err.getMessage()) : ""));
    SpannableStringBuilder msg = new SpannableStringBuilder();
    if (en) {
      msg.append("Could not reach GitHub Releases. Please check your network connection or try again later.\n\n")
          .append("Details: ").append(errDetail).append("\n\n")
          .append("You can also check manually:\n");
    } else {
      msg.append("无法连接 GitHub Release 接口，请检查网络连接或稍后重试。\n\n")
          .append("错误信息：").append(errDetail).append("\n\n")
          .append("也可以通过浏览器手动查看发布页：\n");
    }
    M3Widgets.appendBlueLink(msg, palette, UpdateChecker.RELEASES_PAGE_URL, new Runnable() {
      public void run() { openUrl(UpdateChecker.RELEASES_PAGE_URL); }
    });
    M3Widgets.showDialog(this, palette, "ic_warning", palette.warning,
        tr("检查更新失败", "Update Check Failed"), msg,
        tr("关闭", "Close"), null,
        tr("浏览器查看", "Open Releases"), false, new Runnable() {
          public void run() { openUrl(UpdateChecker.RELEASES_PAGE_URL); }
        });
  }

  void showTargetMismatchDialog(SystemInspector.TargetCheck tc, final boolean allowForceContinue) {
    String detail = tc.formatDetailMessage(en);
    if (allowForceContinue) {
      M3Widgets.showDialog(this, palette, "ic_warning", palette.error,
          tr("版本不匹配，仍要激活？", "Version Mismatch — Continue?"), detail,
          tr("取消", "Cancel"), null,
          tr("强制继续", "Force Continue"), true, new Runnable() {
            public void run() { startSelectedMode(); }
          });
    } else {
      M3Widgets.showDialog(this, palette, "ic_warning", palette.error,
          tr("系统或内核版本不匹配", "System / Kernel Mismatch"), detail,
          null, null,
          tr("我已知晓", "Understood"), true, null);
    }
  }

  void requestStartSelectedMode() {
    if (busy || envSnap.rooted) return;
    if (envSnap.targetCheck != null && !envSnap.targetCheck.allMatch) {
      showTargetMismatchDialog(envSnap.targetCheck, true);
      return;
    }
    startSelectedMode();
  }

  void selectMode(String mode) {
    if (busy || envSnap.rooted) return;
    if (mode.equals(selectedMode)) return;
    if (SystemInspector.MODE_MAGISK.equals(mode)) {
      M3Widgets.showDialog(this, palette, "ic_warning", palette.warning,
          tr("建议使用 KernelSU 模式", "KernelSU Mode Recommended"), magiskWarnText(),
          tr("改用 KernelSU", "Use KernelSU"), new Runnable() {
            public void run() { applySelection(SystemInspector.MODE_KSU); }
          },
          tr("坚持使用 Magisk", "Keep Magisk"), false, new Runnable() {
            public void run() { applySelection(SystemInspector.MODE_MAGISK); }
          });
      return;
    }
    applySelection(mode);
  }

  void applySelection(String mode) {
    selectedMode = mode;
    lastPoppedMode = SystemInspector.MODE_KSU.equals(mode)
        ? tr("KernelSU 模式", "KernelSU Mode")
        : tr("Magisk 兼容模式", "Magisk Compat Mode");
    getSharedPreferences("noh", MODE_PRIVATE).edit().putString("mode", selectedMode).apply();
    renderHomePage();
  }

  void showPowerMenuDialog() {
    final boolean permMode = SystemInspector.MODE_PERM.equals(envSnap.activeMode);
    List<M3Widgets.ActionOption> opts = new ArrayList<M3Widgets.ActionOption>();
    if (SystemInspector.MODE_KSU.equals(envSnap.activeMode)) {
      opts.add(new M3Widgets.ActionOption("ic_restart",
          tr("软重启系统界面 (推荐)", "Soft Reboot Userspace (Recommended)"),
          tr("重载 KernelSU/Zygisk/LSPosed 模块，保留内核 Root 无需重新提权",
             "Reloads KernelSU/Zygisk/LSPosed modules while preserving kernel root"),
          false, new Runnable() {
            public void run() { confirmSoftReboot(); }
          }));
    }
    opts.add(new M3Widgets.ActionOption("ic_power",
        tr("正常重启手机", "Reboot Device"),
        permMode
            ? tr("重启手机", "Reboot the device")
            : tr("清除本次临时 Root，系统恢复至原始状态", "Clears temporary root and restores stock system state"),
        false, new Runnable() {
          public void run() {
            confirmPowerCommand(
                tr("正常重启手机？", "Reboot Device?"),
                permMode
                    ? tr("确认重启手机？约 40–60 秒后开机。", "Reboot now? Takes ~40–60s to boot.")
                    : tr("重启后会清除本次临时 Root，约 40–60 秒恢复。", "Rebooting clears temporary root and takes ~40–60s."),
                "reboot");
          }
        }));
    opts.add(new M3Widgets.ActionOption("ic_build",
        tr("重启至 Recovery", "Reboot to Recovery"),
        permMode ? tr("进入华为恢复模式", "Reboots into Recovery mode")
                : tr("进入华为恢复模式（会清除本次临时 Root）", "Reboots into Recovery mode (clears temporary root)"),
        true, new Runnable() {
          public void run() {
            confirmPowerCommand(
                tr("重启至 Recovery？", "Reboot to Recovery?"),
                tr("设备将重启进入 Recovery 恢复界面。", "The device will reboot into Recovery."),
                "reboot recovery");
          }
        }));
    opts.add(new M3Widgets.ActionOption("ic_kernel",
        tr("重启至 Bootloader", "Reboot to Bootloader"),
        permMode ? tr("进入 Fastboot 模式", "Reboots into Fastboot/Bootloader")
                : tr("进入 Fastboot 模式（会清除本次临时 Root）", "Reboots into Fastboot/Bootloader (clears temporary root)"),
        true, new Runnable() {
          public void run() {
            confirmPowerCommand(
                tr("重启至 Bootloader？", "Reboot to Bootloader?"),
                tr("设备将重启进入 Bootloader/Fastboot 界面。", "The device will reboot into Bootloader/Fastboot."),
                "reboot bootloader");
          }
        }));
    M3Widgets.showActionDialog(this, palette, "ic_power",
        tr("电源与重启菜单", "Power & Reboot Menu"),
        tr("选择要执行的重启方式", "Choose a power action"), opts);
  }

  void confirmPowerCommand(String title, String msg, final String cmd) {
    M3Widgets.showDialog(this, palette, "ic_power", palette.error, title, msg,
        tr("取消", "Cancel"), null, tr("确认重启", "Reboot"), true, new Runnable() {
          public void run() {
            new Thread(new Runnable() { public void run() {
              try {
                SystemInspector.rootCmd(cmd, 8000);
              } catch (final Throwable t) {
                ui.post(new Runnable() { public void run() {
                  Toast.makeText(MainActivity.this, tr("重启指令失败: ", "Reboot failed: ") + t, Toast.LENGTH_SHORT).show();
                }});
              }
            }}).start();
            Toast.makeText(MainActivity.this, tr("已发送重启指令…", "Reboot command sent…"), Toast.LENGTH_LONG).show();
          }
        });
  }

  void confirmSoftReboot() {
    M3Widgets.showDialog(this, palette, "ic_restart", palette.primary,
        tr("软重启系统界面？", "Soft Reboot Userspace?"),
        tr("仅重启安卓系统界面（zygote）并重新执行 /data/adb/modules 里的模块脚本：\n"
            + "• 新安装、更新或刚开关的模块会立即生效\n"
            + "• 内核模块 kernelsu_noh 与 Root 服务保留，无需重跑利用链\n"
            + "• 期间本 App 会被系统短暂关闭，完成后重新打开即可",
           "Restarts Android userspace (zygote) and re-runs /data/adb/modules scripts:\n"
            + "• Newly installed, updated, or toggled modules take effect\n"
            + "• kernelsu_noh LKM and root daemon stay alive\n"
            + "• This app will close briefly; reopen it once the UI reloads"),
        tr("取消", "Cancel"), null, tr("立即软重启", "Soft Reboot"), false, new Runnable() {
          public void run() { executeSoftReboot(); }
        });
  }

  void executeSoftReboot() {
    pendingSoftReboot = false;
    updateNavBadges();
    new Thread(new Runnable() { public void run() {
      try {
        File modSh = new File(getFilesDir(), "noh_ksu_modules.sh");
        copyAsset("noh_ksu_modules.sh", modSh, true);
        String cmd = "( sh " + SystemInspector.shellQuote(modSh.getAbsolutePath())
            + " </dev/null >/data/local/tmp/.ksumod.last.out 2>&1; "
            + "cp /data/local/tmp/.ksumod.last.out /data/local/tmp/.ksumod.out 2>/dev/null ) "
            + "</dev/null >/dev/null 2>&1 & echo SOFT_REBOOT_SCHEDULED";
        final String out = SystemInspector.rootCmd(cmd, 15000);
        ui.post(new Runnable() { public void run() {
          Toast.makeText(MainActivity.this,
              tr("正在软重启系统界面，完成后请重新打开本 App", "Soft rebooting UI; reopen this app once ready"),
              Toast.LENGTH_LONG).show();
          appendLog("[SoftReboot] Scheduled module reload + zygote restart (" + out.trim() + ").\n");
        }});
      } catch (final Throwable t) {
        ui.post(new Runnable() { public void run() {
          Toast.makeText(MainActivity.this, tr("软重启失败: ", "Soft reboot failed: ") + t, Toast.LENGTH_SHORT).show();
        }});
      }
    }}).start();
  }

  void confirmReinstallManager() {
    M3Widgets.showDialog(this, palette, "ic_build", palette.primary,
        tr("安装 / 修复兼容版管理器？", "Install / Repair Bundled Manager?"),
        tr("将把内置的 KernelSU Manager v3.1.0 (32302 补丁版) 覆盖安装至系统（支持从不兼容的高版本降级恢复超级用户与模块页）。",
           "Silently installs bundled KernelSU Manager v3.1.0 (32302), supporting downgrade from incompatible UAPI v7 builds."),
        tr("取消", "Cancel"), null, tr("开始安装", "Install"), false, new Runnable() {
          public void run() {
            Toast.makeText(MainActivity.this,
                tr("正在安装兼容版 KernelSU 管理器…", "Installing KernelSU Manager v3.1.0…"),
                Toast.LENGTH_SHORT).show();
            beginLoading();
            new Thread(new Runnable() { public void run() {
              try {
                File apk = new File(getFilesDir(), "KernelSU_manager.apk");
                copyAsset("KernelSU_manager.apk", apk, false);
                SystemInspector.rootCmd("cp " + SystemInspector.shellQuote(apk.getAbsolutePath())
                    + " /data/local/tmp/KernelSU_manager.apk && chmod 644 /data/local/tmp/KernelSU_manager.apk", 15000);
                String inst = SystemInspector.rootCmd("pm install -r -d /data/local/tmp/KernelSU_manager.apk 2>&1", 60000);
                if (inst == null || !inst.contains("Success")) {
                  SystemInspector.rootCmd("pm uninstall me.weishu.kernelsu 2>&1", 20000);
                  inst = SystemInspector.rootCmd("pm install -r /data/local/tmp/KernelSU_manager.apk 2>&1", 60000);
                }
                final String fi = inst == null ? "" : inst.trim();
                ui.post(new Runnable() { public void run() {
                  appendLog("\n[Manager Install]\n" + fi + "\n");
                  Toast.makeText(MainActivity.this,
                      fi.contains("Success")
                          ? tr("KernelSU 管理器 v3.1.0 已安装就绪", "KernelSU Manager v3.1.0 installed")
                          : (tr("安装结果: ", "Install output: ") + fi),
                      Toast.LENGTH_LONG).show();
                  refreshAll(false);
                }});
              } catch (final Throwable t) {
                ui.post(new Runnable() { public void run() {
                  Toast.makeText(MainActivity.this, tr("安装失败: ", "Install failed: ") + t, Toast.LENGTH_LONG).show();
                }});
              } finally {
                endLoading();
              }
            }}).start();
          }
        });
  }

  void runModuleActivationScript() {
    Toast.makeText(MainActivity.this,
        tr("正在重新运行模块激活脚本…", "Running module activation script…"),
        Toast.LENGTH_SHORT).show();
    beginLoading();
    new Thread(new Runnable() { public void run() {
      try {
        File modSh = new File(getFilesDir(), "noh_ksu_modules.sh");
        copyAsset("noh_ksu_modules.sh", modSh, true);
        final String out = SystemInspector.rootCmd("NOH_NO_ZYGOTE=1 sh "
            + SystemInspector.shellQuote(modSh.getAbsolutePath())
            + " </dev/null >/data/local/tmp/.ksumod.out 2>&1; cat /data/local/tmp/.ksumod.out", 60000);
        ui.post(new Runnable() { public void run() {
          appendLog("\n[Module Activation]\n" + out + "\n");
          if (out != null && out.contains("NEED_ZYGOTE_RESTART=1")) {
            pendingSoftReboot = true;
            updateNavBadges();
            Toast.makeText(MainActivity.this,
                tr("脚本完成，需要软重启以完成 Zygisk/LSPosed 注入", "Done — soft reboot required for Zygisk/LSPosed injection"),
                Toast.LENGTH_LONG).show();
          } else {
            Toast.makeText(MainActivity.this,
                tr("模块激活脚本执行完成（详见终端页）", "Module script finished (see Terminal tab)"),
                Toast.LENGTH_SHORT).show();
          }
          refreshAll(false);
        }});
      } catch (final Throwable t) {
        ui.post(new Runnable() { public void run() {
          Toast.makeText(MainActivity.this, tr("执行失败: ", "Failed: ") + t, Toast.LENGTH_SHORT).show();
        }});
      } finally {
        endLoading();
      }
    }}).start();
  }

  void toggleMapleArtProp() {
    final String nextVal = "1".equals(envSnap.mapleProp) ? "0" : "1";
    String msg = "1".equals(nextVal)
        ? tr("将写入 persist.mygote.ss.disable=1，使 system_server 下次完整重启后运行在 ART 模式（华为 EMUI 11 运行 LSPosed 必需）。",
             "Sets persist.mygote.ss.disable=1 so system_server runs on ART after the next full reboot (required for LSPosed on EMUI 11).")
        : tr("将恢复 persist.mygote.ss.disable=0（默认 Maple 模式，下次完整重启生效）。",
             "Resets persist.mygote.ss.disable=0 (stock Maple runtime after the next full reboot).");
    M3Widgets.showDialog(this, palette, "ic_kernel", palette.primary,
        tr("修改华为系统运行时配置？", "Update System Runtime Property?"), msg,
        tr("取消", "Cancel"), null, tr("确认写入", "Apply"), false, new Runnable() {
          public void run() {
            new Thread(new Runnable() { public void run() {
              try {
                SystemInspector.rootCmd("setprop persist.mygote.ss.disable " + nextVal, 6000);
                ui.post(new Runnable() { public void run() {
                  Toast.makeText(MainActivity.this, "persist.mygote.ss.disable=" + nextVal, Toast.LENGTH_SHORT).show();
                  refreshAll(false);
                }});
              } catch (final Throwable t) {
                ui.post(new Runnable() { public void run() {
                  Toast.makeText(MainActivity.this, tr("写入失败: ", "Failed: ") + t, Toast.LENGTH_SHORT).show();
                }});
              }
            }}).start();
          }
        });
  }

  void toggleSelinuxMode() {
    if (envSnap.permRooted) {
      Toast.makeText(this, tr("永久 Root（Magisk）模式下不支持切换 SELinux：内核未启用 SECURITY_SELINUX_DEVELOP，且该模式没有临时 daemon 做内核态切换",
          "SELinux toggle is unavailable in Permanent Root (Magisk) mode"), Toast.LENGTH_LONG).show();
      return;
    }
    final boolean toEnforcing = "Permissive".equalsIgnoreCase(envSnap.selinux);
    new Thread(new Runnable() { public void run() {
      try {
        String res = "";
        boolean viaDaemon = false;
        try {
          String out = SystemInspector.rootCmd("__NOH_SELINUX_SET__ " + (toEnforcing ? "0" : "1"), 8000).trim();
          if (out.indexOf("NOH_SELINUX_OK") >= 0) { res = out; viaDaemon = true; }
        } catch (Throwable ignored) { }
        if (!viaDaemon) {
          final String cmd = toEnforcing ? "setenforce 1 && getenforce" : "setenforce 0 && getenforce";
          final String logRes = SystemInspector.rootCmd(cmd, 6000).trim();
          final boolean bad = logRes.indexOf("Invalid argument") >= 0 || logRes.length() == 0;
          ui.post(new Runnable() { public void run() {
            Toast.makeText(MainActivity.this, "SELinux: " + logRes + (bad ?
                tr("（内核未启用 SECURITY_SELINUX_DEVELOP，setenforce 不可用）",
                   " (kernel built without SECURITY_SELINUX_DEVELOP; setenforce unavailable)") : ""),
                (bad ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT)).show();
            appendLog("[SELinux] " + cmd + " -> " + logRes + "\n");
            refreshAll(false);
          }});
          return;
        }
        final String fres = res;
        ui.post(new Runnable() { public void run() {
          Toast.makeText(MainActivity.this, "SELinux: " + fres, Toast.LENGTH_SHORT).show();
          appendLog("[SELinux] " + fres + "\n");
          refreshAll(false);
        }});
      } catch (final Throwable t) {
        ui.post(new Runnable() { public void run() {
          Toast.makeText(MainActivity.this, tr("切换失败: ", "Failed: ") + t, Toast.LENGTH_SHORT).show();
        }});
      }
    }}).start();
  }

  void openManager() {
    if (envSnap.permRooted) { openMagiskManager(); return; }
    try {
      Intent it = getPackageManager().getLaunchIntentForPackage(SystemInspector.PKG_KSU_MANAGER);
      if (it == null) {
        Toast.makeText(this,
            tr("未安装 KernelSU 管理器，可先激活 KernelSU 或在工具箱修复",
               "KernelSU Manager is not installed; activate KernelSU or use Toolbox to install"),
            Toast.LENGTH_LONG).show();
        return;
      }
      it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      startActivity(it);
    } catch (Throwable t) {
      Toast.makeText(this, tr("打开失败: ", "Launch failed: ") + t, Toast.LENGTH_SHORT).show();
    }
  }

  void openMagiskManager() {
    try {
      Intent it = getPackageManager().getLaunchIntentForPackage(SystemInspector.PKG_MAGISK_MANAGER);
      if (it == null) {
        Toast.makeText(this, tr("未安装 Magisk 管理器（com.topjohnwu.magisk）",
            "Magisk Manager (com.topjohnwu.magisk) is not installed"), Toast.LENGTH_LONG).show();
        return;
      }
      it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      startActivity(it);
    } catch (Throwable t) {
      Toast.makeText(this, tr("打开失败: ", "Launch failed: ") + t, Toast.LENGTH_SHORT).show();
    }
  }


  // ===================== FEC 永久 Root 安装 / 恢复至原版 =====================
  static final String FEC_STOCK_B2 = "62a6061ae9e44ac63491bc9228a3c52ddc4633332231c5ee86a6922db8fbb955";
  static final String FEC_STOCK_B47 = "025aea77444237fcab4ad73e97df5a0083963149029618e4335121d1784d9fcf";
  static final String FEC_STOCK_B221532 = "d312548e4e0a1b1ddfe1da85e66ef29698de2862eac7f53afe1c578e261b65d6";
  static final String FEC_STOCK_B223070 = "3ec72c9884a76f05c1a2923e4880168c8f2d181a6205cb6cb1dfb34906bbccfe";
  static final String FEC_STOCK_B223489 = "70ae1d2507925b9051d33ec9d74c91ca2dbe081adb55a5e2de02516980220273";
  static final String FEC_MOD_B2 = "e0273c25046f8f1e3fcf9d4ea34ffbadbaab4da13ff4edb29f30d9aa481f4235";
  static final String FEC_MOD_B47 = "290b0fa661bce92d7acdd48e17a8b738f3324bb0584d6717ba29216057358b00";
  static final String FEC_MOD_B221532 = "19107f97d6c2ac4a4a7fc3d9341b398c16952040daab291349e164d78457f540";
  static final String FEC_MOD_B223070 = "78b6824fe5264e5f7a545ef1b07acfdd029d0d34a48d418ccc624cf5b2fa89c7";
  static final String FEC_MOD_B223489 = "c60b709328f221661325864ed18ef340b82aaf669c1562cad918d24dc7dd6e93";
  static final String FEC_STOCK_FEC = "2ea32b028989a9947bd739f1499d9f6432d9519f606417a31b961fb61c288b18";

  void prepareFecAssets(boolean withStock) throws Exception {
    File dir = new File(getFilesDir(), "fec");
    if (!dir.exists()) dir.mkdirs();
    String[] base = new String[] {
      "boot.sh", "magisk_live_boot.sh", "magisk", "magisk32", "magiskboot", "magiskinit",
      "magiskpolicy", "busybox", "addon.d.sh", "app_functions.sh", "boot_patch.sh",
      "module_installer.sh", "uninstaller.sh", "util_functions.sh",
      "blk_2.bin", "blk_4_7.bin", "blk_221532.bin", "blk_223070.bin", "blk_223489_570.bin"
    };
    for (int i = 0; i < base.length; i++) copyAsset("fec/" + base[i], new File(dir, base[i]), false);
    if (withStock) {
      String[] st = new String[] {
        "stock_blk_2.bin", "stock_blk_4_7.bin", "stock_blk_221532.bin",
        "stock_blk_223070.bin", "stock_blk_223489_570.bin", "fec_stock.bin"
      };
      for (int i = 0; i < st.length; i++) copyAsset("fec/" + st[i], new File(dir, st[i]), false);
    }
  }

  String fecHeaderShell() {
    return "F=" + SystemInspector.shellQuote(new File(getFilesDir(), "fec").getAbsolutePath()) + "\n"
        + "DEV=/dev/block/sdd75\nBASE=512\nR=/data/adb/noh\n"
        + "H() { sha256sum | cut -d' ' -f1; }\n"
        + "rdh() { dd if=$DEV bs=4096 skip=$((BASE + $1)) count=$2 2>/dev/null | H; }\n"
        + "DID=$(getprop ro.build.display.id 2>/dev/null)\n"
        + "case \"$DID\" in *11.0.0.192*) ;; *) echo \"FEC_ERR not_192:$DID\"; exit 11;; esac\n"
        + "DN=$(cat /sys/block/dm-0/dm/name 2>/dev/null); DSZ=$(cat /sys/block/dm-0/size 2>/dev/null)\n"
        + "[ \"$DN\" = \"system\" ] || { echo \"FEC_ERR dm0_name=$DN\"; exit 12; }\n"
        + "[ \"$DSZ\" = \"6995968\" ] || { echo \"FEC_ERR dm0_size=$DSZ\"; exit 12; }\n"
        + "C2=$(rdh 2 1); C47=$(rdh 4 4); C221532=$(rdh 221532 1); C223070=$(rdh 223070 1); C223489=$(rdh 223489 82)\n"
        + "STOCK_OK=0; MOD_OK=0\n"
        + "[ \"$C2\" = \"" + FEC_STOCK_B2 + "\" ] && [ \"$C47\" = \"" + FEC_STOCK_B47 + "\" ] && [ \"$C221532\" = \"" + FEC_STOCK_B221532 + "\" ] && [ \"$C223070\" = \"" + FEC_STOCK_B223070 + "\" ] && [ \"$C223489\" = \"" + FEC_STOCK_B223489 + "\" ] && STOCK_OK=1\n"
        + "[ \"$C2\" = \"" + FEC_MOD_B2 + "\" ] && [ \"$C47\" = \"" + FEC_MOD_B47 + "\" ] && [ \"$C221532\" = \"" + FEC_MOD_B221532 + "\" ] && [ \"$C223070\" = \"" + FEC_MOD_B223070 + "\" ] && [ \"$C223489\" = \"" + FEC_MOD_B223489 + "\" ] && MOD_OK=1\n"
        + "echo \"state: STOCK=$STOCK_OK MOD=$MOD_OK\"\n";
  }

  String buildFecInstallScript() {
    String q = "'";
    StringBuilder sb = new StringBuilder();
    sb.append("set -e\n");
    sb.append(fecHeaderShell());
    sb.append("if [ \"$STOCK_OK\" = \"1\" ]; then\n");
    sb.append("  echo writing_modified_blocks...\n");
    sb.append("  dd if=$F/blk_2.bin of=$DEV bs=4096 seek=$((BASE+2)) count=1 conv=notrunc 2>/dev/null\n");
    sb.append("  dd if=$F/blk_4_7.bin of=$DEV bs=4096 seek=$((BASE+4)) count=4 conv=notrunc 2>/dev/null\n");
    sb.append("  dd if=$F/blk_221532.bin of=$DEV bs=4096 seek=$((BASE+221532)) count=1 conv=notrunc 2>/dev/null\n");
    sb.append("  dd if=$F/blk_223070.bin of=$DEV bs=4096 seek=$((BASE+223070)) count=1 conv=notrunc 2>/dev/null\n");
    sb.append("  dd if=$F/blk_223489_570.bin of=$DEV bs=4096 seek=$((BASE+223489)) count=82 conv=notrunc 2>/dev/null\n");
    sb.append("  echo zeroing_fec_region...\n");
    sb.append("  dd if=/dev/zero of=$DEV bs=4096 seek=$((BASE+867455)) count=6858 conv=notrunc 2>/dev/null\n");
    sb.append("  sync\n");
    sb.append("  V2=$(rdh 2 1); V47=$(rdh 4 4); V221532=$(rdh 221532 1); V223070=$(rdh 223070 1); V223489=$(rdh 223489 82)\n");
    sb.append("  [ \"$V2\" = \"" + FEC_MOD_B2 + "\" ] || { echo FEC_ERR verify_b2=$V2; exit 21; }\n");
    sb.append("  [ \"$V47\" = \"" + FEC_MOD_B47 + "\" ] || { echo FEC_ERR verify_b47=$V47; exit 21; }\n");
    sb.append("  [ \"$V221532\" = \"" + FEC_MOD_B221532 + "\" ] || { echo FEC_ERR verify_b221532=$V221532; exit 21; }\n");
    sb.append("  [ \"$V223070\" = \"" + FEC_MOD_B223070 + "\" ] || { echo FEC_ERR verify_b223070=$V223070; exit 21; }\n");
    sb.append("  [ \"$V223489\" = \"" + FEC_MOD_B223489 + "\" ] || { echo FEC_ERR verify_b223489=$V223489; exit 21; }\n");
    sb.append("elif [ \"$MOD_OK\" = \"1\" ]; then\n");
    sb.append("  echo blocks_already_v3\n");
    sb.append("else\n");
    sb.append("  echo FEC_ERR unknown_block_state; exit 22\n");
    sb.append("fi\n");
    sb.append("echo deploying_/data/adb/noh...\n");
    sb.append("mkdir -p $R/magisk-adb/assets\n");
    sb.append("cp -f $F/boot.sh $R/boot.sh\n");
    sb.append("cp -f $F/magisk_live_boot.sh $R/magisk-adb/magisk_live_boot.sh\n");
    sb.append("cp -f $F/magisk $F/magisk32 $F/magiskboot $F/magiskinit $F/magiskpolicy $F/busybox $R/magisk-adb/\n");
    sb.append("cp -f $F/addon.d.sh $F/app_functions.sh $F/boot_patch.sh $F/module_installer.sh $F/uninstaller.sh $F/util_functions.sh $R/magisk-adb/assets/\n");
    sb.append("chown -R 0:0 $R\n");
    sb.append("chmod 755 $R $R/magisk-adb $R/magisk-adb/assets $R/boot.sh $R/magisk-adb/magisk_live_boot.sh $R/magisk-adb/assets/*.sh $R/magisk-adb/magisk $R/magisk-adb/magisk32 $R/magisk-adb/magiskboot $R/magisk-adb/magiskinit $R/magisk-adb/magiskpolicy $R/magisk-adb/busybox\n");
    sb.append("chcon -R u:object_r:adb_data_file:s0 $R 2>/dev/null || true\n");
    sb.append("sync\n");
    sb.append("echo FEC_INSTALL_OK\n");
    return sb.toString();
  }

  String buildFecRestoreScript() {
    StringBuilder sb = new StringBuilder();
    sb.append("set -e\n");
    sb.append(fecHeaderShell());
    sb.append("if [ \"$MOD_OK\" = \"1\" ] || [ \"$STOCK_OK\" = \"1\" ]; then :; else echo FEC_ERR unknown_block_state; exit 22; fi\n");
    sb.append("echo restoring_stock_blocks...\n");
    sb.append("dd if=$F/stock_blk_2.bin of=$DEV bs=4096 seek=$((BASE+2)) count=1 conv=notrunc 2>/dev/null\n");
    sb.append("dd if=$F/stock_blk_4_7.bin of=$DEV bs=4096 seek=$((BASE+4)) count=4 conv=notrunc 2>/dev/null\n");
    sb.append("dd if=$F/stock_blk_221532.bin of=$DEV bs=4096 seek=$((BASE+221532)) count=1 conv=notrunc 2>/dev/null\n");
    sb.append("dd if=$F/stock_blk_223070.bin of=$DEV bs=4096 seek=$((BASE+223070)) count=1 conv=notrunc 2>/dev/null\n");
    sb.append("dd if=$F/stock_blk_223489_570.bin of=$DEV bs=4096 seek=$((BASE+223489)) count=82 conv=notrunc 2>/dev/null\n");
    sb.append("echo restoring_fec_region_28MB...\n");
    sb.append("dd if=$F/fec_stock.bin of=$DEV bs=4096 seek=$((BASE+867455)) count=6858 conv=notrunc 2>/dev/null\n");
    sb.append("sync\n");
    sb.append("V2=$(rdh 2 1); V47=$(rdh 4 4); V221532=$(rdh 221532 1); V223070=$(rdh 223070 1); V223489=$(rdh 223489 82)\n");
    sb.append("VFEC=$(dd if=$DEV bs=4096 skip=$((BASE+867455)) count=6858 2>/dev/null | H)\n");
    sb.append("echo verify_blocks: $V2 $V47 $V221532 $V223070 $V223489\n");
    sb.append("echo verify_fec: $VFEC\n");
    sb.append("[ \"$V2\" = \"" + FEC_STOCK_B2 + "\" ] || { echo FEC_ERR verify_b2; exit 31; }\n");
    sb.append("[ \"$V47\" = \"" + FEC_STOCK_B47 + "\" ] || { echo FEC_ERR verify_b47; exit 31; }\n");
    sb.append("[ \"$V221532\" = \"" + FEC_STOCK_B221532 + "\" ] || { echo FEC_ERR verify_b221532; exit 31; }\n");
    sb.append("[ \"$V223070\" = \"" + FEC_STOCK_B223070 + "\" ] || { echo FEC_ERR verify_b223070; exit 31; }\n");
    sb.append("[ \"$V223489\" = \"" + FEC_STOCK_B223489 + "\" ] || { echo FEC_ERR verify_b223489; exit 31; }\n");
    sb.append("[ \"$VFEC\" = \"" + FEC_STOCK_FEC + "\" ] || { echo FEC_ERR verify_fec; exit 32; }\n");
    sb.append("rm -rf /data/adb/noh 2>/dev/null\n");
    sb.append("echo FEC_RESTORE_OK\n");
    return sb.toString();
  }

  void runPermanentRootInstall() {
    M3Widgets.showDialog(this, palette, "ic_shield_check", palette.primary,
        tr("进行永久 Root？", "Convert to Permanent Root?"),
        tr("将写入 FEC 永久 Root（修改 89 个系统块 + 清 FEC 纠错区 + 部署 /data/adb/noh）。\n"
            + "• 完成后需要重启手机才会生效\n"
            + "• 重启后为永久 Root（Magisk live-boot），不再依赖本次临时 Root\n"
            + "• 可在永久 Root 生效后用「恢复至原版系统」还原",
           "Writes FEC permanent root (89 system blocks + zero FEC area + /data/adb/noh payload).\n"
            + "• Reboot is required to take effect\n"
            + "• After reboot: permanent root (Magisk live-boot)\n"
            + "• Can be reverted later via \"Restore Stock System\""),
        tr("取消", "Cancel"), null, tr("开始写入", "Start"), false, new Runnable() {
          public void run() { doPermanentRootInstall(); }
        });
  }

  void doPermanentRootInstall() {
    appendLog("\n=== FEC Permanent Root Install ===\n");
    new Thread(new Runnable() { public void run() {
      try {
        prepareFecAssets(false);
        final File sh = new File(getFilesDir(), "fec_install.sh");
        writeTextFile(sh, buildFecInstallScript());
        String out = SystemInspector.rootCmd("sh " + SystemInspector.shellQuote(sh.getAbsolutePath()) + " 2>&1", 240000);
        final String fo = out == null ? "" : out;
        appendLog(fo);
        final boolean ok = fo.indexOf("FEC_INSTALL_OK") >= 0;
        ui.post(new Runnable() { public void run() {
          if (ok) {
            Toast.makeText(MainActivity.this, tr("永久 Root 已写入，重启后生效", "Permanent root written; reboot to apply"), Toast.LENGTH_LONG).show();
            confirmPowerCommand(
                tr("永久 Root 已写入", "Permanent Root Written"),
                tr("需要重启手机才能生效。现在重启？", "Reboot now to activate permanent root?"),
                "reboot");
          } else {
            String tail = fo.length() > 400 ? fo.substring(fo.length() - 400) : fo;
            Toast.makeText(MainActivity.this, tr("写入失败：", "Install failed: ") + tail, Toast.LENGTH_LONG).show();
            refreshAll(false);
          }
        }});
      } catch (final Throwable t) {
        appendLog("[FEC install error] " + t + "\n");
        ui.post(new Runnable() { public void run() {
          Toast.makeText(MainActivity.this, tr("写入失败：", "Install failed: ") + t, Toast.LENGTH_LONG).show();
        }});
      }
    }}).start();
  }

  void runPermanentRootRestore() {
    M3Widgets.showDialog(this, palette, "ic_refresh", palette.error,
        tr("恢复至原版系统？", "Restore Stock System?"),
        tr("将写回官方原版：还原 89 个系统块 + 恢复 FEC 纠错区（28MB 原厂数据）。\n"
            + "• 完成后永久 Root 与临时 Root 都会失效\n"
            + "• 需要重启手机，重启后回到官方原版系统\n"
            + "• 请确认已了解风险后再继续",
           "Restores stock system: 89 original blocks + original FEC parity area (28MB).\n"
            + "• Permanent and temporary root will be gone after reboot\n"
            + "• Reboot required; device returns to stock system"),
        tr("取消", "Cancel"), null, tr("确认恢复", "Restore"), true, new Runnable() {
          public void run() { doPermanentRootRestore(); }
        });
  }

  void doPermanentRootRestore() {
    appendLog("\n=== FEC Restore Stock System ===\n");
    new Thread(new Runnable() { public void run() {
      try {
        prepareFecAssets(true);
        final File sh = new File(getFilesDir(), "fec_restore.sh");
        writeTextFile(sh, buildFecRestoreScript());
        String out = SystemInspector.rootCmd("sh " + SystemInspector.shellQuote(sh.getAbsolutePath()) + " 2>&1", 240000);
        final String fo = out == null ? "" : out;
        appendLog(fo);
        final boolean ok = fo.indexOf("FEC_RESTORE_OK") >= 0;
        ui.post(new Runnable() { public void run() {
          if (ok) {
            Toast.makeText(MainActivity.this, tr("已恢复原版系统块，重启后生效", "Stock blocks restored; reboot to apply"), Toast.LENGTH_LONG).show();
            confirmPowerCommand(
                tr("已恢复原版系统", "Stock System Restored"),
                tr("需要重启手机回到官方原版系统。现在重启？", "Reboot now to return to the stock system?"),
                "reboot");
          } else {
            String tail = fo.length() > 400 ? fo.substring(fo.length() - 400) : fo;
            Toast.makeText(MainActivity.this, tr("恢复失败：", "Restore failed: ") + tail, Toast.LENGTH_LONG).show();
            refreshAll(false);
          }
        }});
      } catch (final Throwable t) {
        appendLog("[FEC restore error] " + t + "\n");
        ui.post(new Runnable() { public void run() {
          Toast.makeText(MainActivity.this, tr("恢复失败：", "Restore failed: ") + t, Toast.LENGTH_LONG).show();
        }});
      }
    }}).start();
  }

  void writeTextFile(File f, String text) throws Exception {
    FileOutputStream fo = new FileOutputStream(f);
    fo.write(text.getBytes("UTF-8"));
    fo.close();
  }

  void copyText(String label, String text) {
    try {
      ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
      if (cm != null) {
        cm.setPrimaryClip(ClipData.newPlainText(label, text == null ? "" : text));
        Toast.makeText(this, tr("已复制到剪贴板", "Copied to clipboard"), Toast.LENGTH_SHORT).show();
      }
    } catch (Throwable t) {
      Toast.makeText(this, tr("复制失败: ", "Copy failed: ") + t, Toast.LENGTH_SHORT).show();
    }
  }

  // =========================================================================
  // STATE REFRESH, COMMANDS, EXPLOIT EXECUTION & LOG EXPORT
  // =========================================================================
  void refreshAll(final boolean showDoneToast) {
    if (refreshing) {
      if (showDoneToast) pendingRefreshToast = true;
      return;
    }
    refreshing = true;
    pendingRefreshToast = showDoneToast;
    beginLoading();
    if (homeRefreshIcon != null) M3Widgets.startSpin(homeRefreshIcon);
    new Thread(new Runnable() { public void run() {
      final SystemInspector.EnvSnapshot snap = SystemInspector.queryEnvSnapshot(MainActivity.this);
      final List<SystemInspector.ModuleInfo> mods = snap.rooted
          ? SystemInspector.loadModules()
          : new ArrayList<SystemInspector.ModuleInfo>();
      ui.post(new Runnable() { public void run() {
        final boolean toastNow = pendingRefreshToast;
        pendingRefreshToast = false;
        refreshing = false;
        if (homeRefreshIcon != null) M3Widgets.stopSpin(homeRefreshIcon);
        endLoading();
        envSnap = snap;
        modulesList = mods;
        if (snap.rooted && snap.activeMode.length() > 0 && !snap.activeMode.equals(selectedMode)) {
          selectedMode = snap.activeMode;
          getSharedPreferences("noh", MODE_PRIVATE).edit().putString("mode", selectedMode).apply();
        }
        if (snap.rooted && !announced) {
          announced = true;
          appendLog("[Detected active " + modeLabel(snap.activeMode) + " session]\n");
        }
        renderAllPages();
        if (!compatWarnShown && snap.targetCheck != null && !snap.targetCheck.allMatch) {
          compatWarnShown = true;
          showTargetMismatchDialog(snap.targetCheck, false);
        }
        if (toastNow) {
          Toast.makeText(MainActivity.this,
              snap.rooted
                  ? (tr("已刷新 · ", "Refreshed · ") + modeLabel(snap.activeMode) + tr(" 运行中", " Active"))
                  : tr("已刷新 · 未激活 Root", "Refreshed · Root Inactive"),
              Toast.LENGTH_SHORT).show();
        }
      }});
    }}).start();
  }

  void runCommand(final String cmd) {
    final String c = cmd == null ? "" : cmd.trim();
    if (c.length() == 0) return;
    if (cmdHistory.isEmpty() || !c.equals(cmdHistory.get(cmdHistory.size() - 1))) {
      cmdHistory.add(c);
      if (cmdHistory.size() > 15) cmdHistory.remove(0);
    }
    cmdHistoryIdx = -1;
    commandBusy = true;
    beginLoading();
    appendLog("\n$ " + c + "\n");
    new Thread(new Runnable() { public void run() {
      try {
        String r = SystemInspector.rootCmd(c, 120000);
        appendLog(r + "\n");
      } catch (Throwable t) {
        appendLog("[Error] " + t + "\n");
      } finally {
        commandBusy = false;
        endLoading();
      }
    }}).start();
  }

  void startSelectedMode() {
    if (busy || envSnap.rooted) return;
    busy = true;
    busyStage = 0;
    busyStartMs = System.currentTimeMillis();
    busyLastLine = tr("正在准备二进制资产与内核模块…", "Preparing binary assets & kernel module…");
    final String mode = selectedMode;
    final boolean ksu = SystemInspector.MODE_KSU.equals(mode);

    setLog("=== Starting " + modeLabel(mode) + " Mode ===\n");
    renderHomePage();
    ui.removeCallbacks(busyTicker);
    ui.postDelayed(busyTicker, 1000);

    new Thread(new Runnable() { public void run() {
      String failReason = null;
      boolean needZygoteRestart = false;
      boolean retryable = false;
      boolean ok = false;
      final int MAX_ATTEMPTS = 3;
      int attemptUsed = 0;
      try {
        File dir = getFilesDir();
        File agent = new File(dir, "noh_agent");
        copyAsset("noh_agent", agent, true);
        File logf = new File(dir, "noh_agent.log");
        if (ksu) {
          File ko = new File(dir, "kernelsu_noh.ko");
          File cert = new File(dir, "ksu_noh_cert.der");
          copyAsset("kernelsu_noh.ko", ko, false);
          copyAsset("ksu_noh_cert.der", cert, false);
        }

        /* 失败分型与自动重试语义（参考 5.10 同类监管模式）：
         * - 干净未命中（stage5 FAIL/stage5 end 且无不确定状态）→ 自动重跑，最多 3 次；
         * - POISON_SAME_BOOT / hijack state unconfirmed → 同 boot 禁止重试，提示重启。 */
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
          attemptUsed = attempt;
          ok = false;
          retryable = false;
          failReason = null;
          if (attempt > 1) {
            busyStage = 0;
            final String retryLine = tr("干净未命中，自动重试（第 " + attempt + "/" + MAX_ATTEMPTS + " 次）…",
                                        "Clean miss; auto-retrying (" + attempt + "/" + MAX_ATTEMPTS + ")…");
            busyLastLine = retryLine;
            ui.post(new Runnable() { public void run() {
              appendLog("\n[Retry] " + retryLine + "\n");
              updateBusyCardInPlace();
            }});
            Thread.sleep(800);
          }
          if (logf.exists()) logf.delete();

          ProcessBuilder pb = new ProcessBuilder(agent.getAbsolutePath(), logf.getAbsolutePath());
          pb.redirectErrorStream(true);
          pb.environment().put("NOH_APP", "1");
          if (ksu) {
            File ko = new File(dir, "kernelsu_noh.ko");
            File cert = new File(dir, "ksu_noh_cert.der");
            pb.environment().put("NOH_KSU", "1");
            pb.environment().put("NOH_KSU_KO", ko.getAbsolutePath());
            pb.environment().put("NOH_KSU_CERT", cert.getAbsolutePath());
          }
          Log.i("NOHROOT", "starting agent attempt=" + attempt + " mode=" + mode + " " + agent.getAbsolutePath());
          final Process p = pb.start();
          new Thread(new Runnable() { public void run() {
            try {
              InputStream in = p.getInputStream();
              byte[] b = new byte[4096];
              while (in.read(b) >= 0) { }
            } catch (Throwable ignored) { }
          }}).start();

          long lastLen = -1;
          long t0 = System.currentTimeMillis();
          while (System.currentTimeMillis() - t0 < 120000) {
            Thread.sleep(1000);
            String log = readFile(logf);
            if (log.length() != lastLen) {
              lastLen = log.length();
              final String snap = trimLog(log);
              busyLastLine = extractLastNonEmptyLine(snap);
              int st = 0;
              if (log.contains("prepare_kernel_page") || log.contains("order3 absorb") || log.contains("collisions found")) st = 1;
              if (log.contains("leaked mm_struct") || log.contains("reclaim sends") || log.contains("phase lock")) st = 2;
              if (log.contains("hijack: open") || log.contains("HIJACKED") || log.contains("permissive_map")
                  || log.contains("PERM_ARMED") || log.contains("NOH_KSU_LOADED")) st = 3;
              if (log.contains("NOH_ROOT_READY")) st = 4;
              busyStage = Math.max(busyStage, st);
              ui.post(new Runnable() { public void run() {
                setLog(snap);
                updateBusyCardInPlace();
              }});
            }
            if (log.contains("POISON_SAME_BOOT") || log.contains("poison marked:") || log.contains("hijack state unconfirmed")) {
              failReason = tr("本次开机内 ashmem fops 状态不确定，禁止同一开机周期内重试；请重启手机后再试",
                              "Uncertain ashmem fops state in this boot; reboot before retrying.");
              retryable = false;
              break;
            }
            if (log.contains("NOH_ROOT_READY")) {
              if (ksu) {
                if (log.contains("NOH_KSU_LOADED")) { ok = true; break; }
                failReason = tr("KernelSU 模块加载失败（见终端 ksu: 日志）", "KernelSU LKM failed to load (see Terminal logs)");
                break;
              } else {
                ok = true;
                break;
              }
            }
            if (ksu && log.contains("NOH_KSU_LOAD_FAIL")) {
              failReason = tr("KernelSU 模块加载失败（NOH_KSU_LOAD_FAIL）", "KernelSU LKM load failed (NOH_KSU_LOAD_FAIL)");
              break;
            }
            if (log.contains("KASLR slide leak failed") || log.contains("prepare_kernel_page failed")
                || log.contains("stage5 FAIL") || log.contains("stage5 end")) {
              failReason = tr("利用链未命中（干净未命中，可安全重试）",
                              "Exploit missed cleanly (safe to retry)");
              retryable = true;
              break;
            }
            if (!p.isAlive() && log.length() > 0) {
              failReason = tr("agent 进程已退出", "Agent process exited");
              break;
            }
          }
          if (ok) break;
          if (retryable && attempt < MAX_ATTEMPTS) {
            for (int w = 0; w < 30 && p.isAlive(); w++) Thread.sleep(100);
            continue;
          }
          break;
        }

        if (!ok) {
          final String fr = failReason == null
              ? tr("本次未成功（若触发重启请等开机后重试）", "Activation failed (retry after reboot if triggered)")
              : (retryable
                  ? tr("连续 " + attemptUsed + " 次干净未命中；建议重启手机后再试",
                       "Clean miss " + attemptUsed + " times in a row; reboot and try again")
                  : failReason);
          finishBusyWithError(fr);
          return;
        }

        boolean up = false;
        for (int i = 0; i < 30; i++) {
          if (SystemInspector.probeSocket()) { up = true; break; }
          Thread.sleep(500);
        }
        if (!up) {
          finishBusyWithError(tr("Root 命令服务未就绪，请重试", "Root daemon socket not ready; please retry"));
          return;
        }

        busyStage = 4;
        busyLastLine = ksu
            ? tr("正在部署 /data/adb、模块激活与 KernelSU 管理器…", "Deploying /data/adb, modules, and KernelSU Manager…")
            : tr("正在部署全局 su 与 OverlayFS…", "Deploying global su & OverlayFS…");
        ui.post(new Runnable() { public void run() { updateBusyCardInPlace(); }});

        File nohsu = new File(dir, "nohsu");
        copyAsset("nohsu", nohsu, true);
        String common = "cp " + nohsu.getAbsolutePath() + " /data/local/tmp/nohsu; chmod 755 /data/local/tmp/nohsu; "
            + "ln -sf nohsu /data/local/tmp/su; chmod 0777 /data/local/tmp;";
        SystemInspector.rootCmd(common, 20000);

        final StringBuilder deployLog = new StringBuilder();
        boolean deployOk = true;

        if (!ksu) {
          File mm = new File(dir, "magisk_mount");
          copyAsset("magisk_mount", mm, true);
          String cmd = "cp " + mm.getAbsolutePath() + " /data/local/tmp/magisk_mount; chmod 755 /data/local/tmp/magisk_mount; "
              + "/data/local/tmp/magisk_mount /data/local/tmp/nohsu; echo DEPLOY_OK";
          String r = SystemInspector.rootCmd(cmd, 30000);
          deployLog.append("[Deploy Magisk su]\n").append(r).append("\n");
          if (r == null || !r.contains("DEPLOY_OK")) deployOk = false;
        } else {
          File ksuSu = new File(dir, "ksu_su");
          File ksud = new File(dir, "ksud");
          File modSh = new File(dir, "noh_ksu_modules.sh");
          copyAsset("ksu_su", ksuSu, true);
          copyAsset("ksud", ksud, true);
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
          String r = SystemInspector.rootCmd(dep, 30000);
          deployLog.append("[Deploy KernelSU /data/adb]\n").append(r).append("\n");
          if (r == null || !r.contains("DEPLOY_OK")) deployOk = false;

          String modOut = SystemInspector.rootCmd("NOH_NO_ZYGOTE=1 sh "
              + SystemInspector.shellQuote(modSh.getAbsolutePath())
              + " </dev/null >/data/local/tmp/.ksumod.out 2>&1; cat /data/local/tmp/.ksumod.out; rm -f /data/local/tmp/.ksumod.out", 60000);
          deployLog.append("[KernelSU Modules]\n").append(modOut).append("\n");
          if (modOut != null && modOut.contains("NEED_ZYGOTE_RESTART=1")) needZygoteRestart = true;

          File apk = new File(dir, "KernelSU_manager.apk");
          copyAsset("KernelSU_manager.apk", apk, false);
          String prep = "cp " + apk.getAbsolutePath() + " /data/local/tmp/KernelSU_manager.apk; chmod 644 /data/local/tmp/KernelSU_manager.apk;";
          SystemInspector.rootCmd("sh -c " + SystemInspector.shellQuote(prep), 15000);
          String inst = SystemInspector.rootCmd("pm install -r -d /data/local/tmp/KernelSU_manager.apk 2>&1", 60000);
          if (inst == null || !inst.contains("Success")) {
            SystemInspector.rootCmd("pm uninstall me.weishu.kernelsu 2>&1", 20000);
            inst = SystemInspector.rootCmd("pm install -r /data/local/tmp/KernelSU_manager.apk 2>&1", 60000);
          }
          deployLog.append("[Install KernelSU Manager]\n").append(inst).append("\n");

          String ver = SystemInspector.rootCmd("cat /proc/modules | grep kernelsu_noh; /data/adb/su -v; /data/adb/ksu/bin/ksud --version 2>&1", 10000);
          deployLog.append("[KernelSU Self-Check]\n").append(ver).append("\n");
          if (ver == null || !ver.contains("kernelsu_noh")) deployOk = false;
        }

        final boolean fOk = deployOk;
        final String fLog = deployLog.toString();
        ui.post(new Runnable() { public void run() {
          busy = false;
          ui.removeCallbacks(busyTicker);
          appendLog("\n" + fLog);
          if (fOk) {
            appendLog("[Done] " + modeLabel(mode) + " mode ready.\n");
            Toast.makeText(MainActivity.this,
                modeLabel(mode) + tr(" 模式已激活 ✓", " mode activated ✓"), Toast.LENGTH_LONG).show();
          } else {
            Toast.makeText(MainActivity.this,
                tr("部署步骤有异常，请查看终端日志", "Deployment issues detected; see Terminal logs"),
                Toast.LENGTH_LONG).show();
          }
          refreshAll(false);
        }});

        if (fOk && needZygoteRestart) {
          Thread.sleep(1200);
          ui.post(new Runnable() { public void run() {
            Toast.makeText(MainActivity.this,
                tr("正在重启系统界面以激活 Zygisk Next / LSPosed，完成后请重新打开本 App",
                   "Restarting userspace for Zygisk/LSPosed; reopen this app once ready"),
                Toast.LENGTH_LONG).show();
            appendLog("[Notice] Scheduling zygote restart for Zygisk/LSPosed activation.\n");
          }});
          Thread.sleep(1800);
          SystemInspector.rootCmd("(sleep 2; setprop ctl.restart zygote) </dev/null >/dev/null 2>&1 & echo RESTART_SCHEDULED", 10000);
        }
      } catch (Throwable t) {
        finishBusyWithError(String.valueOf(t));
      }
    }}).start();
  }

  void finishBusyWithError(final String reason) {
    ui.post(new Runnable() { public void run() {
      busy = false;
      ui.removeCallbacks(busyTicker);
      appendLog("\n[Failed] " + reason + "\n");
      Toast.makeText(MainActivity.this, reason, Toast.LENGTH_LONG).show();
      renderHomePage();
    }});
  }

  void startExportLog() {
    if (exporting) return;
    exporting = true;
    beginLoading();
    if (btnExport != null) {
      btnExport.setEnabled(false);
      btnExport.setAlpha(0.6f);
    }
    if (btnExportLabel != null) btnExportLabel.setText(tr("采集中…", "Collecting…"));
    final String uiSnap = logBuffer;
    final String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());

    new Thread(new Runnable() { public void run() {
      File outFile = null;
      String mime = "application/gzip";
      String note = "";
      try {
        if (SystemInspector.probeSocket() || SystemInspector.isSuChannel() || SystemInspector.probeSuChannel()) {
          File script = new File(getFilesDir(), "noh_softreboot_log.sh");
          copyAsset("noh_softreboot_log.sh", script, true);
          String out = SystemInspector.rootCmd("sh " + SystemInspector.shellQuote(script.getAbsolutePath()) + " 2>&1", 120000);
          String tmp = null;
          if (out != null) {
            String[] lines = out.split("\\r?\\n");
            for (int i = 0; i < lines.length; i++) {
              if (lines[i].startsWith("LOG_TMP=")) tmp = lines[i].substring(8).trim();
            }
          }
          if (tmp != null && tmp.length() > 0) {
            File dest = new File(getFilesDir(), "noh_log_" + stamp + ".tgz");
            SystemInspector.rootCmd("cp " + SystemInspector.shellQuote(tmp) + " "
                + SystemInspector.shellQuote(dest.getAbsolutePath())
                + " && chmod 644 " + SystemInspector.shellQuote(dest.getAbsolutePath()) + " && echo EXPORT_COPY_OK", 15000);
            if (dest.exists() && dest.length() > 100) outFile = dest;
            else note = "Failed to copy archive";
          } else {
            note = "Collector returned no archive path";
          }
        } else {
          note = "Root daemon not running";
        }
      } catch (Throwable t) { note = String.valueOf(t); }

      if (outFile == null) {
        try {
          File txt = new File(getFilesDir(), "noh_log_" + stamp + ".txt");
          StringBuilder sb = new StringBuilder();
          sb.append("=== KirinSU Diagnostic Log (Text Fallback) ===\n");
          sb.append("Time: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())).append("\n");
          sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
          sb.append("OS: Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
          sb.append("App: ").append(SystemInspector.appVersionLabel(MainActivity.this)).append("\n");
          sb.append("Root: ").append(envSnap.rooted ? ("Active (" + envSnap.activeMode + ")") : "Inactive").append("\n");
          sb.append("Note: ").append(note.length() == 0 ? "Root collection unavailable" : note).append("\n\n");
          sb.append("===== UI Logs =====\n").append(uiSnap).append("\n");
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
      ui.post(new Runnable() { public void run() {
        exporting = false;
        endLoading();
        if (btnExport != null) {
          btnExport.setEnabled(true);
          btnExport.setAlpha(1f);
        }
        if (btnExportLabel != null) btnExportLabel.setText(tr("导出", "Export"));
        if (f == null || !f.exists()) {
          Toast.makeText(MainActivity.this, tr("日志收集失败: ", "Export failed: ") + fe, Toast.LENGTH_LONG).show();
          return;
        }
        pendingExportFile = f;
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType(fm);
        it.putExtra(Intent.EXTRA_TITLE, f.getName());
        try {
          startActivityForResult(it, REQ_EXPORT);
        } catch (Throwable t) {
          Toast.makeText(MainActivity.this, tr("无法打开文件管理器: ", "Cannot open document picker: ") + t, Toast.LENGTH_LONG).show();
        }
      }});
    }}).start();
  }

  @Override protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (req != REQ_EXPORT) return;
    if (res != RESULT_OK || data == null || data.getData() == null || pendingExportFile == null) {
      Toast.makeText(this, tr("已取消导出", "Export cancelled"), Toast.LENGTH_SHORT).show();
      return;
    }
    final Uri uri = data.getData();
    final File f = pendingExportFile;
    new Thread(new Runnable() { public void run() {
      boolean ok = false;
      String msg = "";
      try {
        InputStream in = new FileInputStream(f);
        OutputStream out = getContentResolver().openOutputStream(uri);
        if (out == null) throw new Exception("Cannot open output stream");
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
      ui.post(new Runnable() { public void run() {
        if (fok) {
          Toast.makeText(MainActivity.this, tr("日志已导出：", "Exported: ") + f.getName(), Toast.LENGTH_LONG).show();
          appendLog("[Export] Saved: " + f.getName() + "\n");
        } else {
          Toast.makeText(MainActivity.this, tr("导出失败: ", "Export failed: ") + fmsg, Toast.LENGTH_LONG).show();
        }
      }});
    }}).start();
  }

  // ---------- log & file helpers ----------
  String modeLabel(String mode) {
    if (SystemInspector.MODE_KSU.equals(mode)) return "KernelSU";
    if (SystemInspector.MODE_PERM.equals(mode)) return tr("永久 Root（Magisk）", "Permanent Root (Magisk)");
    return "Magisk";
  }

  static String trimLog(String s) {
    if (s == null) return "";
    if (s.length() > 60000) return s.substring(s.length() - 60000);
    return s;
  }

  static String extractLastNonEmptyLine(String s) {
    if (s == null) return "";
    String[] lines = s.split("\\r?\\n");
    for (int i = lines.length - 1; i >= 0; i--) {
      String t = lines[i].trim();
      if (t.length() > 0) return t;
    }
    return "";
  }

  void setLog(final String s) {
    logBuffer = s == null ? "" : s;
    persistUiLog(true, logBuffer);
    ui.post(new Runnable() { public void run() {
      if (logView != null) {
        logView.setText(logBuffer);
        scrollLogDown();
      }
    }});
  }

  void appendLog(final String s) {
    if (s == null) return;
    logBuffer = logBuffer + s;
    if (logBuffer.length() > 80000) logBuffer = logBuffer.substring(10000);
    persistUiLog(false, s);
    ui.post(new Runnable() { public void run() {
      if (logView != null) {
        logView.setText(logBuffer);
        scrollLogDown();
      }
    }});
  }

  void scrollLogDown() {
    if (logScroll != null) {
      logScroll.post(new Runnable() { public void run() { logScroll.fullScroll(View.FOCUS_DOWN); }});
    }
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
    } catch (Throwable ignored) { }
  }

  static String readFile(File f) {
    StringBuilder sb = new StringBuilder();
    try {
      Reader r = new FileReader(f);
      char[] b = new char[4096];
      int n;
      while ((n = r.read(b)) > 0) sb.append(b, 0, n);
      r.close();
    } catch (Throwable ignored) { }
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
}
