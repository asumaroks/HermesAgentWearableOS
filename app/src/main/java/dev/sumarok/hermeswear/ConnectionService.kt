package dev.sumarok.hermeswear

import android.app.*
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat

class ConnectionService : Service() {
    override fun onCreate() {
        super.onCreate()
        val runtime = (application as HermesApplication).runtime
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(41, NotificationCompat.Builder(this, "hermes-connection").setSmallIcon(R.drawable.ic_hermes).setContentTitle("Hermes Wear").setContentText("Фоновое подключение включено").setContentIntent(pending).setOngoing(true).build())
        runtime.reconnectSaved()
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onBind(intent: Intent?): IBinder? = null
}
