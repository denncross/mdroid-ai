package com.mdroid.ai;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen widget (Phase 4): one-tap AI Agents / Terminal /
 *  Local Web. */
public class MdroidWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context,
                         AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            android.content.res.Resources res =
                    context.getResources();
            String pkg = context.getPackageName();
            RemoteViews views = new RemoteViews(pkg,
                    res.getIdentifier("widget_mdroid",
                            "layout", pkg));
            views.setOnClickPendingIntent(
                    res.getIdentifier("widget_agents",
                            "id", pkg),
                    open(context, MdroidShellActivity.class, 1, null));
            Intent term = new Intent(context,
                    TerminalActivity.class);
            term.putExtra("mode", "ubuntu");
            views.setOnClickPendingIntent(res.getIdentifier("widget_terminal", "id", pkg),
                    pending(context, term, 2));
            views.setOnClickPendingIntent(res.getIdentifier("widget_web", "id", pkg),
                    open(context, LocalWebActivity.class, 3,
                            null));
            manager.updateAppWidget(id, views);
        }
    }

    private PendingIntent open(Context ctx, Class<?> target,
                               int code, String mode) {
        Intent i = new Intent(ctx, target);
        if (mode != null) i.putExtra("mode", mode);
        return pending(ctx, i, code);
    }

    private PendingIntent pending(Context ctx, Intent i,
                                  int code) {
        // SINGLE_TOP: without it, tapping the widget while the
        // activity is in the stack destroys and recreates it,
        // killing every terminal tab / the MCP session.
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(ctx, code, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }
}
