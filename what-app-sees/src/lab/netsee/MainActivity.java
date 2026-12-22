package lab.netsee;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Один экран, несколько состояний: главный, выбор режима, замер, итог, согласие на запрос к сайту,
 * сравнение, предпросмотр сводки, справка. Параметры запуска (Intent) не читаются: любой запуск открывает
 * главный экран, а замер и запрос к сайту начинаются только по нажатию.
 */
public class MainActivity extends Activity implements Session.Listener {
    enum Screen { HOME, CHOOSE, RUNNING, RESULT, CONSENT, COMPARE, PREVIEW, ABOUT }

    private static final int[] MODE_IDS = {101, 102, 103};

    private Screen screen = Screen.HOME;
    private Mode mode;
    private boolean details;
    private boolean withAndroid = true;
    private int waitAttempt;
    private Screen afterCancel = Screen.HOME;
    private boolean focusTitle;
    private String notice;

    private Store store;
    private ScrollView scroll;
    private LinearLayout content;
    private TextView titleView;

    // ---- жизненный цикл ----

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = Store.get(this);
        if (state != null) {
            screen = Screen.valueOf(state.getString("screen", Screen.HOME.name()));
            mode = Mode.of(state.getString("mode", ""));
            details = state.getBoolean("details");
            withAndroid = state.getBoolean("withAndroid", true);
            waitAttempt = state.getInt("wait");
            afterCancel = Screen.valueOf(state.getString("afterCancel", Screen.HOME.name()));
        }
        edgeToEdge();
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(true); // содержимое не уходит под строку состояния и панель навигации
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(16), dp(20), dp(24));
        scroll.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setOnApplyWindowInsetsListener((v, ins) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                l = i.left; t = i.top; r = i.right; b = i.bottom;
            } else {
                l = ins.getSystemWindowInsetLeft(); t = ins.getSystemWindowInsetTop();
                r = ins.getSystemWindowInsetRight(); b = ins.getSystemWindowInsetBottom();
            }
            v.setPadding(l, t, r, b);
            return ins;
        });
        setContentView(scroll);
    }

    @SuppressWarnings("deprecation")
    private void edgeToEdge() {
        // На Android 15 и новее при targetSdk 35 окно и так рисуется под системными панелями.
        // Ниже включаем то же поведение сами, чтобы отступы считались одинаково.
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(getWindow().getDecorView().getSystemUiVisibility()
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        Session.listener = this;
        render();
    }

    @Override
    protected void onStop() {
        if (Session.listener == this) Session.listener = null;
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("screen", screen.name());
        if (mode != null) out.putString("mode", mode.key);
        out.putBoolean("details", details);
        out.putBoolean("withAndroid", withAndroid);
        out.putInt("wait", waitAttempt);
        out.putString("afterCancel", afterCancel.name());
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        switch (screen) {
            case HOME: super.onBackPressed(); return;
            case RUNNING: Session.cancel(); return;
            case CONSENT: go(Screen.RESULT); return;
            case PREVIEW: go(Screen.COMPARE); return;
            default: go(Screen.HOME);
        }
    }

    @Override
    public void onSessionChanged() {
        render();
    }

    // ---- переходы ----

    private void go(Screen s) {
        screen = s;
        scroll.scrollTo(0, 0);
        render();
    }

    private void startLocal(Mode m) {
        mode = m;
        details = false;
        afterCancel = store.get(m) != null ? Screen.RESULT : Screen.CHOOSE;
        waitAttempt = Session.startLocal(this, m);
        go(Screen.RUNNING);
    }

    private void startSite() {
        afterCancel = Screen.RESULT;
        waitAttempt = Session.startSite(this, mode);
        go(Screen.RUNNING);
    }

    private void render() {
        if (screen == Screen.RUNNING && Session.running == null) {
            // Замер закончился, пока экран пересоздавался, или его отменили, или процесс перезапускался.
            if (waitAttempt != 0 && Session.completed == waitAttempt) {
                screen = Screen.RESULT;
                focusTitle = true;
            } else {
                // Процесс перезапускался: счётчик попыток начался заново. Отмену человеком не объявляем.
                if (Session.attempt < waitAttempt) notice = getString(R.string.interrupted);
                screen = afterCancel;
            }
            waitAttempt = 0;
        }
        if ((screen == Screen.RESULT || screen == Screen.CONSENT) && (mode == null || store.get(mode) == null)) {
            screen = Screen.HOME;
        }
        content.removeAllViews();
        titleView = null;
        switch (screen) {
            case CHOOSE: renderChoose(); break;
            case RUNNING: renderRunning(); break;
            case RESULT: renderResult(); break;
            case CONSENT: renderConsent(); break;
            case COMPARE: renderCompare(); break;
            case PREVIEW: renderPreview(); break;
            case ABOUT: renderAbout(); break;
            default: renderHome();
        }
        if (titleView != null) {
            scroll.setAccessibilityPaneTitle(titleView.getText());
            if (focusTitle) {
                focusTitle = false;
                TextView t = titleView;
                t.post(() -> t.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
            }
        }
    }

    // ---- экраны ----

    private void renderHome() {
        title(getString(R.string.app_name));
        body(getString(R.string.home_lead), 18, R.color.text);
        body(getString(R.string.home_local), 16, R.color.text2);
        showNotice();


        if (!store.isEmpty()) {
            heading(getString(R.string.home_saved));
            for (Mode m : Mode.values()) content.addView(modeRow(m));
        }
        boolean allDone = store.count() == Mode.values().length;
        int checkLabel = store.isEmpty() ? R.string.btn_start : allDone ? R.string.btn_recheck : R.string.btn_check;
        View check = button(getString(checkLabel), !allDone, v -> {
            mode = allDone ? null : firstMissing();
            go(Screen.CHOOSE);
        });
        if (allDone) content.addView(button(getString(R.string.btn_compare), true, v -> go(Screen.COMPARE)));
        content.addView(check);
        if (!store.isEmpty()) {
            if (!allDone) content.addView(button(getString(R.string.btn_compare), false, v -> go(Screen.COMPARE)));
            content.addView(button(getString(R.string.btn_delete), false, v -> confirmDelete()));
        }
        content.addView(button(getString(R.string.btn_about), false, v -> go(Screen.ABOUT)));
    }

    private View modeRow(Mode m) {
        Snapshot s = store.get(m);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        row.setBackground(rounded(R.color.card, 0, true));
        TextView name = text(getString(m.label), 16, R.color.text, true);
        String st = s == null ? getString(R.string.home_no_check) : getString(R.string.home_has_check, verdictShort(s));
        TextView state = text(st, 14, R.color.text2, false);
        row.addView(name);
        row.addView(state);
        row.setContentDescription(getString(m.label) + ". " + st);
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        state.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.setOnClickListener(v -> {
            mode = m;
            if (s == null) go(Screen.CHOOSE);
            else { details = false; go(Screen.RESULT); }
        });
        row.setClickable(true);
        row.setFocusable(true);
        LinearLayout.LayoutParams lp = full();
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        return row;
    }

    private void renderChoose() {
        title(getString(R.string.choose_title));
        RadioGroup g = new RadioGroup(this);
        g.setOrientation(RadioGroup.VERTICAL);
        Mode[] modes = Mode.values();
        for (int i = 0; i < modes.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(MODE_IDS[i]);
            rb.setText(modes[i].label);
            rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            rb.setTextColor(color(R.color.text));
            rb.setMinHeight(dp(48));
            rb.setPadding(dp(8), dp(8), 0, dp(8));
            g.addView(rb, full());
        }
        if (mode == null) mode = firstMissing();
        g.check(MODE_IDS[mode.ordinal()]);
        content.addView(g, full());
        TextView replace = text("", 16, R.color.on_unknown, false);
        Runnable upd = () -> {
            boolean has = store.get(mode) != null;
            replace.setText(has ? getString(R.string.choose_replace, getString(mode.label)) : "");
            replace.setVisibility(has ? View.VISIBLE : View.GONE);
        };
        g.setOnCheckedChangeListener((grp, id) -> {
            for (int i = 0; i < MODE_IDS.length; i++) if (MODE_IDS[i] == id) mode = modes[i];
            upd.run();
        });
        upd.run();
        body(getString(R.string.choose_note), 16, R.color.text2);
        body(getString(R.string.choose_excluded_note), 16, R.color.text2);
        content.addView(replace);
        content.addView(button(getString(R.string.btn_measure), true, v -> startLocal(mode)));
        content.addView(button(getString(R.string.btn_back), false, v -> go(Screen.HOME)));
    }

    private void renderRunning() {
        String m = getString(Session.runningMode != null ? Session.runningMode.label : mode.label);
        title(getString(R.string.running_title, m));
        ProgressBar pb = new ProgressBar(this);
        pb.setIndeterminate(true);
        pb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
        lp.topMargin = dp(24);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        content.addView(pb, lp);
        TextView t = body(getString(Session.running == Session.Kind.SITE ? R.string.running_site : R.string.running_local),
                16, R.color.text);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(button(getString(R.string.btn_cancel), false, v -> Session.cancel()));
    }

    private void renderResult() {
        Snapshot s = store.get(mode);
        title(getString(R.string.result_title, getString(mode.label)));
        showNotice();
        int verdict;
        switch (s.verdict()) {
            case YES: verdict = R.string.verdict_yes; break;
            case NO: verdict = R.string.verdict_no; break;
            default: verdict = R.string.verdict_unknown;
        }
        TextView v = text(getString(verdict), 20, R.color.text, true);
        v.setPadding(0, dp(8), 0, 0);
        content.addView(v);
        body(getString(R.string.verdict_scope), 14, R.color.text2);

        if (s.mismatch()) {
            int msg = mode == Mode.EXCLUDED ? R.string.mismatch_excluded
                    : mode == Mode.NONE ? R.string.mismatch_none : R.string.mismatch_vpn;
            LinearLayout w = card(R.color.card_unknown);
            w.addView(text(getString(msg), 16, R.color.on_unknown, false));
            w.addView(button(getString(R.string.btn_repeat), false, x -> startLocal(mode)));
            w.addView(button(getString(R.string.btn_relabel), false, x -> relabel()));
            content.addView(w);
        }

        answerCard(getString(R.string.q_active), s.active,
                Text.why(this, s.activeWhy, R.string.why_active_yes, R.string.why_active_no, s.active));
        answerCard(getString(R.string.q_any), s.any,
                Text.why(this, s.anyWhy, R.string.why_any_yes, R.string.why_any_no, s.any));
        answerCard(getString(R.string.q_iface), s.iface,
                Text.why(this, s.ifaceWhy, R.string.why_iface_yes, R.string.why_iface_no, s.iface));
        Snapshot.Sites total = s.sitesTotal();
        int tone = total == Snapshot.Sites.FAILED ? 2 : 0;
        content.addView(answerView(getString(R.string.q_site), Text.siteAnswer(this, s), Text.siteLong(this, s), tone));

        content.addView(button(getString(total == Snapshot.Sites.NOT_CHECKED ? R.string.btn_site : R.string.btn_site_again),
                false, x -> go(Screen.CONSENT)));
        // Пока есть незамеренный режим, главное действие: следующий режим. Когда замерены все, главное: сравнение.
        boolean allDone = store.count() == Mode.values().length;
        Mode next = firstMissing();
        View nextBtn = button(getString(R.string.btn_next), !allDone, x -> {
            mode = allDone ? null : next;
            go(Screen.CHOOSE);
        });
        View cmpBtn = store.count() > 1 ? button(getString(R.string.btn_compare), allDone, x -> go(Screen.COMPARE)) : null;
        if (allDone && cmpBtn != null) { content.addView(cmpBtn); content.addView(nextBtn); }
        else { content.addView(nextBtn); if (cmpBtn != null) content.addView(cmpBtn); }
        content.addView(button(getString(R.string.btn_repeat), false, x -> startLocal(mode)));
        content.addView(button(getString(details ? R.string.btn_details_hide : R.string.btn_details_show), false, x -> {
            details = !details;
            render();
        }));
        if (details) {
            LinearLayout d = card(R.color.card);
            d.addView(text(getString(R.string.details_active), 14, R.color.text, false));
            d.addView(gap(text(getString(R.string.details_any, s.nets, s.vpnNets, s.unread), 14, R.color.text, false)));
            d.addView(gap(text(getString(R.string.details_iface, s.ifaces, s.tuns), 14, R.color.text, false)));
            d.addView(gap(text(getString(R.string.details_site, SiteCheck.HOSTS[0], SiteCheck.HOSTS[1]), 14, R.color.text, false)));
            d.addView(gap(text(getString(R.string.details_storage), 14, R.color.text, false)));
            content.addView(d);
        }
        content.addView(button(getString(R.string.btn_home), false, x -> go(Screen.HOME)));
    }

    private void renderConsent() {
        title(getString(R.string.consent_title));
        body(getString(R.string.consent_body1, SiteCheck.HOSTS[0], SiteCheck.HOSTS[1]), 18, R.color.text);
        body(getString(R.string.consent_why2), 16, R.color.text);
        body(getString(R.string.consent_body2), 16, R.color.text);
        body(getString(R.string.consent_body3), 16, R.color.text2);
        content.addView(button(getString(R.string.btn_send), true, v -> startSite()));
        content.addView(button(getString(R.string.btn_skip), false, v -> go(Screen.RESULT)));
    }

    private void renderCompare() {
        title(getString(R.string.compare_title));
        if (store.count() < 2) {
            body(getString(R.string.compare_one), 16, R.color.text);
            Mode next = firstMissing();
            content.addView(button(getString(R.string.btn_next), true, v -> {
                mode = next;
                go(Screen.CHOOSE);
            }));
        } else {
            List<String> changed = new ArrayList<>(), same = new ArrayList<>();
            compareCard(R.string.q_active, R.string.q_active_short, 0, changed, same);
            compareCard(R.string.q_any, R.string.q_any_short, 1, changed, same);
            compareCard(R.string.q_iface, R.string.q_iface_short, 2, changed, same);
            compareCard(R.string.q_site, 0, 3, changed, same);
            if (!changed.isEmpty()) body(getString(R.string.compare_changed, String.join(", ", changed)), 16, R.color.text);
            if (!same.isEmpty()) body(getString(R.string.compare_same, String.join(", ", same)), 16, R.color.text);
            for (Mode m : Mode.values()) {
                if (store.get(m) == null || store.get(m).sitesTotal() != Snapshot.Sites.SPLIT) continue;
                body(getString(R.string.site_split), 16, R.color.text);
                break;
            }
            body(getString(R.string.site_note), 14, R.color.text2);
            content.addView(button(getString(R.string.btn_share), true, v -> go(Screen.PREVIEW)));
            if (store.count() < Mode.values().length) {
                Mode next = firstMissing();
                content.addView(button(getString(R.string.btn_next), false, v -> {
                    mode = next;
                    go(Screen.CHOOSE);
                }));
            }
        }
        content.addView(button(getString(R.string.btn_home), false, v -> go(Screen.HOME)));
    }

    private void compareCard(int q, int shortQ, int which, List<String> changed, List<String> same) {
        LinearLayout c = card(R.color.card);
        TextView qt = text(getString(q), 16, R.color.text, true);
        c.addView(qt);
        StringBuilder desc = new StringBuilder(getString(q));
        List<Snapshot.Answer> known = new ArrayList<>();
        for (Mode m : Mode.values()) {
            Snapshot s = store.get(m);
            String val;
            if (s == null) val = getString(R.string.compare_missing);
            else if (which == 3) val = Text.siteAnswer(this, s);
            else {
                Snapshot.Answer a = which == 0 ? s.active : which == 1 ? s.any : s.iface;
                val = Text.answer(this, a);
                if (a != Snapshot.Answer.UNKNOWN) known.add(a);
            }
            String line = getString(R.string.summary_line, getString(m.label), val);
            c.addView(gap(text(line, 16, R.color.text, false)));
            desc.append(desc.length() == getString(q).length() ? " " : ". ").append(line);
        }
        c.setFocusable(true);
        c.setContentDescription(desc);
        for (int i = 0; i < c.getChildCount(); i++) c.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        content.addView(c);
        if (shortQ != 0 && known.size() >= 2) {
            boolean diff = false;
            for (Snapshot.Answer a : known) if (a != known.get(0)) diff = true;
            (diff ? changed : same).add(getString(shortQ));
        }
    }

    private void renderPreview() {
        title(getString(R.string.preview_title));
        body(getString(R.string.preview_note), 16, R.color.text2);
        CheckBox cb = new CheckBox(this);
        cb.setText(R.string.preview_android);
        cb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        cb.setTextColor(color(R.color.text));
        cb.setMinHeight(dp(48));
        cb.setChecked(withAndroid);
        content.addView(cb, full());
        String summary = Summary.build(this, store, withAndroid);
        LinearLayout box = card(R.color.card);
        TextView t = text(summary, 16, R.color.text, false);
        t.setTextIsSelectable(true);
        box.addView(t);
        content.addView(box);
        cb.setOnCheckedChangeListener((b, on) -> {
            withAndroid = on;
            render();
        });
        // Получателю уходит та же строка, что показана выше.
        content.addView(button(getString(R.string.btn_choose_recipient), true, v -> share(summary)));
        content.addView(button(getString(R.string.btn_cancel), false, v -> go(Screen.COMPARE)));
    }

    private void renderAbout() {
        title(getString(R.string.about_title));
        int[] ps = {R.string.about_1, R.string.about_2, R.string.about_3, R.string.about_4, R.string.about_5,
                R.string.about_6, R.string.about_7, R.string.about_8};
        for (int p : ps) body(getString(p), 16, R.color.text);
        body(getString(R.string.about_version, Summary.appVersion(this), Ids.REPO), 16, R.color.text).setTextIsSelectable(true);
        content.addView(button(getString(R.string.btn_back), false, v -> go(Screen.HOME)));
    }

    // ---- действия ----

    private void share(String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(i, getString(R.string.share_chooser)));
    }

    private void confirmDelete() {
        List<String> names = new ArrayList<>();
        for (Mode m : Mode.values()) if (store.get(m) != null) names.add(getString(R.string.quoted, getString(m.label)));
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_title)
                .setMessage(getString(R.string.delete_body, String.join(", ", names)))
                .setPositiveButton(R.string.btn_delete_confirm, (d, w) -> {
                    Session.cancel();
                    store.deleteAll();
                    Toast.makeText(this, R.string.deleted, Toast.LENGTH_SHORT).show();
                    go(Screen.HOME);
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private void relabel() {
        Mode[] modes = Mode.values();
        String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) labels[i] = getString(modes[i].label);
        new AlertDialog.Builder(this)
                .setTitle(R.string.relabel_title)
                .setSingleChoiceItems(labels, mode.ordinal(), (d, which) -> {
                    d.dismiss();
                    Mode to = modes[which];
                    if (to == mode) return;
                    Runnable doMove = () -> {
                        store.move(mode, to);
                        mode = to;
                        render();
                    };
                    if (store.get(to) == null) doMove.run();
                    else new AlertDialog.Builder(this)
                            .setMessage(getString(R.string.relabel_replace, getString(to.label)))
                            .setPositiveButton(R.string.btn_replace, (d2, w2) -> doMove.run())
                            .setNegativeButton(R.string.btn_cancel, null)
                            .show();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private Mode firstMissing() {
        for (Mode m : Mode.values()) if (store.get(m) == null) return m;
        return mode != null ? mode : Mode.NONE;
    }

    private String verdictShort(Snapshot s) {
        switch (s.verdict()) {
            case YES: return getString(R.string.verdict_short_yes);
            case NO: return getString(R.string.verdict_short_no);
            default: return getString(R.string.verdict_short_unknown);
        }
    }

    private void showNotice() {
        if (notice == null) return;
        TextView t = body(notice, 16, R.color.on_unknown);
        t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        notice = null;
    }

    // ---- построение вида ----

    private void title(String s) {
        TextView t = text(s, 26, R.color.text, true);
        t.setAccessibilityHeading(true);
        t.setPadding(0, dp(8), 0, dp(4));
        content.addView(t);
        titleView = t;
    }

    private void heading(String s) {
        TextView t = text(s, 18, R.color.text, true);
        t.setAccessibilityHeading(true);
        t.setPadding(0, dp(20), 0, 0);
        content.addView(t);
    }

    private TextView body(String s, int sp, int colorRes) {
        TextView t = text(s, sp, colorRes, false);
        t.setPadding(0, dp(10), 0, 0);
        content.addView(t);
        return t;
    }

    private TextView text(String s, int sp, int colorRes, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color(colorRes));
        t.setLineSpacing(0, 1.15f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private <T extends View> T gap(T v) {
        v.setPadding(v.getPaddingLeft(), dp(8), v.getPaddingRight(), v.getPaddingBottom());
        return v;
    }

    private void answerCard(String q, Snapshot.Answer a, String why) {
        int tone = a == Snapshot.Answer.YES ? 1 : a == Snapshot.Answer.UNKNOWN ? 2 : 0;
        content.addView(answerView(q, Text.answer(this, a), why, tone));
    }

    /** Карточка «вопрос, ответ, причина». tone: 0 нейтральный, 1 синий (признак есть), 2 янтарный (не удалось). */
    private View answerView(String q, String a, String why, int tone) {
        int bg = tone == 1 ? R.color.card_yes : tone == 2 ? R.color.card_unknown : R.color.card;
        int fg = tone == 1 ? R.color.on_yes : tone == 2 ? R.color.on_unknown : R.color.text;
        LinearLayout c = card(bg);
        TextView qt = text(q, 16, fg, false);
        TextView at = text(a, 22, fg, true);
        at.setPadding(0, dp(4), 0, dp(2));
        TextView wt = text(why, 14, fg, false);
        c.addView(qt);
        c.addView(at);
        c.addView(wt);
        for (int i = 0; i < c.getChildCount(); i++) c.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        c.setFocusable(true);
        c.setContentDescription(q + " " + a + ". " + why);
        return c;
    }

    private LinearLayout card(int bgRes) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(rounded(bgRes, 0, false));
        LinearLayout.LayoutParams lp = full();
        lp.topMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private Button button(String s, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setTextColor(color(primary ? R.color.on_accent : R.color.accent));
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(20), dp(12), dp(20), dp(12));
        b.setStateListAnimator(null);
        b.setBackground(primary ? rounded(R.color.accent, 0, true) : rounded(R.color.bg, R.color.outline, true));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = full();
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private android.graphics.drawable.Drawable rounded(int fillRes, int strokeRes, boolean ripple) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(14));
        g.setColor(color(fillRes));
        if (strokeRes != 0) g.setStroke(dp(1), color(strokeRes));
        if (!ripple) return g;
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(14));
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(color(R.color.ripple)), g, mask);
    }

    private LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int color(int res) { return getColor(res); }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
