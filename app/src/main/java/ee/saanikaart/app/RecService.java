package ee.saanikaart.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.io.File;
import java.io.FileWriter;
import java.util.Locale;

/**
 * Esiplaani teenus, mis salvestab GPS-punkte faili ka siis, kui ekraan on lukus,
 * avatud on teine äpp või Saanikaart on suletud. Punktid loeb veebiosa failist.
 */
public class RecService extends Service implements LocationListener {
    public static final String ACTION_STOP = "ee.saanikaart.app.STOP";
    static final String CHANNEL = "salvestus";
    static volatile boolean running = false;

    private LocationManager lm;
    private PowerManager.WakeLock wl;
    private int count = 0;

    static File trackFile(Context c) {
        return new File(c.getFilesDir(), "rada.txt");
    }

    static int pointCount = 0;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Sõidu salvestamine", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Näidatakse, kui Saanikaart salvestab sõitu");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stop = new Intent(this, RecService.class).setAction(ACTION_STOP);
        PendingIntent ps = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle("Saanikaart salvestab sõitu")
                .setContentText("Puuduta, et avada kaart")
                .setSmallIcon(R.drawable.ic_stat)
                .setOngoing(true)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(null, "Lõpeta", ps).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            running = true;
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "saanikaart:salvestus");
            wl.acquire(12 * 60 * 60 * 1000L);
            lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            try {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this, Looper.getMainLooper());
            } catch (SecurityException e) {
                stopSelf();
            }
        }
        return START_STICKY;
    }

    @Override
    public void onLocationChanged(Location l) {
        if (l.hasAccuracy() && l.getAccuracy() > 50) return;
        String line = String.format(Locale.US, "%.6f,%.6f,%d,%.2f,%.1f\n",
                l.getLatitude(), l.getLongitude(), l.getTime() / 1000,
                l.hasSpeed() ? l.getSpeed() : -1f, l.hasAccuracy() ? l.getAccuracy() : 0f);
        try (FileWriter w = new FileWriter(trackFile(this), true)) {
            w.write(line);
        } catch (Exception ignored) {
        }
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Äpp suleti – salvestamine jätkub
    }

    @Override
    public void onDestroy() {
        running = false;
        if (lm != null) lm.removeUpdates(this);
        if (wl != null && wl.isHeld()) wl.release();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
