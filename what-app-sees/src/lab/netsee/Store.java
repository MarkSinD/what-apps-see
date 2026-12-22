package lab.netsee;

import android.content.Context;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * Замеры: по одному на режим, во внутренней памяти приложения (files/checks.txt), запись атомарная.
 * Адреса выхода и номера сетей только в памяти процесса: на диск, на экран и в сводку они не попадают.
 */
final class Store {
    private static Store inst;

    private final AtomicFile file;
    private final EnumMap<Mode, Snapshot> snaps = new EnumMap<>(Mode.class);
    private final EnumMap<Mode, InetAddress[]> addr = new EnumMap<>(Mode.class);
    private final EnumMap<Mode, Long> handle = new EnumMap<>(Mode.class);

    static Store get(Context c) {
        if (inst == null) inst = new Store(c.getApplicationContext());
        return inst;
    }

    private Store(Context app) {
        file = new AtomicFile(new File(app.getFilesDir(), "checks.txt"));
        load();
    }

    Snapshot get(Mode m) { return snaps.get(m); }

    boolean isEmpty() { return snaps.isEmpty(); }

    int count() { return snaps.size(); }

    /** Новый локальный замер заменяет прежний замер этого режима целиком, вместе с ответами сайтов. */
    void putLocal(Snapshot s, long h) {
        snaps.put(s.mode, s);
        addr.remove(s.mode);
        if (h != 0) handle.put(s.mode, h); else handle.remove(s.mode);
        if (s.mode == Mode.NONE) baseReplaced();
        recompute();
        save();
    }

    void putSites(Mode m, SiteCheck.Result[] rs) {
        Snapshot s = snaps.get(m);
        if (s == null) return;
        s.cmpOld = false;
        InetAddress[] got = new InetAddress[rs.length];
        Long h = handle.get(m);
        for (int i = 0; i < rs.length; i++) {
            Snapshot.SiteAnswer a = s.sites[i];
            a.site = rs[i].site;
            a.why = rs[i].why;
            if (a.site != Snapshot.Site.SEEN) a.cmp = Snapshot.Cmp.NONE;
            else if (h == null || h != rs[i].handle) a.cmp = Snapshot.Cmp.CANNOT_NETWORK; // сеть сменилась после замера
            else {
                got[i] = rs[i].addr;
                a.cmp = m == Mode.NONE ? Snapshot.Cmp.BASE : Snapshot.Cmp.NO_BASE;
            }
        }
        addr.put(m, got);
        if (m == Mode.NONE) baseReplaced();
        recompute();
        save();
    }

    /** Перенести замер к другому режиму (человек ошибся с отметкой). Замер того режима заменяется. */
    void move(Mode from, Mode to) {
        Snapshot s = snaps.remove(from);
        if (s == null || from == to) { if (s != null) snaps.put(from, s); return; }
        s.mode = to;
        snaps.put(to, s);
        InetAddress[] a = addr.remove(from);
        Long h = handle.remove(from);
        addr.remove(to);
        handle.remove(to);
        if (a != null) addr.put(to, a);
        if (h != null) handle.put(to, h);
        for (Snapshot.SiteAnswer x : s.sites) {
            if (x.site != Snapshot.Site.SEEN || x.cmp == Snapshot.Cmp.CANNOT_NETWORK) continue;
            x.cmp = to == Mode.NONE ? Snapshot.Cmp.BASE : Snapshot.Cmp.NO_BASE;
            s.cmpOld = false;
        }
        if (from == Mode.NONE || to == Mode.NONE) baseReplaced();
        recompute();
        save();
    }

    void deleteAll() {
        snaps.clear();
        addr.clear();
        handle.clear();
        file.delete();
    }

    /** Точка отсчёта сменилась или пропала: прежние выводы о совпадении больше не опираются на неё. */
    private void baseReplaced() {
        for (Mode m : new Mode[]{Mode.VPN, Mode.EXCLUDED}) {
            Snapshot s = snaps.get(m);
            if (s == null) continue;
            for (Snapshot.SiteAnswer x : s.sites) {
                if (x.cmp != Snapshot.Cmp.SAME && x.cmp != Snapshot.Cmp.DIFFERENT && x.cmp != Snapshot.Cmp.CANNOT_FAMILY) continue;
                x.cmp = Snapshot.Cmp.NO_BASE;
                s.cmpOld = false;
            }
        }
    }

    private void recompute() {
        InetAddress[] bases = addr.get(Mode.NONE);
        for (Mode m : new Mode[]{Mode.VPN, Mode.EXCLUDED}) {
            Snapshot s = snaps.get(m);
            InetAddress[] all = addr.get(m);
            if (s == null || all == null) continue;
            for (int i = 0; i < all.length; i++) { // каждый сайт сравнивается только сам с собой
                InetAddress a = all[i], base = bases == null ? null : bases[i];
                Snapshot.SiteAnswer x = s.sites[i];
                if (a == null || x.site != Snapshot.Site.SEEN) continue;
                s.cmpOld = false;
                if (base == null) x.cmp = Snapshot.Cmp.NO_BASE;
                else if ((a instanceof Inet4Address) != (base instanceof Inet4Address)) x.cmp = Snapshot.Cmp.CANNOT_FAMILY;
                else x.cmp = Arrays.equals(a.getAddress(), base.getAddress()) ? Snapshot.Cmp.SAME : Snapshot.Cmp.DIFFERENT;
            }
        }
    }

    private void save() {
        StringBuilder sb = new StringBuilder("v=1\n");
        for (Snapshot s : snaps.values()) s.write(sb);
        FileOutputStream o = null;
        try {
            o = file.startWrite();
            o.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(o);
        } catch (Exception e) {
            if (o != null) file.failWrite(o);
        }
    }

    private void load() {
        Map<String, String> kv = new HashMap<>();
        try {
            String text = new String(file.readFully(), StandardCharsets.UTF_8);
            for (String line : text.split("\n")) {
                int eq = line.indexOf('=');
                if (eq > 0) kv.put(line.substring(0, eq), line.substring(eq + 1).trim());
            }
        } catch (Exception e) {
            return; // файла нет: замеров ещё не было
        }
        for (Mode m : Mode.values()) {
            Snapshot s = Snapshot.read(m, kv);
            if (s != null) snaps.put(m, s);
        }
    }
}
