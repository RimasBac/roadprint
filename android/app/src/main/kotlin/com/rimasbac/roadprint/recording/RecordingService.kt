package com.rimasbac.roadprint.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.location.LocationCompat
import androidx.core.location.altitude.AltitudeConverterCompat
import com.rimasbac.roadprint.R
import com.rimasbac.roadprint.core.CoreRepo
import com.rimasbac.roadprint.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Records a trip (docs/designs/android-app-0.1.md). A foreground service of type `location`, started from
 * the visible app by Start Trip, so while-in-use location is enough. It owns the recording lifecycle:
 * fixes and End go through one queue, so the last fix always reaches the core before the trip ends.
 */
class RecordingService : Service(), LocationListener {
    companion object {
        private const val TAG = "RoadPrint"
        const val ACTION_START = "com.rimasbac.roadprint.START"
        const val ACTION_RESUME = "com.rimasbac.roadprint.RESUME"
        const val ACTION_END = "com.rimasbac.roadprint.END"
        /** The open trip was ended elsewhere (recovery): stop listening without ending it again. */
        const val ACTION_STOP = "com.rimasbac.roadprint.STOP"
        private const val CHANNEL = "recording"
        private const val NOTIFICATION_ID = 1
        // 100 m takes 3 s even at 120 km/h. Avoid asking GPS for a fix every second.
        private const val MIN_INTERVAL_MS = 3_000L
        private const val MIN_DISTANCE_M = 100f

        fun send(context: Context, action: String) {
            val intent = Intent(context, RecordingService::class.java).setAction(action)
            // End and recovery run from the visible app and only tear down capture.
            if (action == ACTION_START || action == ACTION_RESUME) context.startForegroundService(intent)
            else context.startService(intent)
        }

        /** After a recovery choice ended the trip: stop capture if it was resumed, else just go idle. */
        fun stopCapture(context: Context) {
            when (RecordingState.flow.value) {
                is Recording.Active, Recording.Starting -> send(context, ACTION_STOP)
                else -> RecordingState.set(Recording.Idle)
            }
        }
    }

    private sealed interface Command {
        data class Fix(val location: Location) : Command
        data object End : Command
    }

    // Serialize registration and teardown with service callbacks. CoreRepo uses its own worker.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queue = Channel<Command>(Channel.UNLIMITED)
    private var listening = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        scope.launch { for (command in queue) handle(command) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (val action = intent?.action) {
            ACTION_START, ACTION_RESUME -> {
                if (!listening && RecordingState.flow.value != Recording.Starting &&
                    RecordingState.flow.value != Recording.Ending) {
                    scope.launch { begin(resume = action == ACTION_RESUME) }
                }
            }
            ACTION_STOP -> {
                RecordingState.set(Recording.Idle)
                shutdown()
            }
            ACTION_END -> if (RecordingState.flow.value != Recording.Ending) {
                RecordingState.set(Recording.Ending)
                stopListening()
                queue.trySend(Command.End)
            }
            else -> shutdown()
        }
        // A location service can't be restarted from the background: reopening the app resumes it.
        return START_NOT_STICKY
    }

    private suspend fun begin(resume: Boolean) {
        RecordingState.set(Recording.Starting)
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            val trip = if (resume) CoreRepo.recording() else CoreRepo.start()
            // A recovery choice can stop capture while the core is opening the trip.
            if (RecordingState.flow.value != Recording.Starting) return
            if (trip == null) {
                RecordingState.set(Recording.Idle)
                shutdown()
                return
            }
            val manager = getSystemService(LocationManager::class.java)
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, MIN_INTERVAL_MS, MIN_DISTANCE_M,
                this, Looper.getMainLooper())
            listening = true
            val resumedAt = if (resume) System.currentTimeMillis() else null
            RecordingState.set(Recording.Active(trip.startedAtMs, lastFixMs = resumedAt))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            fail(e)
            shutdown()
        }
    }

    private suspend fun handle(command: Command) {
        when (command) {
            is Command.Fix -> try {
                val kept = withContext(Dispatchers.IO) {
                    CoreRepo.addFixes(JSONArray().put(fix(command.location)))
                }
                val state = RecordingState.flow.value
                if (kept > 0 && state is Recording.Active) RecordingState.set(state.copy(lastFixMs = System.currentTimeMillis()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Fix not recorded", e)
            }
            Command.End -> {
                try {
                    val id = CoreRepo.end(System.currentTimeMillis())
                    RecordingState.set(Recording.Ended(id))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    fail(e)
                }
                shutdown()
            }
        }
    }

    /** One fix for the core. Altitude converted to sea level; dropped if that fails (wrong is worse than none). */
    private fun fix(location: Location): JSONObject {
        val json = JSONObject()
            .put("lat", location.latitude)
            .put("lon", location.longitude)
            .put("t", location.time)
            .put("hAcc", if (location.hasAccuracy()) location.accuracy.toDouble() else -1.0)
        try {
            if (!LocationCompat.hasMslAltitude(location) && location.hasAltitude()) {
                AltitudeConverterCompat.addMslAltitudeToLocation(this, location)
            }
            if (LocationCompat.hasMslAltitude(location)) {
                json.put("alt", LocationCompat.getMslAltitudeMeters(location))
                if (LocationCompat.hasMslAltitudeAccuracy(location)) {
                    json.put("vAcc", LocationCompat.getMslAltitudeAccuracyMeters(location).toDouble())
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "No sea-level altitude for this fix", e)
        }
        return json
    }

    private fun shutdown() {
        stopListening()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopListening() {
        if (!listening) return
        getSystemService(LocationManager::class.java).removeUpdates(this)
        listening = false
    }

    override fun onLocationChanged(location: Location) {
        if (listening) queue.trySend(Command.Fix(location))
    }

    @Deprecated("Required on API < 30")
    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun fail(e: Throwable) {
        Log.e(TAG, "Recording failed", e)
        RecordingState.set(Recording.Failed(e.message ?: e.toString()))
    }

    override fun onDestroy() {
        stopListening()
        queue.close()
        // Write buffered points before the process may go (the core keeps up to 20 in memory).
        CoroutineScope(Dispatchers.IO).launch {
            try { CoreRepo.flush() } catch (e: Throwable) { Log.w(TAG, "Flush failed", e) }
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }
}
