package lab.netsee;

import android.content.Context;

/** Коды состояний в слова. Слова только из ресурсов, коды от языка не зависят. */
final class Text {
    static String answer(Context c, Snapshot.Answer a) {
        switch (a) {
            case YES: return c.getString(R.string.a_yes);
            case NO: return c.getString(R.string.a_no);
            default: return c.getString(R.string.a_unknown);
        }
    }

    /** Для сводки: у «не удалось» в скобках код причины, одинаковый на всех языках. */
    static String answerCode(Context c, Snapshot.Answer a, Snapshot.Why w) {
        return a == Snapshot.Answer.UNKNOWN ? answer(c, a) + " (" + w + ")" : answer(c, a);
    }

    static String why(Context c, Snapshot.Why w, int yes, int no, Snapshot.Answer a) {
        switch (w) {
            case OK: return c.getString(a == Snapshot.Answer.YES ? yes : no);
            case NO_ACTIVE: return c.getString(R.string.why_no_active);
            case NO_PROPS: return c.getString(R.string.why_no_props);
            case NET_CHANGED: return c.getString(R.string.why_net_changed);
            case EMPTY: return c.getString(R.string.why_any_empty);
            case PARTIAL: return c.getString(R.string.why_any_partial);
            case UNAVAILABLE: return c.getString(R.string.why_iface_unavailable);
            default: return c.getString(R.string.why_error);
        }
    }

    /** Крупный ответ карточки, он же строка сравнения: общий вывод по двум сайтам. */
    static String siteAnswer(Context c, Snapshot s) {
        switch (s.sitesTotal()) {
            case FAILED: return c.getString(R.string.a_unknown);
            case BASE: case BASE_ONE: return c.getString(R.string.a_seen);
            case SAME: return c.getString(R.string.a_site_same);
            case DIFFERENT: return c.getString(R.string.a_site_diff);
            case SPLIT: return c.getString(R.string.a_site_split);
            case ONE_SAME: return c.getString(R.string.a_site_one_same);
            case ONE_DIFFERENT: return c.getString(R.string.a_site_one_diff);
            case NO_COMPARE: return c.getString(R.string.a_site_nocmp);
            default: return c.getString(R.string.a_not_checked);
        }
    }

    /** Пояснение на карточке: что значит общий вывод, затем каждый сайт отдельной строкой. */
    static String siteLong(Context c, Snapshot s) {
        StringBuilder sb = new StringBuilder();
        switch (s.sitesTotal()) {
            case NOT_CHECKED: return c.getString(R.string.site_not_checked);
            case BASE: sb.append(c.getString(R.string.site_base)); break;
            case BASE_ONE: sb.append(c.getString(R.string.site_base_one)); break;
            case SAME: sb.append(c.getString(R.string.site_same)); break;
            case DIFFERENT: sb.append(c.getString(R.string.site_different)); break;
            case SPLIT: sb.append(c.getString(R.string.site_split)); break;
            case ONE_SAME: case ONE_DIFFERENT: sb.append(c.getString(R.string.site_one)); break;
            default: break;
        }
        for (int i = 0; i < s.sites.length; i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(c.getString(R.string.summary_line, SiteCheck.HOSTS[i], lowerFirst(c, siteWhy(c, s.sites[i]))));
        }
        if (s.cmpOld) sb.append('\n').append(c.getString(R.string.site_old));
        return sb.toString();
    }

    private static String siteWhy(Context c, Snapshot.SiteAnswer a) {
        if (a.site == Snapshot.Site.FAILED) {
            switch (a.why) {
                case TIMEOUT: return c.getString(R.string.site_fail_timeout);
                case HTTP: return c.getString(R.string.site_fail_http);
                case BAD_ANSWER: return c.getString(R.string.site_fail_bad);
                default: return c.getString(R.string.site_fail_network);
            }
        }
        switch (a.cmp) {
            case NO_BASE: return c.getString(R.string.site_no_base);
            case CANNOT_FAMILY: return c.getString(R.string.site_cannot_family);
            case CANNOT_NETWORK: return c.getString(R.string.site_cannot_network);
            default: return siteShort(c, a);
        }
    }

    /** Один сайт коротко, для сводки. У «не удалось» в скобках код причины. */
    static String siteShort(Context c, Snapshot.SiteAnswer a) {
        if (a.site == Snapshot.Site.NOT_CHECKED) return c.getString(R.string.sum_site_not);
        if (a.site == Snapshot.Site.FAILED) return c.getString(R.string.sum_site_fail) + " (" + a.why + ")";
        switch (a.cmp) {
            case BASE: return c.getString(R.string.sum_site_base);
            case SAME: return c.getString(R.string.sum_site_same);
            case DIFFERENT: return c.getString(R.string.sum_site_diff);
            default: return c.getString(R.string.sum_site_nocmp);
        }
    }

    static String lowerFirst(Context c, String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toLowerCase(c.getResources().getConfiguration().getLocales().get(0)) + s.substring(1);
    }

    private Text() {}
}
