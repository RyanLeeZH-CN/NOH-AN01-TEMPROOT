package com.noh.root;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

public class M3Palette {
  public static final String THEME_SYSTEM = "system";
  public static final String THEME_LIGHT  = "light";
  public static final String THEME_DARK   = "dark";

  public static final String SEED_INDIGO  = "indigo";
  public static final String SEED_EMERALD = "emerald";
  public static final String SEED_VIOLET  = "violet";
  public static final String SEED_CORAL   = "coral";

  public final boolean isDark;
  public final String seedKey;
  public final String seedName;

  public final int background;
  public final int surface;
  public final int surfaceContainerLowest;
  public final int surfaceContainerLow;
  public final int surfaceContainer;
  public final int surfaceContainerHigh;
  public final int surfaceContainerHighest;

  public final int primary;
  public final int onPrimary;
  public final int primaryContainer;
  public final int onPrimaryContainer;

  public final int secondary;
  public final int onSecondary;
  public final int secondaryContainer;
  public final int onSecondaryContainer;

  public final int tertiary;
  public final int onTertiary;
  public final int tertiaryContainer;
  public final int onTertiaryContainer;

  public final int error;
  public final int onError;
  public final int errorContainer;
  public final int onErrorContainer;

  public final int warning;
  public final int warningContainer;
  public final int onWarningContainer;

  public final int success;
  public final int successContainer;
  public final int onSuccessContainer;

  public final int onSurface;
  public final int onSurfaceVariant;
  public final int outline;
  public final int outlineVariant;
  public final int scrim;
  public final int rippleOnSurface;
  public final int rippleOnPrimary;

  private M3Palette(
      boolean isDark, String seedKey, String seedName,
      int background, int surface,
      int surfaceContainerLowest, int surfaceContainerLow, int surfaceContainer,
      int surfaceContainerHigh, int surfaceContainerHighest,
      int primary, int onPrimary, int primaryContainer, int onPrimaryContainer,
      int secondary, int onSecondary, int secondaryContainer, int onSecondaryContainer,
      int tertiary, int onTertiary, int tertiaryContainer, int onTertiaryContainer,
      int error, int onError, int errorContainer, int onErrorContainer,
      int warning, int warningContainer, int onWarningContainer,
      int success, int successContainer, int onSuccessContainer,
      int onSurface, int onSurfaceVariant, int outline, int outlineVariant) {
    this.isDark = isDark;
    this.seedKey = seedKey;
    this.seedName = seedName;
    this.background = background;
    this.surface = surface;
    this.surfaceContainerLowest = surfaceContainerLowest;
    this.surfaceContainerLow = surfaceContainerLow;
    this.surfaceContainer = surfaceContainer;
    this.surfaceContainerHigh = surfaceContainerHigh;
    this.surfaceContainerHighest = surfaceContainerHighest;
    this.primary = primary;
    this.onPrimary = onPrimary;
    this.primaryContainer = primaryContainer;
    this.onPrimaryContainer = onPrimaryContainer;
    this.secondary = secondary;
    this.onSecondary = onSecondary;
    this.secondaryContainer = secondaryContainer;
    this.onSecondaryContainer = onSecondaryContainer;
    this.tertiary = tertiary;
    this.onTertiary = onTertiary;
    this.tertiaryContainer = tertiaryContainer;
    this.onTertiaryContainer = onTertiaryContainer;
    this.error = error;
    this.onError = onError;
    this.errorContainer = errorContainer;
    this.onErrorContainer = onErrorContainer;
    this.warning = warning;
    this.warningContainer = warningContainer;
    this.onWarningContainer = onWarningContainer;
    this.success = success;
    this.successContainer = successContainer;
    this.onSuccessContainer = onSuccessContainer;
    this.onSurface = onSurface;
    this.onSurfaceVariant = onSurfaceVariant;
    this.outline = outline;
    this.outlineVariant = outlineVariant;
    this.scrim = 0x80000000;
    this.rippleOnSurface = isDark ? 0x24FFFFFF : 0x1A000000;
    this.rippleOnPrimary = isDark ? 0x28000000 : 0x33FFFFFF;
  }

  public static int withAlpha(int color, int alpha) {
    return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
  }

  public static int seedPreviewColor(String seedKey) {
    if (SEED_EMERALD.equals(seedKey)) return 0xFF146C43;
    if (SEED_VIOLET.equals(seedKey)) return 0xFF6750A4;
    if (SEED_CORAL.equals(seedKey)) return 0xFF9C4228;
    return 0xFF395BA9;
  }

  public static String seedDisplayName(String seedKey) {
    return seedDisplayName(seedKey, false);
  }

  public static String seedDisplayName(String seedKey, boolean en) {
    if (SEED_EMERALD.equals(seedKey)) return en ? "Emerald" : "森系绿";
    if (SEED_VIOLET.equals(seedKey)) return en ? "Violet" : "紫罗兰";
    if (SEED_CORAL.equals(seedKey)) return en ? "Coral" : "丹霞橙";
    return en ? "Indigo" : "静谧蓝";
  }

  public static boolean isDarkMode(Context ctx, String themeMode) {
    if (THEME_DARK.equals(themeMode)) return true;
    if (THEME_LIGHT.equals(themeMode)) return false;
    int night = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
    return night == Configuration.UI_MODE_NIGHT_YES;
  }

  public static M3Palette resolve(Context ctx, String themeMode, String seedKey) {
    boolean dark = isDarkMode(ctx, themeMode);
    boolean en = I18n.isEn(ctx);
    String seed = seedKey == null ? SEED_INDIGO : seedKey;
    if (SEED_EMERALD.equals(seed)) return dark ? emeraldDark(en) : emeraldLight(en);
    if (SEED_VIOLET.equals(seed)) return dark ? violetDark(en) : violetLight(en);
    if (SEED_CORAL.equals(seed)) return dark ? coralDark(en) : coralLight(en);
    return dark ? indigoDark(en) : indigoLight(en);
  }

  private static M3Palette indigoLight(boolean en) {
    return new M3Palette(
        false, SEED_INDIGO, seedDisplayName(SEED_INDIGO, en),
        0xFFFAF9FD, 0xFFFAF9FD,
        0xFFFFFFFF, 0xFFF4F3F7, 0xFFEEEDF1, 0xFFE8E7EC, 0xFFE2E2E6,
        0xFF395BA9, 0xFFFFFFFF, 0xFFDAE2FF, 0xFF001847,
        0xFF575E71, 0xFFFFFFFF, 0xFFDBE2F9, 0xFF141B2C,
        0xFF725572, 0xFFFFFFFF, 0xFFFDD7FA, 0xFF2A132C,
        0xFFBA1A1A, 0xFFFFFFFF, 0xFFFFDAD6, 0xFF410002,
        0xFF7D5700, 0xFFFFEAC2, 0xFF2B1B00,
        0xFF146C2E, 0xFFC4EED0, 0xFF072711,
        0xFF1A1B20, 0xFF44464F, 0xFF757780, 0xFFC5C6D0
    );
  }

  private static M3Palette indigoDark(boolean en) {
    return new M3Palette(
        true, SEED_INDIGO, seedDisplayName(SEED_INDIGO, en),
        0xFF111318, 0xFF111318,
        0xFF0C0E13, 0xFF1A1B20, 0xFF1E2025, 0xFF282A2F, 0xFF33353A,
        0xFFB2C5FF, 0xFF002B73, 0xFF1E438F, 0xFFDAE2FF,
        0xFFBFC6DC, 0xFF293041, 0xFF3F4759, 0xFFDBE2F9,
        0xFFDFBBDE, 0xFF412742, 0xFF593E5A, 0xFFFDD7FA,
        0xFFFFB4AB, 0xFF690005, 0xFF93000A, 0xFFFFDAD6,
        0xFFF5BF48, 0xFF4E3700, 0xFFFFDEA6,
        0xFF84D996, 0xFF005221, 0xFFC4EED0,
        0xFFE2E2E9, 0xFFC5C6D0, 0xFF8F9099, 0xFF44464F
    );
  }

  private static M3Palette emeraldLight(boolean en) {
    return new M3Palette(
        false, SEED_EMERALD, seedDisplayName(SEED_EMERALD, en),
        0xFFF6FBF6, 0xFFF6FBF6,
        0xFFFFFFFF, 0xFFF0F5F0, 0xFFEAEFEA, 0xFFE4EAE4, 0xFFDFE4DF,
        0xFF146C43, 0xFFFFFFFF, 0xFFB7F1CD, 0xFF002111,
        0xFF4D6355, 0xFFFFFFFF, 0xFFD0E8D7, 0xFF0B1F14,
        0xFF3B6470, 0xFFFFFFFF, 0xFFBEEAF7, 0xFF001F27,
        0xFFBA1A1A, 0xFFFFFFFF, 0xFFFFDAD6, 0xFF410002,
        0xFF7D5700, 0xFFFFEAC2, 0xFF2B1B00,
        0xFF146C2E, 0xFFC4EED0, 0xFF072711,
        0xFF171D19, 0xFF404943, 0xFF707972, 0xFFC0C9C1
    );
  }

  private static M3Palette emeraldDark(boolean en) {
    return new M3Palette(
        true, SEED_EMERALD, seedDisplayName(SEED_EMERALD, en),
        0xFF0F1511, 0xFF0F1511,
        0xFF0A100C, 0xFF171D19, 0xFF1B211D, 0xFF262B27, 0xFF303632,
        0xFF83D6A6, 0xFF00391F, 0xFF005230, 0xFFB7F1CD,
        0xFFB4CCBC, 0xFF203529, 0xFF364B3F, 0xFFD0E8D7,
        0xFFA3CDDB, 0xFF023640, 0xFF214C58, 0xFFBEEAF7,
        0xFFFFB4AB, 0xFF690005, 0xFF93000A, 0xFFFFDAD6,
        0xFFF5BF48, 0xFF4E3700, 0xFFFFDEA6,
        0xFF84D996, 0xFF005221, 0xFFC4EED0,
        0xFFDFE4DF, 0xFFC0C9C1, 0xFF8A938C, 0xFF404943
    );
  }

  private static M3Palette violetLight(boolean en) {
    return new M3Palette(
        false, SEED_VIOLET, seedDisplayName(SEED_VIOLET, en),
        0xFFFEF7FF, 0xFFFEF7FF,
        0xFFFFFFFF, 0xFFF7F2FA, 0xFFF3EDF7, 0xFFECE6F0, 0xFFE6E0E9,
        0xFF6750A4, 0xFFFFFFFF, 0xFFEADDFF, 0xFF21005D,
        0xFF625B71, 0xFFFFFFFF, 0xFFE8DEF8, 0xFF1D192B,
        0xFF7D5260, 0xFFFFFFFF, 0xFFFFD8E4, 0xFF31111D,
        0xFFBA1A1A, 0xFFFFFFFF, 0xFFFFDAD6, 0xFF410002,
        0xFF7D5700, 0xFFFFEAC2, 0xFF2B1B00,
        0xFF146C2E, 0xFFC4EED0, 0xFF072711,
        0xFF1D1B20, 0xFF49454F, 0xFF79747E, 0xFFCAC4D0
    );
  }

  private static M3Palette violetDark(boolean en) {
    return new M3Palette(
        true, SEED_VIOLET, seedDisplayName(SEED_VIOLET, en),
        0xFF141218, 0xFF141218,
        0xFF0F0D13, 0xFF1D1B20, 0xFF211F26, 0xFF2B2930, 0xFF36343B,
        0xFFD0BCFF, 0xFF381E72, 0xFF4F378B, 0xFFEADDFF,
        0xFFCCC2DC, 0xFF332D41, 0xFF4A4458, 0xFFE8DEF8,
        0xFFEFB8C8, 0xFF492532, 0xFF633B48, 0xFFFFD8E4,
        0xFFFFB4AB, 0xFF690005, 0xFF93000A, 0xFFFFDAD6,
        0xFFF5BF48, 0xFF4E3700, 0xFFFFDEA6,
        0xFF84D996, 0xFF005221, 0xFFC4EED0,
        0xFFE6E0E9, 0xFFCAC4D0, 0xFF938F99, 0xFF49454F
    );
  }

  private static M3Palette coralLight(boolean en) {
    return new M3Palette(
        false, SEED_CORAL, seedDisplayName(SEED_CORAL, en),
        0xFFFFF8F6, 0xFFFFF8F6,
        0xFFFFFFFF, 0xFFFCF1EE, 0xFFF6EBE8, 0xFFF0E5E2, 0xFFEAE0DD,
        0xFF9C4228, 0xFFFFFFFF, 0xFFFFDBCF, 0xFF390B00,
        0xFF77574D, 0xFFFFFFFF, 0xFFFFDBCF, 0xFF2C160E,
        0xFF6B5D2F, 0xFFFFFFFF, 0xFFF5E1A7, 0xFF231B00,
        0xFFBA1A1A, 0xFFFFFFFF, 0xFFFFDAD6, 0xFF410002,
        0xFF7D5700, 0xFFFFEAC2, 0xFF2B1B00,
        0xFF146C2E, 0xFFC4EED0, 0xFF072711,
        0xFF231917, 0xFF53433F, 0xFF85736E, 0xFFD8C2BC
    );
  }

  private static M3Palette coralDark(boolean en) {
    return new M3Palette(
        true, SEED_CORAL, seedDisplayName(SEED_CORAL, en),
        0xFF1A110F, 0xFF1A110F,
        0xFF140C0A, 0xFF231917, 0xFF271D1B, 0xFF322825, 0xFF3D322F,
        0xFFFFB59C, 0xFF5D1803, 0xFF7C2B13, 0xFFFFDBCF,
        0xFFE7BDB0, 0xFF442A21, 0xFF5D4036, 0xFFFFDBCF,
        0xFFD8C58D, 0xFF3A2F05, 0xFF52461A, 0xFFF5E1A7,
        0xFFFFB4AB, 0xFF690005, 0xFF93000A, 0xFFFFDAD6,
        0xFFF5BF48, 0xFF4E3700, 0xFFFFDEA6,
        0xFF84D996, 0xFF005221, 0xFFC4EED0,
        0xFFF1DFDA, 0xFFD8C2BC, 0xFFA08C87, 0xFF53433F
    );
  }
}
