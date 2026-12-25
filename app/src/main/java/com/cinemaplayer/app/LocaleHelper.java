package com.cinemaplayer.app;

import android.content.Context;
import android.content.res.Configuration;
import android.os.LocaleList;

import java.util.Locale;

/**
 * Applies user-selected in-app locale (Auto, Arabic, English) cleanly on Android 7 through Android 16.
 */
public class LocaleHelper {

    public static Context wrap(Context base) {
        if (base == null) return null;
        PlaybackPrefs prefs = new PlaybackPrefs(base);
        String lang = prefs.getLanguage();
        if (PlaybackPrefs.LANG_AUTO.equals(lang) || lang == null || lang.isEmpty()) {
            return base;
        }
        Locale locale = new Locale(lang);
        Locale.setDefault(locale);
        Configuration config = new Configuration(base.getResources().getConfiguration());
        config.setLocale(locale);
        config.setLocales(new LocaleList(locale));
        config.setLayoutDirection(locale);
        return base.createConfigurationContext(config);
    }
}
