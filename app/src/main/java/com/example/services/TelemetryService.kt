package com.example.services

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.example.CruzeApplication

class TelemetryService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? CruzeApplication
        app?.container?.logger?.info("TelemetryService", "Serviço de telemetria ativo em segundo plano.")
        return START_STICKY
    }
}
