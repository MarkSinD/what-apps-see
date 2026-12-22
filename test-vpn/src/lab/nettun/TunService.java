package lab.nettun;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.IpPrefix;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.net.InetAddress;

/**
 * Пустой туннель. Настройки как у обычной программы: весь IPv4 в туннель, свой DNS.
 * Режим exclude исключает приложения из списка Ids.OBSERVERS (раздельное туннелирование по приложениям).
 * Режим leak исключает маршрут к адресу для документации (Builder.excludeRoute, только Android 13 и новее).
 * Пакеты из туннеля никто не читает: у приложений внутри туннеля связи нет.
 *
 * Режим приходит только от собственной Activity (служба закрыта разрешением BIND_VPN_SERVICE).
 * Результат каждой команды (номер строки ресурса) записывается в state и передаётся экрану через listener.
 */
public class TunService extends VpnService {
    static final String TAG = "nettun";
    static final String SERVER = "203.0.113.7"; // RFC 5737, адрес для документации
    static final String EXTRA_MODE = "lab.nettun.MODE";

    enum Mode { FULL, EXCLUDE, LEAK }

    interface Listener { void onState(int state); }

    private static ParcelFileDescriptor tun;
    private static int state = R.string.st_off;
    static Listener listener;

    static int state() { return state; }

    static boolean supported(Mode m) {
        return m != Mode.LEAK || Build.VERSION.SDK_INT >= 33;
    }

    private void report(int s) {
        state = s;
        Log.i(TAG, "NETTUN " + getResources().getResourceEntryName(s));
        if (listener != null) listener.onState(s);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Mode mode = null;
        String raw = intent == null ? null : intent.getStringExtra(EXTRA_MODE);
        if (raw != null) {
            try { mode = Mode.valueOf(raw); } catch (IllegalArgumentException ignored) { }
        }
        close();
        if (mode == null) {
            report(raw == null ? R.string.st_off : R.string.st_error);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!supported(mode)) {
            report(R.string.btn_leak_old);
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            Builder b = new Builder()
                    .setSession("test-tunnel")
                    .addAddress("10.111.0.2", 32)
                    .addRoute("0.0.0.0", 0)
                    .addDnsServer("192.0.2.53")
                    .setMtu(1400);
            if (mode == Mode.EXCLUDE) {
                int excluded = 0;
                for (String pkg : Ids.OBSERVERS) {
                    try {
                        b.addDisallowedApplication(pkg);
                        excluded++;
                    } catch (PackageManager.NameNotFoundException ignored) {
                    }
                }
                if (excluded == 0) {
                    report(R.string.st_no_observer);
                    stopSelf();
                    return START_NOT_STICKY;
                }
            }
            if (mode == Mode.LEAK) b.excludeRoute(new IpPrefix(InetAddress.getByName(SERVER), 32));
            tun = b.establish();
            if (tun == null) {
                report(R.string.st_no_consent);
                stopSelf();
            } else {
                report(mode == Mode.FULL ? R.string.st_full : mode == Mode.EXCLUDE ? R.string.st_exclude : R.string.st_leak);
            }
        } catch (Exception e) {
            Log.e(TAG, "NETTUN " + mode + " failed", e);
            close();
            report(R.string.st_error);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onRevoke() {
        close();
        report(R.string.st_revoked);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        close();
        super.onDestroy();
    }

    private static void close() {
        try {
            if (tun != null) tun.close();
        } catch (Exception ignored) {
        }
        tun = null;
    }
}
