package lab.netsee;

import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Работа живёт в процессе, а не в Activity: поворот экрана, смена темы или языка не начинают замер заново.
 * Каждая попытка получает номер; отменённая или устаревшая попытка свой результат не записывает.
 * Все поля меняются только в главном потоке.
 */
final class Session {
    enum Kind { LOCAL, SITE }

    interface Listener { void onSessionChanged(); }

    private static final long SITE_DEADLINE_MS = 15000;
    private static final ExecutorService EX = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object DEADLINE = new Object();

    static Kind running;
    static Mode runningMode;
    static int attempt;
    static int completed;
    static Listener listener;
    private static SiteCheck[] sites;

    static int startLocal(Context ctx, Mode m) {
        if (running != null) return attempt;
        Context app = ctx.getApplicationContext();
        final int id = ++attempt;
        running = Kind.LOCAL;
        runningMode = m;
        EX.execute(() -> {
            Measure.Out o = Measure.run(app, m);
            MAIN.post(() -> {
                if (id != attempt) return;
                Store.get(app).putLocal(o.snapshot, o.handle);
                finish(id);
            });
        });
        return id;
    }

    static int startSite(Context ctx, Mode m) {
        if (running != null) return attempt;
        Context app = ctx.getApplicationContext();
        final int id = ++attempt;
        running = Kind.SITE;
        runningMode = m;
        SiteCheck[] sc = new SiteCheck[SiteCheck.HOSTS.length];
        SiteCheck.Result[] res = new SiteCheck.Result[sc.length];
        for (int i = 0; i < sc.length; i++) sc[i] = new SiteCheck(SiteCheck.HOSTS[i]);
        sites = sc;
        ConnectivityManager cm = app.getSystemService(ConnectivityManager.class);
        MAIN.postAtTime(() -> {
            if (id != attempt) return;
            for (int i = 0; i < sc.length; i++) {
                if (res[i] != null) continue; // этот сайт успел ответить
                sc[i].abort();
                res[i] = new SiteCheck.Result();
                res[i].why = Snapshot.SiteWhy.TIMEOUT;
            }
            Store.get(app).putSites(m, res);
            finish(id);
        }, DEADLINE, android.os.SystemClock.uptimeMillis() + SITE_DEADLINE_MS);
        for (int i = 0; i < sc.length; i++) {
            final int n = i;
            EX.execute(() -> {
                SiteCheck.Result r = sc[n].run(cm);
                MAIN.post(() -> {
                    if (id != attempt || running == null || res[n] != null) return;
                    res[n] = r;
                    for (SiteCheck.Result one : res) if (one == null) return; // ждём второй сайт
                    Store.get(app).putSites(m, res);
                    finish(id);
                });
            });
        }
        return id;
    }

    /** Отмена: прежний итог остаётся, запоздалый ответ игнорируется. */
    static void cancel() {
        if (running == null) return;
        attempt++;
        if (sites != null) for (SiteCheck s : sites) s.abort();
        clear();
        if (listener != null) listener.onSessionChanged();
    }

    private static void finish(int id) {
        completed = id;
        clear();
        if (listener != null) listener.onSessionChanged();
    }

    private static void clear() {
        MAIN.removeCallbacksAndMessages(DEADLINE);
        running = null;
        runningMode = null;
        sites = null;
    }

    private Session() {}
}
