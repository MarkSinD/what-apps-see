package lab.netsee;

import android.net.ConnectivityManager;
import android.net.InetAddresses;
import android.net.Network;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.HttpsURLConnection;

/**
 * Один запрос HTTPS к одному сайту обычным путём приложения, только после согласия человека.
 * Сайтов два: VPN-программа может вести разные сайты разными путями, и ответа одного мало для вывода.
 * Без перенаправлений, без кэша, без повторов. Адрес возвращается вызывающему и хранится только в памяти.
 */
final class SiteCheck {
    static final String[] HOSTS = {"api.ipify.org", "icanhazip.com"};
    private static final int MAX = 64;

    static final class Result {
        Snapshot.Site site = Snapshot.Site.FAILED;
        Snapshot.SiteWhy why = Snapshot.SiteWhy.NETWORK;
        InetAddress addr;
        long handle;
    }

    private final String host;
    private volatile HttpsURLConnection conn;
    private volatile boolean aborted;

    SiteCheck(String host) { this.host = host; }

    Result run(ConnectivityManager cm) {
        Result r = new Result();
        try {
            Network n = cm.getActiveNetwork();
            r.handle = n == null ? 0 : n.getNetworkHandle();
        } catch (RuntimeException ignored) { }
        HttpsURLConnection c = null;
        try {
            c = (HttpsURLConnection) new URL("https://" + host + "/").openConnection();
            conn = c;
            if (aborted) throw new IOException("aborted");
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            c.setRequestProperty("User-Agent", "netsee"); // без модели телефона, которую пишет агент по умолчанию
            c.setRequestProperty("Accept", "text/plain");
            int code = c.getResponseCode();
            if (code != 200) { r.why = Snapshot.SiteWhy.HTTP; return r; }
            byte[] buf = new byte[MAX + 1];
            int len = 0;
            try (InputStream in = c.getInputStream()) {
                int k;
                while (len < buf.length && (k = in.read(buf, len, buf.length - len)) > 0) len += k;
            }
            String s = len == 0 || len > MAX ? "" : new String(buf, 0, len, StandardCharsets.US_ASCII).trim();
            // Только числовой адрес: никакого разрешения имён по тексту ответа
            if (s.isEmpty() || !InetAddresses.isNumericAddress(s)) { r.why = Snapshot.SiteWhy.BAD_ANSWER; return r; }
            InetAddress a = InetAddresses.parseNumericAddress(s);
            // Служебный или домашний адрес сайт увидеть не мог: ответ неверный
            if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()) {
                r.why = Snapshot.SiteWhy.BAD_ANSWER;
                return r;
            }
            r.addr = a;
            r.site = Snapshot.Site.SEEN;
            r.why = Snapshot.SiteWhy.NONE;
        } catch (SocketTimeoutException e) {
            r.why = Snapshot.SiteWhy.TIMEOUT;
        } catch (IOException | RuntimeException e) {
            r.why = Snapshot.SiteWhy.NETWORK;
        } finally {
            if (c != null) c.disconnect();
        }
        return r;
    }

    void abort() {
        aborted = true;
        HttpsURLConnection c = conn;
        if (c != null) c.disconnect();
    }
}
