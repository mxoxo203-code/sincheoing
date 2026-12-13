package com.example.campaignhelper

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Notifier.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, CampaignListActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, Notifier.CH_WATCH)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("기자단 감시 중")
            .setContentText("새 캠페인이 올라오면 알려드려요")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        ServiceCompat.startForeground(
            this, 1, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        if (job?.isActive != true) job = scope.launch { loop() }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun loop() {
        while (scope.isActive) {
            for (site in Site.values()) {
                try {
                    check(site)
                } catch (e: Exception) {
                    Store.setStatus(site, "${nowStr()} 오류: ${e.message}")
                }
            }
            delay(Store.intervalMin.coerceIn(1, 60) * 60_000L)
        }
    }

    private fun check(site: Site) {
        val list = Poller.fetch(this, site)
        val seen = Store.seen(site)
        if (!Store.seeded(site)) {
            // 처음 한 번은 지금 올라와 있는 글을 '이미 본 것'으로만 저장 (알림 폭탄 방지)
            seen.addAll(list.map { it.url })
            Store.setSeen(site, seen)
            Store.setSeeded(site)
            Store.setStatus(site, "${nowStr()} 확인 · 기자단 ${list.size}개 (기준 저장)")
            return
        }
        val fresh = list.filter { it.url !in seen }
        fresh.forEach { Notifier.notifyNew(this, it) }
        seen.addAll(fresh.map { it.url })
        Store.setSeen(site, seen)
        Store.setStatus(site, "${nowStr()} 확인 · 기자단 ${list.size}개 · 새 글 ${fresh.size}개")
    }

    private fun nowStr(): String = SimpleDateFormat("HH:mm", Locale.KOREA).format(Date())
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Store.init(ctx)
        if (Store.watch) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, WatchService::class.java))
        }
    }
}
