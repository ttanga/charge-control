package dev.ttanga.chargecontrol;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Switch control;
    private EditText startInput, stopInput;
    private TextView headline, detail, status, diagnostic;
    private BatteryGraph chart;
    private boolean updatingSwitch = false, firstSnapshot = true, foreground = false;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!foreground) return;
            refresh();
            handler.postDelayed(this, 10000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(12, 16, 22));
        getWindow().setNavigationBarColor(Color.rgb(12, 16, 22));
        buildUi();
    }
    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        handler.removeCallbacks(tick);
        tick.run();
    }
    @Override protected void onPause() {
        foreground = false;
        handler.removeCallbacks(tick);
        super.onPause();
    }
    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }
    private static final int WHITE = Color.rgb(245,247,250);
    private static final int MUTE = Color.rgb(163,173,185);
    private static final int GREEN = Color.rgb(115,220,160);
    private LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }
    private void pad(View v, int all) { v.setPadding(dp(all), dp(all), dp(all), dp(all)); }
    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(12,16,22));
        LinearLayout outer = column();
        pad(outer, 18);
        scroll.addView(outer);

        TextView title = text("⚡  Charge Control", 25, WHITE);
        title.setTypeface(null, 1);
        outer.addView(title);
        TextView sub = text("Google Pixel native charger · v0.0.1", 12, MUTE);
        outer.addView(sub);

        headline = text("Reading battery…", 42, GREEN);
        headline.setGravity(Gravity.CENTER_HORIZONTAL);
        headline.setPadding(0, dp(24), 0, dp(4));
        outer.addView(headline);
        detail = text("Waiting for root permission", 14, MUTE);
        detail.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.addView(detail);

        LinearLayout controls = column();
        controls.setBackgroundColor(Color.rgb(29,34,41));
        pad(controls, 16);
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(-1, -2);
        controlsParams.topMargin = dp(22);
        outer.addView(controls, controlsParams);

        control = new Switch(this);
        control.setText("Enable charge control");
        control.setTextColor(WHITE);
        control.setTextSize(17);
        controls.addView(control);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(8));
        controls.addView(row);
        TextView startLabel = text("Resume at %", 15, WHITE);
        row.addView(startLabel, new LinearLayout.LayoutParams(0, -2, 1));
        startInput = numberField("50");
        row.addView(startInput, new LinearLayout.LayoutParams(dp(72), dp(50)));

        LinearLayout row2 = new LinearLayout(this);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(row2);
        TextView stopLabel = text("Stop at %", 15, WHITE);
        row2.addView(stopLabel, new LinearLayout.LayoutParams(0, -2, 1));
        stopInput = numberField("60");
        row2.addView(stopInput, new LinearLayout.LayoutParams(dp(72), dp(50)));

        Button apply = new Button(this);
        apply.setText("Apply thresholds");
        controls.addView(apply);

        status = text("No settings applied", 13, MUTE);
        status.setPadding(0, dp(8), 0, 0);
        controls.addView(status);

        TextView graphLabel = text("Battery current (green) · SOC (orange)", 15, WHITE);
        graphLabel.setPadding(0, dp(24), 0, dp(8));
        outer.addView(graphLabel);
        chart = new BatteryGraph(this);
        outer.addView(chart, new LinearLayout.LayoutParams(-1, dp(195)));

        TextView diagLabel = text("Diagnostics", 17, WHITE);
        diagLabel.setPadding(0, dp(22), 0, dp(8));
        outer.addView(diagLabel);
        diagnostic = text("Waiting for measurements…", 14, MUTE);
        diagnostic.setLineSpacing(dp(5), 1f);
        outer.addView(diagnostic);
        Button refresh = new Button(this);
        refresh.setText("Refresh");
        outer.addView(refresh);
        refresh.setOnClickListener(v -> refresh());

        control.setOnCheckedChangeListener((button, checked) -> {
            if (updatingSwitch) return;
            if (checked) apply();
            else disable();
        });
        apply.setOnClickListener(v -> apply());
        setContentView(scroll);
    }
    private EditText numberField(String initial) {
        EditText e = new EditText(this);
        e.setText(initial);
        e.setSingleLine(true);
        e.setTextSize(20);
        e.setTextColor(WHITE);
        e.setGravity(Gravity.CENTER);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        return e;
    }
    private void action(String label, Runnable operation) {
        status.setText(label + "…");
        worker.execute(() -> {
            operation.run();
            ChargeController.Snapshot s = ChargeController.read();
            runOnUiThread(() -> update(s));
        });
    }
    private void apply() {
        final int start, stop;
        try {
            start = Integer.parseInt(startInput.getText().toString().trim());
            stop = Integer.parseInt(stopInput.getText().toString().trim());
        } catch (NumberFormatException e) {
            status.setText("Enter two integer percentages");
            return;
        }
        if (start < 10 || start >= stop || stop > 95) {
            status.setText("Required: 10 ≤ start < stop ≤ 95");
            return;
        }
        action("Applying thresholds", () -> {
            ChargeController.Result r = ChargeController.apply(start, stop);
            runOnUiThread(() -> showResult(r));
        });
    }
    private void disable() {
        action("Restoring stock charging 0–100", () -> {
            ChargeController.Result r = ChargeController.disable();
            runOnUiThread(() -> showResult(r));
        });
    }
    private void showResult(ChargeController.Result r) {
        status.setText((r.ok ? "OK: " : "ERROR: ") + r.message);
        Toast.makeText(this, r.ok ? "Charge Control updated" : "Charge Control failed — see status", Toast.LENGTH_LONG).show();
    }
    private void refresh() {
        if (worker.isShutdown()) return;
        worker.execute(() -> {
            ChargeController.Snapshot s = ChargeController.read();
            runOnUiThread(() -> { if (!isFinishing()) update(s); });
        });
    }
    private void update(ChargeController.Snapshot s) {
        headline.setText(s.soc >= 0 ? s.soc + "%" : "—");
        detail.setText(s.mode());
        boolean enabled = s.hookInstalled;
        updatingSwitch = true;
        control.setChecked(enabled);
        updatingSwitch = false;
        if (firstSnapshot && s.start >= 0 && s.stop >= 0) {
            if (enabled) {
                startInput.setText(Integer.toString(s.start));
                stopInput.setText(Integer.toString(s.stop));
            }
            firstSnapshot = false;
        }
        if (!s.error.isEmpty()) {
            status.setText("ERROR: " + s.error);
        } else if ((enabled && (s.start < 10 || s.stop > 95 || s.start >= s.stop)) ||
                (!enabled && (s.start != 0 || s.stop != 100))) {
            status.setText("WARNING: thresholds differ from expected control state");
        } else {
            status.setText("Device thresholds " + s.start + "–" + s.stop +
                    "% · boot restore " + (enabled ? "installed" : "off"));
        }
        String voltage = s.voltageUv == Long.MIN_VALUE ? "—" :
                String.format(Locale.US, "%.3f V", s.voltageUv / 1000000.0);
        String temperature = s.temp == Integer.MIN_VALUE ? "—" :
                String.format(Locale.US, "%.1f °C", s.temp / 10.0);
        diagnostic.setText("Driver SOC: " + s.soc + "%\n" +
                "Android SOC: " + s.androidSoc + "%\n" +
                "Battery current: " + ChargeController.fmtCurrent(s.currentUa) + "\n" +
                "Voltage: " + voltage + "\n" +
                "Temperature: " + temperature + "\n" +
                "USB current limit: " + (s.usbMax < 0 ? "—" : s.usbMax / 1000 + " mA") + "\n" +
                "Charge disabled: " + s.chargeDisable + "\n" +
                "Battery status: " + s.status + "\n" +
                "Native limits: " + s.start + "–" + s.stop + "%");
        if (s.currentUa != Long.MIN_VALUE && s.soc >= 0) chart.add(s.currentUa / 1000f, s.soc);
    }
}
