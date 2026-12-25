/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * PolyForm Noncommercial License 1.0.0 — personal use free,
 * commercial use requires the author's written permission.
 */
package com.mystar.htmlshell;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.RemoteViews;

/**
 * Home-screen widget for StarDock API v2 updateWidget().
 * Content pages push {title, text, url} through the host
 * bridge; the latest push is stored in SharedPreferences and
 * rendered into every placed widget. Tapping opens the pushed
 * http(s) url, or deep-links straight into the profile that
 * pushed it (stardock://open?profile=<id>, same as pinned
 * shortcuts). One widget face shows the most recent push —
 * per-profile widget instances are not distinguished.
 */
public class StarDockWidgetProvider extends AppWidgetProvider {
    static final String PREFS = "stardock-widget";

    @Override
    public void onUpdate(Context context, AppWidgetManager manager,
                         int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            manager.updateAppWidget(id, buildViews(context));
        }
    }

    /** Store a push and refresh every placed widget. Returns
     *  how many widgets are currently placed (0 = data stored,
     *  shown as soon as the user adds the widget). */
    static int push(Context context, String profileId, String title,
                    String text, String url) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString("profileId", profileId == null ? "" : profileId)
                .putString("title", title == null ? "" : title)
                .putString("text", text == null ? "" : text)
                .putString("url", url == null ? "" : url)
                .putLong("updatedAt", System.currentTimeMillis())
                .apply();
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(
                context, StarDockWidgetProvider.class));
        for (int id : ids) {
            manager.updateAppWidget(id, buildViews(context));
        }
        return ids.length;
    }

    static RemoteViews buildViews(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        String title = prefs.getString("title", "");
        String text = prefs.getString("text", "");
        String url = prefs.getString("url", "");
        String profileId = prefs.getString("profileId", "");
        RemoteViews views = new RemoteViews(
                context.getPackageName(), R.layout.widget_stardock);
        views.setTextViewText(R.id.widget_title,
                title == null || title.isEmpty()
                        ? context.getString(R.string.widget_default_title)
                        : title);
        views.setTextViewText(R.id.widget_text,
                text == null || text.isEmpty()
                        ? context.getString(R.string.widget_default_text)
                        : text);
        Intent intent;
        if (url != null && (url.startsWith("https://")
                || url.startsWith("http://"))) {
            intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        } else {
            String link = QuickConnect.buildOpenLink(
                    profileId == null ? "" : profileId);
            intent = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(link == null ? "stardock://open" : link));
            intent.setClass(context, MainActivity.class);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(
                context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pending);
        return views;
    }
}
