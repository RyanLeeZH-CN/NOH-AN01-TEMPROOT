package com.noh.root;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class SystemInspector {
  public static final String SOCK = "/data/local/tmp/noh_root.sock";
  public static final String MODE_MAGISK = "magisk";
  public static final String MODE_KSU = "ksu";
  public static final String MODE_PERM = "perm";
  public static final String PKG_KSU_MANAGER = "me.weishu.kernelsu";
  public static final String PKG_MAGISK_MANAGER = "com.topjohnwu.magisk";
  public static final String PKG_HUAWEI_WEBVIEW = "com.huawei.webview";

  public static final String[] TARGET_MODELS = new String[] { "NOH-AN00", "NOH-AN01" };
  public static final String TARGET_MODEL = "NOH-AN00 / NOH-AN01";
  public static final String TARGET_EMUI = "EMUI 11";
  public static final String TARGET_BUILD = "11.0.0.192";
  public static final int TARGET_SDK = 29;
  public static final String TARGET_KERNEL = "4.14.116";
  public static final String TARGET_KERNEL_DATE = "Nov 8 21:19:59 CST 2021";

  public static class TargetCheck {
    public boolean modelMatch = true;
    public boolean systemMatch = true;
    public boolean kernelMatch = true;
    public boolean allMatch = true;
    public String actualModel = "";
    public String actualSystem = "";
    public String actualKernel = "";

    public String formatDetailMessage(boolean en) {
      StringBuilder sb = new StringBuilder();
      if (en) {
        sb.append("Kernel symbol offsets and the LKM strictly target the baseline below. Running on mismatched firmware or kernel will likely trigger a kernel panic/reboot.\n\n");
        sb.append("[Target Baseline]\n");
        sb.append("• Model: ").append(TARGET_MODEL).append("\n");
        sb.append("• System: ").append(TARGET_EMUI).append(" (").append(TARGET_BUILD).append(") · Android 10 (API 29)\n");
        sb.append("• Kernel: Linux ").append(TARGET_KERNEL).append(" (").append(TARGET_KERNEL_DATE).append(")\n\n");
        sb.append("[Current Device]\n");
        sb.append("• Model: ").append(actualModel).append(modelMatch ? " ✓" : " ✗ Mismatch").append("\n");
        sb.append("• System: ").append(actualSystem).append(systemMatch ? " ✓" : " ✗ Mismatch").append("\n");
        sb.append("• Kernel: ").append(actualKernel).append(kernelMatch ? " ✓" : " ✗ Mismatch");
      } else {
        sb.append("本工具内核符号偏移与 LKM 模块仅严格适配以下目标基线，版本不符时强行激活极易导致内核崩溃重启。\n\n");
        sb.append("【目标基线】\n");
        sb.append("• 机型：").append(TARGET_MODEL).append("\n");
        sb.append("• 系统：").append(TARGET_EMUI).append(" (").append(TARGET_BUILD).append(") · Android 10 (API 29)\n");
        sb.append("• 内核：Linux ").append(TARGET_KERNEL).append(" (").append(TARGET_KERNEL_DATE).append(")\n\n");
        sb.append("【当前设备】\n");
        sb.append("• 机型：").append(actualModel).append(modelMatch ? " ✓" : " ✗ 不一致").append("\n");
        sb.append("• 系统：").append(actualSystem).append(systemMatch ? " ✓" : " ✗ 不一致").append("\n");
        sb.append("• 内核：").append(actualKernel).append(kernelMatch ? " ✓" : " ✗ 不一致");
      }
      return sb.toString();
    }
  }

  public static class EnvSnapshot {
    public TargetCheck targetCheck = new TargetCheck();
    public boolean rooted;
    public boolean permRooted;
    public boolean magiskManagerInstalled;
    public String magiskManagerVersion = "";
    public String activeMode = "";
    public boolean magiskSuReady;
    public String selinux = "Enforcing";
    public String ksudVersion = "";
    public String lspdPid = "";
    public boolean zygiskInstalled;
    public boolean zygiskInjected;
    public String systemRuntime = "";
    public String mapleProp = "";
    public int enabledModules;
    public int totalModules;
    public boolean hasPendingUpdate;

    // Non-root device telemetry
    public long uptimeSeconds;
    public long memTotalKb;
    public long memAvailKb;
    public int batteryPct = -1;
    public boolean batteryCharging;
    public float batteryTempC;
    public boolean ksuManagerInstalled;
    public String ksuManagerVersion = "";
    public String webviewVersion = "";
    public boolean webviewModern;

    public String getZygiskText(boolean en) {
      if (!zygiskInstalled) return en ? "Not installed" : "未安装";
      if (zygiskInjected) return en ? "Injected (3/3)" : "已注入 (3/3)";
      return en ? "Needs soft reboot" : "待软重启注入";
    }
  }

  public static class ModuleInfo {
    public String id = "";
    public String name = "";
    public String version = "";
    public String versionCode = "";
    public String author = "";
    public String description = "";
    public boolean disabled;
    public boolean remove;
    public boolean hasUpdate;
    public boolean newInstall;
    public boolean hasWebUi;
  }

  public static String shellQuote(String s) {
    return "'" + s.replace("'", "'\\''") + "'";
  }

  public static boolean isValidModuleId(String id) {
    if (id == null || id.length() == 0 || id.length() > 96) return false;
    for (int i = 0; i < id.length(); i++) {
      char c = id.charAt(i);
      boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
          || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.';
      if (!ok) return false;
    }
    return !id.equals(".") && !id.equals("..");
  }

  // Permanent-root (FEC image + Magisk live-boot) channel: keep a single persistent interactive su shell
  // so Magisk does not pop up repeated superuser grant toasts on every probe/refresh/command.
  static volatile boolean suChannel = false;
  private static final Object SU_LOCK = new Object();
  private static Process suProcess = null;
  private static OutputStream suStdin = null;
  private static BufferedReader suStdout = null;
  private static long suSeq = 0L;

  public static boolean isSuChannel() { return suChannel; }

  private static class SuTimeoutException extends Exception {
    SuTimeoutException(String msg) { super(msg); }
  }

  private static void closeSuSessionLocked() {
    if (suStdin != null) {
      try { suStdin.close(); } catch (Throwable ignored) { }
      suStdin = null;
    }
    if (suStdout != null) {
      try { suStdout.close(); } catch (Throwable ignored) { }
      suStdout = null;
    }
    if (suProcess != null) {
      try { suProcess.destroyForcibly(); } catch (Throwable ignored) { }
      suProcess = null;
    }
  }

  public static void closeSuSession() {
    synchronized (SU_LOCK) {
      closeSuSessionLocked();
    }
  }

  private static boolean isSuAliveLocked() {
    if (suProcess == null || suStdin == null || suStdout == null) return false;
    try {
      return suProcess.isAlive();
    } catch (Throwable t) {
      return false;
    }
  }

  private static String runInSuSessionLocked(String command, int timeoutMs) throws Exception {
    final Process p = suProcess;
    final boolean[] done = new boolean[] { false };
    final boolean[] timedOut = new boolean[] { false };
    final int waitMs = timeoutMs > 0 ? timeoutMs : 120000;
    Thread watchdog = new Thread(new Runnable() {
      public void run() {
        synchronized (done) {
          if (!done[0]) {
            try { done.wait(waitMs); } catch (InterruptedException ignored) { }
          }
          if (done[0]) return;
          timedOut[0] = true;
        }
        try { p.destroyForcibly(); } catch (Throwable ignored) { }
      }
    });
    watchdog.setDaemon(true);
    watchdog.start();
    try {
      long seq = ++suSeq;
      String marker = "__NOH_SU_EOF_" + seq + "__";
      String payload = "/system/bin/sh -c " + shellQuote(command)
          + " </dev/null 2>&1; printf '\\n" + marker + "\\n'\n";
      suStdin.write(payload.getBytes("UTF-8"));
      suStdin.flush();

      StringBuilder sb = new StringBuilder();
      boolean gotMarker = false;
      String line;
      while ((line = suStdout.readLine()) != null) {
        int pos = line.indexOf(marker);
        if (pos >= 0) {
          if (pos > 0) {
            sb.append(line, 0, pos);
          } else if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') {
            sb.setLength(sb.length() - 1);
          }
          gotMarker = true;
          break;
        }
        sb.append(line).append('\n');
      }
      if (!gotMarker) {
        closeSuSessionLocked();
        if (timedOut[0]) throw new SuTimeoutException("su command timed out after " + waitMs + "ms");
        throw new Exception("su session closed unexpectedly");
      }
      return sb.toString();
    } catch (Exception e) {
      closeSuSessionLocked();
      if (timedOut[0] && !(e instanceof SuTimeoutException)) {
        throw new SuTimeoutException("su command timed out after " + waitMs + "ms");
      }
      throw e;
    } finally {
      synchronized (done) {
        done[0] = true;
        done.notifyAll();
      }
    }
  }

  private static boolean ensureSuSessionLocked() {
    if (isSuAliveLocked()) return true;
    closeSuSessionLocked();
    try {
      ProcessBuilder pb = new ProcessBuilder("/vendor/bin/su");
      pb.redirectErrorStream(true);
      suProcess = pb.start();
      suStdin = suProcess.getOutputStream();
      suStdout = new BufferedReader(new InputStreamReader(suProcess.getInputStream(), "UTF-8"));
      String idOut = runInSuSessionLocked("id", 4000);
      if (idOut != null && idOut.contains("uid=0")) {
        return true;
      }
    } catch (Throwable ignored) { }
    closeSuSessionLocked();
    return false;
  }

  static String suRootCmd(String command, int timeoutMs) throws Exception {
    synchronized (SU_LOCK) {
      boolean reused = isSuAliveLocked();
      if (!reused && !ensureSuSessionLocked()) {
        throw new Exception("su channel unavailable");
      }
      try {
        return runInSuSessionLocked(command, timeoutMs);
      } catch (SuTimeoutException te) {
        throw te;
      } catch (Exception firstErr) {
        if (!reused) throw firstErr;
        if (!ensureSuSessionLocked()) throw firstErr;
        return runInSuSessionLocked(command, timeoutMs);
      }
    }
  }

  public static boolean probeSuChannel() {
    synchronized (SU_LOCK) {
      return ensureSuSessionLocked();
    }
  }

  public static boolean probeSocket() {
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

  public static String rootCmd(String command) throws Exception {
    return rootCmd(command, 120000);
  }

  public static String rootCmd(String command, int timeoutMs) throws Exception {
    if (suChannel || !probeSocket()) {
      if (suChannel || probeSuChannel()) {
        suChannel = true;
        return suRootCmd(command, timeoutMs);
      }
    }
    LocalSocket s = new LocalSocket();
    try {
      s.connect(new LocalSocketAddress(SOCK, LocalSocketAddress.Namespace.FILESYSTEM));
      if (timeoutMs > 0) {
        try { s.setSoTimeout(timeoutMs); } catch (Throwable ignored) { }
      }
      OutputStream os = s.getOutputStream();
      os.write((command + "\n").getBytes("UTF-8"));
      os.flush();
      try { s.shutdownOutput(); } catch (Throwable ignored) { }
      InputStream in = s.getInputStream();
      ByteArrayOutputStream bo = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
      String r = new String(bo.toByteArray(), "UTF-8");
      int idx = r.lastIndexOf("__RC=");
      if (idx >= 0) {
        int cut = idx;
        if (cut > 0 && r.charAt(cut - 1) == '\n') cut--;
        r = r.substring(0, cut);
      }
      return r;
    } finally {
      try { s.close(); } catch (Throwable ignored) { }
    }
  }

  public static String sysProp(String key, String def) {
    try {
      Class<?> c = Class.forName("android.os.SystemProperties");
      java.lang.reflect.Method m = c.getMethod("get", String.class, String.class);
      Object v = m.invoke(null, key, def);
      return v == null ? def : String.valueOf(v);
    } catch (Throwable t) {
      return def;
    }
  }

  public static String readSmall(String path, int max) {
    StringBuilder sb = new StringBuilder();
    try {
      Reader r = new FileReader(path);
      char[] b = new char[4096];
      int n;
      while ((n = r.read(b)) > 0 && sb.length() < max) sb.append(b, 0, n);
      r.close();
    } catch (Throwable ignored) { }
    return sb.toString();
  }

  public static String emuiShort() {
    String e = sysProp("ro.build.version.emui", "");
    if (e.length() > 0) {
      for (int k = 0; k < e.length(); k++) {
        char ch = e.charAt(k);
        if (ch >= '0' && ch <= '9') {
          int s = k;
          while (k + 1 < e.length() && ((e.charAt(k + 1) >= '0' && e.charAt(k + 1) <= '9') || e.charAt(k + 1) == '.')) k++;
          String seg = e.substring(s, k + 1);
          if (seg.indexOf('.') >= 0) return "EMUI " + seg.substring(0, seg.indexOf('.'));
        }
      }
      return e;
    }
    return "Android " + Build.VERSION.RELEASE;
  }

  public static String firmwareShort() {
    String disp = Build.DISPLAY == null ? "" : Build.DISPLAY.trim();
    if (Build.MODEL != null && disp.startsWith(Build.MODEL + " ")) {
      disp = disp.substring(Build.MODEL.length() + 1).trim();
    }
    int paren = disp.indexOf('(');
    if (paren > 0) disp = disp.substring(0, paren).trim();
    if (disp.length() == 0) return "Android " + Build.VERSION.RELEASE;
    return disp + " · Android " + Build.VERSION.RELEASE;
  }

  public static boolean isSupportedModel(String model) {
    if (model == null) return false;
    String m = model.trim();
    for (int i = 0; i < TARGET_MODELS.length; i++) {
      if (TARGET_MODELS[i].equalsIgnoreCase(m)) return true;
    }
    return false;
  }

  public static TargetCheck checkTargetCompatibility() {
    TargetCheck tc = new TargetCheck();
    String model = Build.MODEL == null ? "" : Build.MODEL.trim();
    String emui = emuiShort();
    String disp = Build.DISPLAY == null ? "" : Build.DISPLAY.trim();
    String kShort = kernelShort();
    String procVer = readSmall("/proc/version", 512).trim();

    tc.actualModel = model.length() > 0 ? model : "Unknown";
    tc.actualSystem = emui + " · " + (disp.length() > 0 ? disp : ("Android " + Build.VERSION.RELEASE))
        + " (API " + Build.VERSION.SDK_INT + ")";
    tc.actualKernel = procVer.length() > 0 ? kernelFullText() : ("Linux " + kShort);

    tc.modelMatch = isSupportedModel(model);
    tc.systemMatch = (Build.VERSION.SDK_INT == TARGET_SDK)
        && TARGET_EMUI.equals(emui)
        && disp.contains(TARGET_BUILD);
    boolean kOk = kShort.startsWith(TARGET_KERNEL);
    if (kOk && procVer.length() > 0) {
      kOk = procVer.contains(TARGET_KERNEL) && procVer.contains(TARGET_KERNEL_DATE);
    }
    tc.kernelMatch = kOk;
    tc.allMatch = tc.modelMatch && tc.systemMatch && tc.kernelMatch;
    return tc;
  }

  public static String kernelShort() {
    String v = System.getProperty("os.version", "");
    return v.length() == 0 ? "4.14.116" : v;
  }

  public static String kernelFullText() {
    String v = readSmall("/proc/version", 512).trim();
    if (v.startsWith("Linux version ")) v = v.substring(14);
    if (v.length() == 0) {
      String arch = System.getProperty("os.arch", "aarch64");
      return "Linux " + kernelShort() + " · " + arch;
    }
    int p = v.indexOf(" (");
    int q = v.lastIndexOf(") ");
    if (p > 0 && q > p) return v.substring(0, p) + " · " + v.substring(q + 2).trim();
    return v;
  }

  public static String formatUptime(long seconds, boolean en) {
    if (seconds < 60) return en ? (seconds + "s") : (seconds + " 秒");
    long min = seconds / 60;
    if (min < 60) return en ? (min + " min") : (min + " 分钟");
    long hr = min / 60;
    long rem = min % 60;
    if (hr < 24) return en ? (hr + "h " + rem + "m") : (hr + " 小时 " + rem + " 分钟");
    return en ? ((hr / 24) + "d " + (hr % 24) + "h") : ((hr / 24) + " 天 " + (hr % 24) + " 小时");
  }

  public static String screenInfo(Context ctx, boolean en) {
    try {
      DisplayMetrics dm = new DisplayMetrics();
      WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
      if (wm != null) {
        wm.getDefaultDisplay().getRealMetrics(dm);
        return dm.widthPixels + " × " + dm.heightPixels + " · " + dm.densityDpi + " dpi";
      }
    } catch (Throwable ignored) { }
    return en ? "Unknown" : "未知";
  }

  public static String abiText() {
    try {
      if (Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0) return Build.SUPPORTED_ABIS[0];
    } catch (Throwable ignored) { }
    return "arm64-v8a";
  }

  public static String appVersionName(Context ctx) {
    try {
      PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
      return pi.versionName == null ? "5.0.0" : pi.versionName;
    } catch (Throwable t) {
      return "5.0.0";
    }
  }

  public static String appVersionLabel(Context ctx) {
    try {
      PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
      return pi.versionName + " (" + pi.versionCode + ")";
    } catch (Throwable t) {
      return "5.0.0 (20)";
    }
  }

  public static EnvSnapshot queryEnvSnapshot(Context ctx) {
    EnvSnapshot snap = new EnvSnapshot();
    snap.targetCheck = checkTargetCompatibility();
    snap.uptimeSeconds = SystemClock.elapsedRealtime() / 1000L;

    // Memory
    String mem = readSmall("/proc/meminfo", 4096);
    snap.memTotalKb = parseMemKb(mem, "MemTotal:");
    snap.memAvailKb = parseMemKb(mem, "MemAvailable:");
    if (snap.memAvailKb <= 0) snap.memAvailKb = parseMemKb(mem, "MemFree:");

    // Battery
    try {
      Intent bi = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
      if (bi != null) {
        int lv = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int sc = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (lv >= 0 && sc > 0) snap.batteryPct = (lv * 100) / sc;
        int st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        snap.batteryCharging = (st == BatteryManager.BATTERY_STATUS_CHARGING
            || st == BatteryManager.BATTERY_STATUS_FULL);
        int tmp = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        snap.batteryTempC = tmp / 10.0f;
      }
    } catch (Throwable ignored) { }

    // PackageManager checks (no root required)
    try {
      PackageInfo pi = ctx.getPackageManager().getPackageInfo(PKG_KSU_MANAGER, 0);
      snap.ksuManagerInstalled = true;
      snap.ksuManagerVersion = (pi.versionName == null ? "" : pi.versionName) + " (" + pi.versionCode + ")";
    } catch (Throwable t) {
      snap.ksuManagerInstalled = false;
    }

    try {
      PackageInfo mp = ctx.getPackageManager().getPackageInfo(PKG_MAGISK_MANAGER, 0);
      snap.magiskManagerInstalled = true;
      snap.magiskManagerVersion = (mp.versionName == null ? "" : mp.versionName) + " (" + mp.versionCode + ")";
    } catch (Throwable t) {
      snap.magiskManagerInstalled = false;
    }

    try {
      PackageInfo wv = ctx.getPackageManager().getPackageInfo(PKG_HUAWEI_WEBVIEW, 0);
      snap.webviewVersion = wv.versionName == null ? String.valueOf(wv.versionCode) : wv.versionName;
      int dot = snap.webviewVersion.indexOf('.');
      if (dot > 0) {
        int major = Integer.parseInt(snap.webviewVersion.substring(0, dot));
        snap.webviewModern = major >= 12;
      }
    } catch (Throwable t) {
      snap.webviewVersion = "";
    }

    snap.mapleProp = sysProp("persist.mygote.ss.disable", "0");

    // Root probe: stage5 daemon socket (temporary root) first; otherwise su channel (permanent Magisk live-boot)
    boolean up = probeSocket();
    if (up) {
      suChannel = false;
      closeSuSession();
    } else if (probeSuChannel()) {
      suChannel = true;
      snap.permRooted = true;
      up = true;
    }
    snap.rooted = up;
    if (!up) return snap;

    try {
      String probe = "echo \"MOD=$(grep -c '^kernelsu_noh ' /proc/modules 2>/dev/null)\";"
          + "echo \"SUV=$(/system/bin/su -v 2>/dev/null | head -1)\";"
          + "echo \"SE=$(getenforce 2>/dev/null)\";"
          + "echo \"SELMODE=$(cat /data/local/tmp/.noh_selinux_state 2>/dev/null)\";"
          + "echo \"KSUVER=$(/data/adb/ksu/bin/ksud --version 2>/dev/null | head -1)\";"
          + "echo \"LSPD=$(pidof lspd 2>/dev/null | awk '{print $1}')\";"
          + "if [ -d /data/adb/modules/zygisksu ] && [ ! -e /data/adb/modules/zygisksu/disable ]; then "
          + "  echo \"ZYG_INST=1\";"
          + "  echo \"ZYG=$(/data/adb/modules/zygisksu/bin/zygiskd status 2>/dev/null | tr '\\n' ' ')\";"
          + "else echo \"ZYG_INST=0\"; fi;"
          + "ss=$(pidof system_server 2>/dev/null | awk '{print $1}');"
          + "if [ -n \"$ss\" ] && grep -qa libmaplecore-all \"/proc/$ss/maps\" 2>/dev/null; then echo \"RT=Maple\"; else echo \"RT=ART\"; fi;"
          + "echo \"MAPLEPROP=$(getprop persist.mygote.ss.disable 2>/dev/null)\";"
          + "mc=0; mt=0; upd=0;"
          + "for d in /data/adb/modules/*; do [ -d \"$d\" ] || continue; [ -e \"$d/remove\" ] && continue; mt=$((mt+1)); [ ! -e \"$d/disable\" ] && mc=$((mc+1)); done;"
          + "for u in /data/adb/modules_update/*; do [ -d \"$u\" ] && upd=1; done;"
          + "echo \"MODCNT=$mc/$mt\"; echo \"MODUPD=$upd\"";

      String out = rootCmd(probe, 6000);
      if (out != null) {
        String[] lines = out.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
          String ln = lines[i].trim();
          if (ln.startsWith("MOD=")) {
            snap.activeMode = ln.substring(4).trim().startsWith("1") ? MODE_KSU : MODE_MAGISK;
          } else if (ln.startsWith("SUV=")) {
            snap.magiskSuReady = ln.contains("NOH-Magisk");
          } else if (ln.startsWith("SE=")) {
            String se = ln.substring(3).trim();
            if (se.length() > 0) snap.selinux = se;
          } else if (ln.startsWith("SELMODE=")) {
            if (!snap.permRooted) {
              String sm = ln.substring(8).trim();
              if ("Permissive".equalsIgnoreCase(sm)) snap.selinux = "Permissive";
              else if ("Enforcing".equalsIgnoreCase(sm)) snap.selinux = "Enforcing";
            }
          } else if (ln.startsWith("KSUVER=")) {
            snap.ksudVersion = ln.substring(7).trim();
          } else if (ln.startsWith("LSPD=")) {
            snap.lspdPid = ln.substring(5).trim();
          } else if (ln.startsWith("ZYG_INST=")) {
            snap.zygiskInstalled = "1".equals(ln.substring(9).trim());
          } else if (ln.startsWith("ZYG=")) {
            String z = ln.substring(4);
            if (z.contains("zygote_states:3") || z.contains("inject_state:1")) {
              snap.zygiskInjected = true;
            }
          } else if (ln.startsWith("RT=")) {
            snap.systemRuntime = ln.substring(3).trim();
          } else if (ln.startsWith("MAPLEPROP=")) {
            String mp = ln.substring(10).trim();
            if (mp.length() > 0) snap.mapleProp = mp;
          } else if (ln.startsWith("MODCNT=")) {
            String[] parts = ln.substring(7).trim().split("/");
            if (parts.length == 2) {
              try {
                snap.enabledModules = Integer.parseInt(parts[0]);
                snap.totalModules = Integer.parseInt(parts[1]);
              } catch (Throwable ignored) { }
            }
          } else if (ln.startsWith("MODUPD=")) {
            snap.hasPendingUpdate = "1".equals(ln.substring(7).trim());
          }
        }
      }
      if (snap.activeMode.length() == 0) snap.activeMode = MODE_MAGISK;
    } catch (Throwable t) {
      if (snap.activeMode.length() == 0) snap.activeMode = MODE_MAGISK;
    }
    if (snap.permRooted) snap.activeMode = MODE_PERM;
    return snap;
  }

  public static List<ModuleInfo> loadModules() {
    List<ModuleInfo> list = new ArrayList<ModuleInfo>();
    boolean sockOk = probeSocket();
    if (sockOk) {
      suChannel = false;
      closeSuSession();
    } else if (!suChannel && !probeSuChannel()) {
      return list;
    }
    try {
      String cmd = "for d in /data/adb/modules/*; do "
          + "[ -d \"$d\" ] || continue; id=$(basename \"$d\"); "
          + "echo '===MOD_BEGIN==='; echo \"ID=$id\"; "
          + "[ -e \"$d/disable\" ] && echo 'DISABLED=1' || echo 'DISABLED=0'; "
          + "[ -e \"$d/remove\" ] && echo 'REMOVE=1' || echo 'REMOVE=0'; "
          + "[ -d \"/data/adb/modules_update/$id\" ] && echo 'UPDATE=1' || echo 'UPDATE=0'; "
          + "[ -f \"$d/webroot/index.html\" ] && echo 'WEBUI=1' || echo 'WEBUI=0'; "
          + "if [ -f \"$d/module.prop\" ]; then cat \"$d/module.prop\"; fi; "
          + "echo '===MOD_END==='; done; "
          + "for u in /data/adb/modules_update/*; do "
          + "[ -d \"$u\" ] || continue; id=$(basename \"$u\"); [ -d \"/data/adb/modules/$id\" ] && continue; "
          + "echo '===MOD_BEGIN==='; echo \"ID=$id\"; echo 'DISABLED=0'; echo 'REMOVE=0'; echo 'NEW_INSTALL=1'; "
          + "[ -f \"$u/webroot/index.html\" ] && echo 'WEBUI=1' || echo 'WEBUI=0'; "
          + "if [ -f \"$u/module.prop\" ]; then cat \"$u/module.prop\"; fi; "
          + "echo '===MOD_END==='; done";

      String out = rootCmd(cmd, 8000);
      if (out == null) return list;
      String[] lines = out.split("\\r?\\n");
      ModuleInfo cur = null;
      for (int i = 0; i < lines.length; i++) {
        String ln = lines[i];
        if ("===MOD_BEGIN===".equals(ln.trim())) {
          cur = new ModuleInfo();
        } else if ("===MOD_END===".equals(ln.trim())) {
          if (cur != null && cur.id.length() > 0) {
            if (cur.name.length() == 0) cur.name = cur.id;
            list.add(cur);
          }
          cur = null;
        } else if (cur != null) {
          int eq = ln.indexOf('=');
          if (eq <= 0) continue;
          String k = ln.substring(0, eq).trim();
          String v = ln.substring(eq + 1).trim();
          if ("ID".equals(k)) cur.id = v;
          else if ("DISABLED".equals(k)) cur.disabled = "1".equals(v);
          else if ("REMOVE".equals(k)) cur.remove = "1".equals(v);
          else if ("UPDATE".equals(k)) cur.hasUpdate = "1".equals(v);
          else if ("NEW_INSTALL".equals(k)) cur.newInstall = "1".equals(v);
          else if ("WEBUI".equals(k)) cur.hasWebUi = "1".equals(v);
          else if ("name".equals(k)) cur.name = v;
          else if ("version".equals(k)) cur.version = v;
          else if ("versionCode".equals(k)) cur.versionCode = v;
          else if ("author".equals(k)) cur.author = v;
          else if ("description".equals(k)) cur.description = v;
        }
      }
      Collections.sort(list, new Comparator<ModuleInfo>() {
        public int compare(ModuleInfo a, ModuleInfo b) {
          return a.name.compareToIgnoreCase(b.name);
        }
      });
    } catch (Throwable ignored) { }
    return list;
  }

  public static boolean setModuleEnabled(String id, boolean enabled) {
    if (!isValidModuleId(id)) return false;
    try {
      String path = "/data/adb/modules/" + id + "/disable";
      String cmd = enabled
          ? ("rm -f " + shellQuote(path) + " && echo MOD_OK")
          : ("touch " + shellQuote(path) + " && echo MOD_OK");
      String res = rootCmd(cmd, 6000);
      return res != null && res.contains("MOD_OK");
    } catch (Throwable t) {
      return false;
    }
  }

  private static long parseMemKb(String text, String key) {
    int i = text.indexOf(key);
    if (i < 0) return 0;
    int j = text.indexOf('\n', i);
    String line = text.substring(i + key.length(), j < 0 ? text.length() : j).trim();
    String[] parts = line.split("\\s+");
    try {
      return Long.parseLong(parts[0]);
    } catch (Throwable t) {
      return 0;
    }
  }

  public static String formatGb(long kb) {
    if (kb <= 0) return "0.0 GB";
    return String.format(Locale.US, "%.1f GB", kb / 1024.0 / 1024.0);
  }
}
