package lab.netsee;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

/**
 * Сводка для отправки. Строится только из перечислений и счётчиков замера, версии приложения, номера версии Android
 * и ссылки на репозиторий.
 * Свободного текста из системы в ней нет: ни адресов, ни имён сетей и приложений, ни модели, ни времени.
 */
final class Summary {
    static String build(Context c, Store store, boolean withAndroid) {
        StringBuilder sb = new StringBuilder();
        sb.append(c.getString(R.string.summary_head, c.getString(R.string.app_name), appVersion(c)));
        if (withAndroid) sb.append('\n').append(android(c));
        for (Mode m : Mode.values()) {
            Snapshot s = store.get(m);
            sb.append("\n\n").append(c.getString(m.label));
            if (s == null) {
                sb.append(": ").append(c.getString(R.string.compare_missing));
                continue;
            }
            line(c, sb, R.string.q_active_short, Text.answerCode(c, s.active, s.activeWhy));
            line(c, sb, R.string.q_any_short, Text.answerCode(c, s.any, s.anyWhy));
            line(c, sb, R.string.q_iface_short, Text.answerCode(c, s.iface, s.ifaceWhy));
            sb.append('\n').append(c.getString(R.string.sum_counts, s.nets, s.vpnNets, s.ifaces, s.tuns));
            for (int i = 0; i < s.sites.length; i++) {
                line(c, sb, c.getString(R.string.q_site_short, SiteCheck.HOSTS[i]), Text.siteShort(c, s.sites[i]));
            }
        }
        sb.append("\n\n").append(c.getString(R.string.sum_repo, Ids.REPO));
        return sb.toString();
    }

    /** «Android 16 (API 36)». Номер релиза берётся, только если это число вида 16 или 12.1. */
    static String android(Context c) {
        String rel = Build.VERSION.RELEASE;
        if (rel == null || !rel.matches("[0-9]{1,2}(\\.[0-9]{1,2})?")) rel = "?";
        return c.getString(R.string.summary_android, rel, Build.VERSION.SDK_INT);
    }

    static String appVersion(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            String v = p.versionName;
            return v != null && v.matches("[0-9]{1,2}(\\.[0-9]{1,2}){0,2}") ? v : "?";
        } catch (Exception e) {
            return "?";
        }
    }

    /** «Вопрос: ответ»: вопрос с заглавной, ответ со строчной, чтобы строки читались одинаково. */
    private static void line(Context c, StringBuilder sb, int q, String a) { line(c, sb, c.getString(q), a); }

    private static void line(Context c, StringBuilder sb, String qs, String a) {
        java.util.Locale loc = c.getResources().getConfiguration().getLocales().get(0);
        qs = qs.isEmpty() ? qs : qs.substring(0, 1).toUpperCase(loc) + qs.substring(1);
        sb.append('\n').append(c.getString(R.string.summary_line, qs, Text.lowerFirst(c, a)));
    }

    private Summary() {}
}
