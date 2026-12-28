package com.noh.root;

import android.content.Context;

import java.util.Locale;

public class I18n {
  public static final String LANG_SYSTEM = "system";
  public static final String LANG_ZH     = "zh";
  public static final String LANG_EN     = "en";

  public static String getLangPref(Context ctx) {
    String v = ctx.getSharedPreferences("noh", Context.MODE_PRIVATE).getString("lang", LANG_SYSTEM);
    if (LANG_ZH.equals(v) || LANG_EN.equals(v)) return v;
    return LANG_SYSTEM;
  }

  public static void setLangPref(Context ctx, String pref) {
    String v = (LANG_ZH.equals(pref) || LANG_EN.equals(pref)) ? pref : LANG_SYSTEM;
    ctx.getSharedPreferences("noh", Context.MODE_PRIVATE).edit().putString("lang", v).apply();
  }

  public static boolean isEn(Context ctx) {
    String pref = getLangPref(ctx);
    if (LANG_EN.equals(pref)) return true;
    if (LANG_ZH.equals(pref)) return false;
    String sysLang = Locale.getDefault().getLanguage();
    return !"zh".equalsIgnoreCase(sysLang);
  }

  public static String s(Context ctx, String zh, String en) {
    return isEn(ctx) ? en : zh;
  }
}
