package com.noh.root;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.Locale;

public class UpdateChecker {
  public static final String API_LATEST_URL =
      "https://api.github.com/repos/RyanLeeZH-CN/NOH-AN01-TEMPROOT/releases/latest";
  public static final String WEB_LATEST_URL =
      "https://github.com/RyanLeeZH-CN/NOH-AN01-TEMPROOT/releases/latest";
  public static final String RELEASES_PAGE_URL =
      "https://github.com/RyanLeeZH-CN/NOH-AN01-TEMPROOT/releases";
  private static final String DOWNLOAD_PREFIX =
      "https://github.com/RyanLeeZH-CN/NOH-AN01-TEMPROOT/releases/download/";

  public static class ReleaseInfo {
    public String tagName = "";
    public String version = "";
    public String title = "";
    public String publishedDate = "";
    public String body = "";
    public String htmlUrl = RELEASES_PAGE_URL;
    public String apkName = "";
    public String apkDownloadUrl = "";
    public long apkSizeBytes = 0L;
    public boolean hasUpdate = false;
  }

  public static ReleaseInfo fetchLatest(String currentVersionName) throws Exception {
    String curVer = currentVersionName == null ? "4.3.0" : currentVersionName.trim();
    Exception firstErr = null;
    ReleaseInfo info = null;

    try {
      info = fetchViaGitHubApi(curVer);
    } catch (Exception e) {
      firstErr = e;
    }

    if (info == null || info.tagName.length() == 0) {
      try {
        info = fetchViaRedirectFallback(curVer);
      } catch (Exception e) {
        if (firstErr != null) throw firstErr;
        throw e;
      }
    }

    if (info == null || info.tagName.length() == 0) {
      throw firstErr != null ? firstErr : new IOException("No release tag found");
    }

    info.version = stripV(info.tagName);
    info.hasUpdate = compareVersions(info.version, stripV(curVer)) > 0;
    return info;
  }

  private static ReleaseInfo fetchViaGitHubApi(String curVer) throws Exception {
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(API_LATEST_URL).openConnection();
      conn.setRequestMethod("GET");
      conn.setConnectTimeout(8000);
      conn.setReadTimeout(10000);
      conn.setInstanceFollowRedirects(true);
      conn.setRequestProperty("Accept", "application/vnd.github+json");
      conn.setRequestProperty("User-Agent", "KirinSU/" + curVer);

      int code = conn.getResponseCode();
      if (code != HttpURLConnection.HTTP_OK) {
        throw new IOException("GitHub API HTTP " + code);
      }

      String raw = readStream(conn.getInputStream(), 512 * 1024);
      JSONObject json = new JSONObject(raw);

      ReleaseInfo info = new ReleaseInfo();
      info.tagName = json.optString("tag_name", "").trim();
      info.title = json.optString("name", "").trim();
      String hu = json.optString("html_url", "").trim();
      info.htmlUrl = hu.length() > 0 ? hu : RELEASES_PAGE_URL;
      String pub = json.optString("published_at", "").trim();
      if (pub.length() >= 10) {
        info.publishedDate = pub.substring(0, 10);
      }
      info.body = cleanReleaseBody(json.optString("body", ""));

      JSONArray assets = json.optJSONArray("assets");
      if (assets != null) {
        for (int i = 0; i < assets.length(); i++) {
          JSONObject a = assets.optJSONObject(i);
          if (a == null) continue;
          String name = a.optString("name", "").trim();
          String lower = name.toLowerCase(Locale.US);
          if (!lower.endsWith(".apk")) continue;
          if (lower.contains("manager")) continue;
          String url = a.optString("browser_download_url", "").trim();
          if (url.length() == 0) continue;
          boolean isKirin = lower.startsWith("kirinsu");
          if (info.apkDownloadUrl.length() == 0 || isKirin) {
            info.apkName = name;
            info.apkDownloadUrl = url;
            info.apkSizeBytes = a.optLong("size", 0L);
            if (isKirin) break;
          }
        }
      }
      return info;
    } finally {
      if (conn != null) conn.disconnect();
    }
  }

  private static ReleaseInfo fetchViaRedirectFallback(String curVer) throws Exception {
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(WEB_LATEST_URL).openConnection();
      conn.setRequestMethod("GET");
      conn.setConnectTimeout(8000);
      conn.setReadTimeout(8000);
      conn.setInstanceFollowRedirects(false);
      conn.setRequestProperty("User-Agent", "KirinSU/" + curVer);

      int code = conn.getResponseCode();
      String loc = conn.getHeaderField("Location");
      if (code < 300 || code >= 400 || loc == null) {
        throw new IOException("GitHub redirect HTTP " + code);
      }
      int idx = loc.indexOf("/releases/tag/");
      if (idx < 0) {
        throw new IOException("Unexpected redirect: " + loc);
      }
      String tag = loc.substring(idx + "/releases/tag/".length());
      int q = tag.indexOf('?');
      if (q >= 0) tag = tag.substring(0, q);
      int h = tag.indexOf('#');
      if (h >= 0) tag = tag.substring(0, h);
      tag = URLDecoder.decode(tag, "UTF-8").trim();
      if (tag.length() == 0) {
        throw new IOException("Empty release tag");
      }

      ReleaseInfo info = new ReleaseInfo();
      info.tagName = tag;
      info.htmlUrl = loc.startsWith("http") ? loc : ("https://github.com" + loc);
      info.apkName = "KirinSU-" + tag + ".apk";
      info.apkDownloadUrl = DOWNLOAD_PREFIX + tag + "/" + info.apkName;
      return info;
    } finally {
      if (conn != null) conn.disconnect();
    }
  }

  public static String stripV(String v) {
    if (v == null) return "";
    String s = v.trim();
    if (s.length() > 0 && (s.charAt(0) == 'v' || s.charAt(0) == 'V')) {
      s = s.substring(1).trim();
    }
    return s;
  }

  public static int compareVersions(String remote, String local) {
    String r = stripV(remote);
    String l = stripV(local);

    String rCore = r, rPre = "";
    int rDash = firstPreSep(r);
    if (rDash >= 0) {
      rCore = r.substring(0, rDash);
      rPre = r.substring(rDash + 1);
    }
    String lCore = l, lPre = "";
    int lDash = firstPreSep(l);
    if (lDash >= 0) {
      lCore = l.substring(0, lDash);
      lPre = l.substring(lDash + 1);
    }

    String[] rParts = rCore.length() == 0 ? new String[0] : rCore.split("\\.");
    String[] lParts = lCore.length() == 0 ? new String[0] : lCore.split("\\.");
    int n = Math.max(rParts.length, lParts.length);
    for (int i = 0; i < n; i++) {
      int rv = i < rParts.length ? parseIntSafe(rParts[i]) : 0;
      int lv = i < lParts.length ? parseIntSafe(lParts[i]) : 0;
      if (rv != lv) return rv > lv ? 1 : -1;
    }

    boolean rHasPre = rPre.length() > 0;
    boolean lHasPre = lPre.length() > 0;
    if (!rHasPre && !lHasPre) return 0;
    if (!rHasPre) return 1;
    if (!lHasPre) return -1;
    return rPre.compareToIgnoreCase(lPre);
  }

  private static int firstPreSep(String s) {
    int d = s.indexOf('-');
    int p = s.indexOf('+');
    if (d < 0) return p;
    if (p < 0) return d;
    return Math.min(d, p);
  }

  private static int parseIntSafe(String seg) {
    if (seg == null) return 0;
    int val = 0;
    for (int i = 0; i < seg.length(); i++) {
      char c = seg.charAt(i);
      if (c >= '0' && c <= '9') {
        val = val * 10 + (c - '0');
      } else {
        break;
      }
    }
    return val;
  }

  private static String cleanReleaseBody(String md) {
    if (md == null) return "";
    String text = md.replace("\r\n", "\n").replace('\r', '\n').trim();
    if (text.length() == 0) return "";

    String[] lines = text.split("\n");
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < lines.length; i++) {
      String ln = lines[i].trim();
      if (ln.startsWith("#### ")) ln = ln.substring(5).trim();
      else if (ln.startsWith("### ")) ln = ln.substring(4).trim();
      else if (ln.startsWith("## ")) ln = "【" + ln.substring(3).trim() + "】";
      else if (ln.startsWith("# ")) ln = "【" + ln.substring(2).trim() + "】";
      else if (ln.startsWith("- ")) ln = "• " + ln.substring(2).trim();
      else if (ln.startsWith("> ")) ln = ln.substring(2).trim();
      ln = ln.replace("**", "").replace("`", "");
      if (out.length() > 0) out.append('\n');
      out.append(ln);
      if (out.length() >= 1200) {
        out.append("\n…");
        break;
      }
    }
    return out.toString().trim();
  }

  private static String readStream(InputStream in, int maxBytes) throws IOException {
    ByteArrayOutputStream bo = new ByteArrayOutputStream();
    byte[] buf = new byte[8192];
    int n;
    int total = 0;
    while ((n = in.read(buf)) > 0) {
      int take = Math.min(n, maxBytes - total);
      if (take > 0) {
        bo.write(buf, 0, take);
        total += take;
      }
      if (total >= maxBytes) break;
    }
    in.close();
    return new String(bo.toByteArray(), "UTF-8");
  }
}
