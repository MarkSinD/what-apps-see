package lab.netsee;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.net.NetworkInterface;
import java.util.Enumeration;
import java.util.Locale;
import java.util.Objects;

/**
 * Локальный замер: три признака, которые Android даёт любому приложению с обычным разрешением
 * ACCESS_NETWORK_STATE. Наружу ничего не отправляет, ни с чем не соединяется, имён и адресов не хранит.
 */
final class Measure {
    static final class Out {
        Snapshot snapshot;
        long handle; // активная сеть на момент замера, только в памяти
    }

    @SuppressWarnings("deprecation") // getAllNetworks: на API 29-35 работает, замены с тем же смыслом нет
    static Out run(Context ctx, Mode mode) {
        ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
        Snapshot s = new Snapshot(mode);
        Network before = null;
        try { before = cm.getActiveNetwork(); } catch (RuntimeException ignored) { }

        // 1. Активная сеть приложения
        try {
            if (before == null) { s.active = Snapshot.Answer.UNKNOWN; s.activeWhy = Snapshot.Why.NO_ACTIVE; }
            else {
                NetworkCapabilities c = cm.getNetworkCapabilities(before);
                if (c == null) { s.active = Snapshot.Answer.UNKNOWN; s.activeWhy = Snapshot.Why.NO_PROPS; }
                else {
                    s.active = c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? Snapshot.Answer.YES : Snapshot.Answer.NO;
                    s.activeWhy = Snapshot.Why.OK;
                }
            }
        } catch (RuntimeException e) { s.active = Snapshot.Answer.UNKNOWN; s.activeWhy = Snapshot.Why.ERROR; }

        // 2. Все сети, которые Android показывает приложению
        try {
            Network[] all = cm.getAllNetworks();
            s.nets = all.length;
            for (Network n : all) {
                NetworkCapabilities c = cm.getNetworkCapabilities(n);
                if (c == null) s.unread++;
                else if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) s.vpnNets++;
            }
            if (s.vpnNets > 0) { s.any = Snapshot.Answer.YES; s.anyWhy = Snapshot.Why.OK; }
            else if (s.nets == 0) { s.any = Snapshot.Answer.UNKNOWN; s.anyWhy = Snapshot.Why.EMPTY; }
            else if (s.unread > 0) { s.any = Snapshot.Answer.UNKNOWN; s.anyWhy = Snapshot.Why.PARTIAL; }
            else { s.any = Snapshot.Answer.NO; s.anyWhy = Snapshot.Why.OK; }
        } catch (RuntimeException e) { s.any = Snapshot.Answer.UNKNOWN; s.anyWhy = Snapshot.Why.ERROR; }

        // 3. Интерфейсы: только счёт, имена не сохраняются
        try {
            Enumeration<NetworkInterface> e = NetworkInterface.getNetworkInterfaces();
            if (e == null) { s.iface = Snapshot.Answer.UNKNOWN; s.ifaceWhy = Snapshot.Why.UNAVAILABLE; }
            else {
                while (e.hasMoreElements()) {
                    NetworkInterface ni = e.nextElement();
                    s.ifaces++;
                    boolean up;
                    try { up = ni.isUp(); } catch (Exception ex) { up = false; }
                    if (up && looksLikeTunnel(ni.getName())) s.tuns++;
                }
                if (s.ifaces == 0) { s.iface = Snapshot.Answer.UNKNOWN; s.ifaceWhy = Snapshot.Why.UNAVAILABLE; }
                else { s.iface = s.tuns > 0 ? Snapshot.Answer.YES : Snapshot.Answer.NO; s.ifaceWhy = Snapshot.Why.OK; }
            }
        } catch (Exception e) { s.iface = Snapshot.Answer.UNKNOWN; s.ifaceWhy = Snapshot.Why.ERROR; }

        // Сеть сменилась за время замера: показания несогласованы
        Network after = null;
        try { after = cm.getActiveNetwork(); } catch (RuntimeException ignored) { }
        if (!Objects.equals(before, after)) {
            s.active = s.any = s.iface = Snapshot.Answer.UNKNOWN;
            s.activeWhy = s.anyWhy = s.ifaceWhy = Snapshot.Why.NET_CHANGED;
        }
        Out o = new Out();
        o.snapshot = s;
        o.handle = before == null ? 0 : before.getNetworkHandle();
        return o;
    }

    /**
     * Косвенный признак по началу имени поднятого интерфейса. Владельца туннеля и путь пакетов он не устанавливает.
     * tunl0 (служебное устройство ядра для IP в IP, есть почти везде и выключено) не считается.
     * ipsec тоже не считается: такой интерфейс телефон может поднять сам для звонков по Wi-Fi, без VPN.
     * Системный VPN с ipsec всё равно виден по флагу сети, первым двум признакам.
     */
    static boolean looksLikeTunnel(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        if (n.startsWith("tunl")) return false;
        return n.startsWith("tun") || n.startsWith("ppp") || n.startsWith("tap") || n.startsWith("wg");
    }

    private Measure() {}
}
