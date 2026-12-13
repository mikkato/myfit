package ru.myfit.health.sensor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.SensorManager
import android.os.IBinder
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ru.myfit.health.R

/**
 * Foreground-сервис Tier 0 (ТЗ §6.2): держит регистрацию `Sensor.TYPE_STEP_COUNTER`,
 * каждый сэмпл гонит в [StepCounterSensorSource.applySample] (per-sample persist —
 * переживает смерть процесса и ночной doze). Манифест-проводку (service,
 * `foregroundServiceType="health"`, FOREGROUND_SERVICE_HEALTH, ACTIVITY_RECOGNITION,
 * POST_NOTIFICATIONS) делает app — см. отчёт кодера.
 *
 * Зависимости ([makeSource]) устанавливает приложение при старте
 * (AppContainer в :app; TODO(M4): перенести на DI-граф приложения, когда появится).
 * Без установленных зависимостей сервис честно останавливается — не крашится.
 */
class StepCounterService : Service() {

    private var source: StepCounterSensorSource? = null
    private var sensorManager: SensorManager? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        val src = dependencies?.invoke()
        if (src == null) {
            stopSelf()
            return
        }
        val sensor = StepCounterSensorSource.stepCounter(this)
        val sm = getSystemService(SensorManager::class.java)
        if (sensor == null || sm == null ||
            !StepCounterSensorSource.hasActivityRecognition(this)
        ) {
            stopSelf()
            return
        }
        source = src
        sensorManager = sm
        startForegroundCompat()
        sm.registerListener(src, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Намерение явное (запуск/остановка пользователем) — не пересоздавать после kill.
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        sensorManager?.unregisterListener(source)
        source = null
        sensorManager = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat() {
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.mf_health_notification_title))
            .setSmallIcon(R.drawable.mf_health_notification_icon)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        // health-тип обязателен на API 34+ (ТЗ §6.2); notification — обязательный компаньон FGS.
        // Service.startForeground(id, notification, type) — API 29+, minSdk 31 позволяет напрямую.
        startForeground(NOTIFICATION_ID, notification, FOREGROUND_SERVICE_TYPE_HEALTH)
    }

    companion object {
        const val CHANNEL_ID = "mf_health"
        const val NOTIFICATION_ID = 4201
        const val ACTION_STOP = "ru.myfit.health.action.STEP_SENSOR_STOP"

        /** Устанавливается приложением (:app AppContainer) до первого запуска сервиса. */
        @Volatile
        var dependencies: (() -> StepCounterSensorSource)? = null

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context, Intent(context, StepCounterService::class.java),
            )
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, StepCounterService::class.java).setAction(ACTION_STOP),
            )
        }

        /**
         * Нейтральная формулировка канала (ТЗ §4.15 «без трек-текста про еду/тело»;
         * здесь — служебный канал FGS). Вызывается и из :app для предзаказа канала.
         */
        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.mf_health_channel_name),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            }
        }
    }
}
