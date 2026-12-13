package com.example.campaignhelper

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

object Notifier {
    const val CH_NEW = "new_campaign"
    const val CH_WATCH = "watching"

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_NEW, "새 기자단 캠페인", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_WATCH, "감시 중 표시", NotificationManager.IMPORTANCE_LOW)
        )
    }

    @SuppressLint("MissingPermission")
    fun notifyNew(ctx: Context, c: Campaign) {
        ensureChannels(ctx)
        val base = Intent(ctx, ApplyActivity::class.java)
            .putExtra("site", c.site.name)
            .putExtra("url", c.url)
            .putExtra("title", c.title)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val id = c.url.hashCode()
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(
            ctx, id,
            Intent(ctx, CampaignListActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            flags
        )
        val apply = PendingIntent.getActivity(ctx, id + 1, Intent(base).putExtra("auto", true), flags)

        val n = NotificationCompat.Builder(ctx, CH_NEW)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("[${c.site.label}] 새 기자단")
            .setContentText(c.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(c.title))
            .setContentIntent(open)
            .addAction(0, "신청", apply)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            // 알림 권한 없음
        }
    }
}
