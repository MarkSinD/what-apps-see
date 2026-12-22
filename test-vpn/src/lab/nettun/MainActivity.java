package lab.nettun;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.VpnService;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Четыре кнопки: включить для всех, включить с исключённым приложением, выключить, исключённый маршрут.
 * Команды только от собственных кнопок: параметры Intent не читаются.
 */
public class MainActivity extends Activity {
    private static final int ASK = 1;
    private static final String KEY_PENDING = "pending";
    private TunService.Mode pending;
    private TextView status;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null && state.getString(KEY_PENDING) != null) {
            pending = TunService.Mode.valueOf(state.getString(KEY_PENDING));
        }
        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * d);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        TextView title = text(root, 24);
        title.setText(R.string.app_name);
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(0, 0, 0, pad);
        TextView hint = text(root, 16);
        hint.setText(R.string.hint);
        status = text(root, 18);
        status.setTypeface(null, Typeface.BOLD);
        status.setPadding(0, pad, 0, pad);
        button(root, R.string.btn_full, v -> go(TunService.Mode.FULL));
        button(root, R.string.btn_exclude, v -> go(TunService.Mode.EXCLUDE));
        button(root, R.string.btn_off, v -> send(null));
        Button leak = button(root, R.string.btn_leak, v -> go(TunService.Mode.LEAK));
        if (!TunService.supported(TunService.Mode.LEAK)) {
            leak.setEnabled(false);
            leak.setText(R.string.btn_leak_old);
        }
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true); // отступы под строку состояния и панель навигации
        sv.addView(root);
        setContentView(sv);
    }

    @Override
    protected void onStart() {
        super.onStart();
        TunService.listener = s -> status.setText(s);
        status.setText(TunService.state());
    }

    @Override
    protected void onStop() {
        TunService.listener = null;
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (pending != null) out.putString(KEY_PENDING, pending.name());
    }

    private TextView text(LinearLayout root, int sp) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(0xFF1B1B1F);
        root.addView(t);
        return t;
    }

    private Button button(LinearLayout root, int text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinHeight((int) (48 * getResources().getDisplayMetrics().density));
        b.setOnClickListener(click);
        root.addView(b);
        return b;
    }

    private void go(TunService.Mode mode) {
        Intent ask = VpnService.prepare(this);
        if (ask != null) {
            pending = mode;
            status.setText(R.string.st_wait);
            startActivityForResult(ask, ASK);
            return;
        }
        send(mode);
    }

    private void send(TunService.Mode mode) {
        Intent i = new Intent(this, TunService.class);
        if (mode != null) i.putExtra(TunService.EXTRA_MODE, mode.name());
        status.setText(R.string.st_working);
        startService(i);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req != ASK) return;
        TunService.Mode m = pending;
        pending = null;
        if (res == RESULT_OK && m != null) send(m);
        else status.setText(R.string.st_no_consent);
    }
}
