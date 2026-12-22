package lab.netsee;

/** Режим, который человек отмечает сам. Приложение настройки телефона не меняет. */
enum Mode {
    NONE("none", R.string.mode_none),
    VPN("vpn", R.string.mode_vpn),
    EXCLUDED("excluded", R.string.mode_excluded);

    final String key;
    final int label;

    Mode(String key, int label) {
        this.key = key;
        this.label = label;
    }

    static Mode of(String key) {
        for (Mode m : values()) if (m.key.equals(key)) return m;
        return null;
    }
}
