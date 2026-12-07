package com.medreminder.app.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;

import com.medreminder.app.WidgetUpdater;

/** 2×2 小部件 */
public class MedWidgetSmall extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        try {
            WidgetUpdater.updateAll(context);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onEnabled(Context context) {
        try {
            WidgetUpdater.updateAll(context);
        } catch (Throwable ignored) {}
    }
}
