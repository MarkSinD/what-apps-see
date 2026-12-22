package lab.netsee;

import java.util.Map;

/**
 * Один замер одного режима. Только перечисления и счётчики: ни адресов, ни имён, ни времени.
 * Из этих полей независимо строятся карточки на экране и сводка для отправки.
 */
final class Snapshot {
    enum Answer { YES, NO, UNKNOWN }

    /** Почему получен ответ. Коды не зависят от языка. */
    enum Why { OK, NO_ACTIVE, NO_PROPS, NET_CHANGED, ERROR, EMPTY, PARTIAL, UNAVAILABLE }

    enum Site { NOT_CHECKED, SEEN, FAILED }

    enum SiteWhy { NONE, TIMEOUT, HTTP, BAD_ANSWER, NETWORK }

    /** Сравнение адреса у одного сайта с ответом того же сайта в режиме «Без VPN» в том же сеансе. */
    enum Cmp { NONE, BASE, SAME, DIFFERENT, NO_BASE, CANNOT_FAMILY, CANNOT_NETWORK }

    /** Общий вывод по всем сайтам. */
    enum Sites { NOT_CHECKED, FAILED, BASE, BASE_ONE, SAME, DIFFERENT, SPLIT, ONE_SAME, ONE_DIFFERENT, NO_COMPARE }

    /** Ответ одного сайта: без самого адреса. */
    static final class SiteAnswer {
        Site site = Site.NOT_CHECKED;
        SiteWhy why = SiteWhy.NONE;
        Cmp cmp = Cmp.NONE;
    }

    /** Сколько сайтов спрашиваем. Имена: SiteCheck.HOSTS. */
    static final int SITES = 2;

    Mode mode;
    Answer active = Answer.UNKNOWN;
    Why activeWhy = Why.ERROR;
    Answer any = Answer.UNKNOWN;
    Why anyWhy = Why.ERROR;
    int nets, vpnNets, unread;
    Answer iface = Answer.UNKNOWN;
    Why ifaceWhy = Why.ERROR;
    int ifaces, tuns;
    final SiteAnswer[] sites = new SiteAnswer[SITES];
    /** Сравнение посчитано в прошлом сеансе: адресов в памяти уже нет. */
    boolean cmpOld;

    Snapshot(Mode mode) {
        this.mode = mode;
        for (int i = 0; i < SITES; i++) sites[i] = new SiteAnswer();
    }

    /** Вывод «совпал» или «другой» у обоих, только если сравнить удалось оба ответа. Сбой не считается другим адресом. */
    Sites sitesTotal() {
        int asked = 0, seen = 0, base = 0, same = 0, diff = 0;
        for (SiteAnswer a : sites) {
            if (a.site != Site.NOT_CHECKED) asked++;
            if (a.site != Site.SEEN) continue;
            seen++;
            if (a.cmp == Cmp.BASE) base++;
            if (a.cmp == Cmp.SAME) same++;
            if (a.cmp == Cmp.DIFFERENT) diff++;
        }
        if (asked == 0) return Sites.NOT_CHECKED;
        if (seen == 0) return Sites.FAILED;
        if (base > 0) return base == SITES ? Sites.BASE : Sites.BASE_ONE;
        if (same > 0 && diff > 0) return Sites.SPLIT;
        if (same > 0) return same == SITES ? Sites.SAME : Sites.ONE_SAME;
        if (diff > 0) return diff == SITES ? Sites.DIFFERENT : Sites.ONE_DIFFERENT;
        return Sites.NO_COMPARE;
    }

    /** Общий ответ: «да», если есть хоть один признак; «нет», если все три прочитаны и признаков нет. */
    Answer verdict() {
        if (active == Answer.YES || any == Answer.YES || iface == Answer.YES) return Answer.YES;
        if (active == Answer.NO && any == Answer.NO && iface == Answer.NO) return Answer.NO;
        return Answer.UNKNOWN;
    }

    /** Отметка режима расходится с тем, что показал Android. */
    boolean mismatch() {
        switch (mode) {
            case NONE: return active == Answer.YES || any == Answer.YES;
            case VPN: return active == Answer.NO && any == Answer.NO;
            case EXCLUDED: return active == Answer.YES;
            default: return false;
        }
    }

    void write(StringBuilder sb) {
        String p = mode.key + ".";
        put(sb, p + "active", active); put(sb, p + "activeWhy", activeWhy);
        put(sb, p + "any", any); put(sb, p + "anyWhy", anyWhy);
        put(sb, p + "nets", nets); put(sb, p + "vpnNets", vpnNets); put(sb, p + "unread", unread);
        put(sb, p + "iface", iface); put(sb, p + "ifaceWhy", ifaceWhy);
        put(sb, p + "ifaces", ifaces); put(sb, p + "tuns", tuns);
        for (int i = 0; i < SITES; i++) {
            put(sb, p + "site" + i, sites[i].site);
            put(sb, p + "siteWhy" + i, sites[i].why);
            put(sb, p + "cmp" + i, sites[i].cmp);
        }
    }

    /** null, если записи этого режима нет. Испорченные значения превращаются в «не удалось». */
    static Snapshot read(Mode m, Map<String, String> kv) {
        String p = m.key + ".";
        if (!kv.containsKey(p + "active")) return null;
        Snapshot s = new Snapshot(m);
        s.active = en(Answer.class, kv.get(p + "active"), Answer.UNKNOWN);
        s.activeWhy = en(Why.class, kv.get(p + "activeWhy"), Why.ERROR);
        s.any = en(Answer.class, kv.get(p + "any"), Answer.UNKNOWN);
        s.anyWhy = en(Why.class, kv.get(p + "anyWhy"), Why.ERROR);
        s.nets = num(kv.get(p + "nets"));
        s.vpnNets = num(kv.get(p + "vpnNets"));
        s.unread = num(kv.get(p + "unread"));
        s.iface = en(Answer.class, kv.get(p + "iface"), Answer.UNKNOWN);
        s.ifaceWhy = en(Why.class, kv.get(p + "ifaceWhy"), Why.ERROR);
        s.ifaces = num(kv.get(p + "ifaces"));
        s.tuns = num(kv.get(p + "tuns"));
        for (int i = 0; i < SITES; i++) {
            SiteAnswer a = s.sites[i];
            a.site = en(Site.class, kv.get(p + "site" + i), Site.NOT_CHECKED);
            a.why = en(SiteWhy.class, kv.get(p + "siteWhy" + i), SiteWhy.NONE);
            a.cmp = en(Cmp.class, kv.get(p + "cmp" + i), Cmp.NONE);
            if (a.cmp == Cmp.SAME || a.cmp == Cmp.DIFFERENT || a.cmp == Cmp.BASE) s.cmpOld = true;
        }
        return s;
    }

    private static void put(StringBuilder sb, String k, Object v) { sb.append(k).append('=').append(v).append('\n'); }

    private static <E extends Enum<E>> E en(Class<E> c, String v, E def) {
        if (v == null) return def;
        try { return Enum.valueOf(c, v); } catch (IllegalArgumentException e) { return def; }
    }

    private static int num(String v) {
        if (v == null) return 0;
        try { return Math.max(0, Math.min(999, Integer.parseInt(v))); } catch (NumberFormatException e) { return 0; }
    }
}
