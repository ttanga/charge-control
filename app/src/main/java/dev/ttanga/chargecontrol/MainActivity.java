package dev.ttanga.chargecontrol;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;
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
    private SeekBar startInput, stopInput;
    private TextView startValue, stopValue, usb, activeLimits;
    private boolean busy, ready, dragging, reading;
    private int confirmedStart = -1, confirmedStop = -1;
    private final Runnable commitSliders = () -> { if (ready && !busy && control.isChecked()) apply(); };
    private ChargeRing ring;
    private TextView detail, status, diagnostic;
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
        handler.removeCallbacks(commitSliders);
        worker.execute(ChargeController::close);
        super.onPause();
    }
    @Override protected void onDestroy() {
        worker.shutdown();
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

        ring = new ChargeRing();
        outer.addView(ring, new LinearLayout.LayoutParams(-1, -2));
        usb = text("USB —", 16, WHITE);
        usb.setGravity(Gravity.CENTER);
        outer.addView(usb);
        detail = text("Waiting for root permission", 14, MUTE);
        detail.setGravity(Gravity.CENTER);
        outer.addView(detail);
        activeLimits = text("Active thresholds —", 14, MUTE);
        activeLimits.setGravity(Gravity.CENTER);
        activeLimits.setPadding(0, dp(8), 0, 0);
        outer.addView(activeLimits);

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

        startValue = text("50%", 18, GREEN);
        stopValue = text("60%", 18, GREEN);
        startInput = threshold(controls, "Resume at", startValue, 10, 94, getPreferences(MODE_PRIVATE).getInt("resume", 50));
        stopInput = threshold(controls, "Stop at", stopValue, 11, 95, getPreferences(MODE_PRIVATE).getInt("stop", 60));
        startValue.setText(startInput.getProgress() + "%");
        stopValue.setText(stopInput.getProgress() + "%");
        startInput.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (value < 10 || value > 94) { bar.setProgress(Math.max(10, Math.min(94, value))); return; }
                startValue.setText(value + "%");
                if (value >= stopInput.getProgress()) stopInput.setProgress(value + 1);
                if (user && !dragging) scheduleCommit();
            }
            public void onStartTrackingTouch(SeekBar bar) { dragging = true; handler.removeCallbacks(commitSliders); }
            public void onStopTrackingTouch(SeekBar bar) { dragging = false; handler.removeCallbacks(commitSliders); commitSliders.run(); }
        });
        stopInput.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (value < 11 || value > 95) { bar.setProgress(Math.max(11, Math.min(95, value))); return; }
                stopValue.setText(value + "%");
                if (value <= startInput.getProgress()) startInput.setProgress(value - 1);
                if (user && !dragging) scheduleCommit();
            }
            public void onStartTrackingTouch(SeekBar bar) { dragging = true; handler.removeCallbacks(commitSliders); }
            public void onStopTrackingTouch(SeekBar bar) { dragging = false; handler.removeCallbacks(commitSliders); commitSliders.run(); }
        });

        status = text("No settings applied", 13, MUTE);
        status.setPadding(0, dp(8), 0, 0);
        controls.addView(status);

        LinearLayout legend = new LinearLayout(this);
        legend.setPadding(0, dp(24), 0, dp(8));
        legend.addView(text("Battery current", 15, GREEN));
        TextView socLabel = text("SOC", 15, Color.rgb(245,172,80));
        socLabel.setPadding(dp(20), 0, 0, 0);
        legend.addView(socLabel);
        outer.addView(legend);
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
            if (updatingSwitch || !ready || busy) return;
            if (checked) apply();
            else disable();
        });
        syncControls();
        setContentView(scroll);
    }
    private SeekBar threshold(LinearLayout parent, String name, TextView value, int min, int max, int initial) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, 0);
        row.addView(text(name, 15, WHITE), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(value);
        parent.addView(row);
        SeekBar bar = new ThresholdBar(name.equals("Resume at"));
        bar.setMin(0);
        bar.setMax(100);
        bar.setProgress(initial);
        bar.setContentDescription(name);
        bar.setProgressTintList(ColorStateList.valueOf(GREEN));
        bar.setThumbTintList(ColorStateList.valueOf(GREEN));
        parent.addView(bar, new LinearLayout.LayoutParams(-1, dp(44)));
        return bar;
    }

    private final class ThresholdBar extends SeekBar {
        private final boolean resume;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ThresholdBar(boolean resume) { super(MainActivity.this); this.resume = resume; }
        @Override protected synchronized void onDraw(Canvas canvas) {
            if (!ready || control.isChecked()) { super.onDraw(canvas); return; }
            float left = getPaddingLeft() + dp(8);
            float right = getWidth() - getPaddingRight() - dp(8);
            float y = getHeight() / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(65,73,81));
            canvas.drawRoundRect(left,y-dp(2),right,y+dp(2),dp(2),dp(2),paint);
            int saved = getProgress();
            int actual = resume ? confirmedStart : confirmedStop;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(Color.argb(115,115,220,160));
            canvas.drawCircle(left+(right-left)*saved/100f,y,dp(7),paint);
            if (actual >= 0 && actual <= 100) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(MUTE);
                canvas.drawCircle(left+(right-left)*actual/100f,y,dp(8),paint);
            }
        }
    }
    private void scheduleCommit() {
        handler.removeCallbacks(commitSliders);
        handler.postDelayed(commitSliders, 350);
    }
    private void syncControls() {
        boolean enabled = ready && control.isChecked();
        control.setEnabled(ready && !busy);
        for (SeekBar bar : new SeekBar[]{startInput, stopInput}) {
            bar.setEnabled(enabled && !busy);
            bar.setProgressTintList(ColorStateList.valueOf(enabled ? GREEN : MUTE));
            bar.setThumbTintList(ColorStateList.valueOf(enabled ? GREEN : MUTE));
            bar.invalidate();
        }
        startValue.setText(enabled ? startInput.getProgress() + "%" : 
                (ready && confirmedStart >= 0 ? confirmedStart + "%" : "—") + "  ·  Saved " + startInput.getProgress() + "%");
        stopValue.setText(enabled ? stopInput.getProgress() + "%" :
                (ready && confirmedStop >= 0 ? confirmedStop + "%" : "—") + "  ·  Saved " + stopInput.getProgress() + "%");
        startInput.setContentDescription("Resume at " + startValue.getText());
        stopInput.setContentDescription("Stop at " + stopValue.getText());
        startValue.setTextColor(enabled ? GREEN : MUTE);
        stopValue.setTextColor(enabled ? GREEN : MUTE);
    }
    private void saveLimits(int start, int stop) {
        getPreferences(MODE_PRIVATE).edit().putInt("resume", start).putInt("stop", stop).apply();
    }
    private final class ChargeRing extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int soc = -1, low = -1, high = -1;
        private boolean enabled;
        ChargeRing() { super(MainActivity.this); }
        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            setMeasuredDimension(width, Math.min(width, dp(360)));
        }
        void setState(int value, int start, int stop, boolean active) {
            soc = value; low = start; high = stop; enabled = active;
            setContentDescription("Battery " + value + "%, active thresholds " + start + " to " + stop + "%");
            invalidate();
        }
        private void marker(Canvas canvas, float x, float y, float radius, int value, String label, float labelRadius) {
            double angle = Math.toRadians(-225 + 270f * value / 100f);
            float dx = (float)Math.cos(angle), dy = (float)Math.sin(angle);
            paint.setColor(enabled ? GREEN : MUTE);
            paint.setStrokeWidth(dp(3));
            canvas.drawLine(x+dx*(radius-dp(13)), y+dy*(radius-dp(13)),
                    x+dx*(radius+dp(10)), y+dy*(radius+dp(10)), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(dp(12));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(label, x+dx*labelRadius, y+dy*labelRadius+dp(4), paint);
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float x = getWidth()/2f, y = getHeight()/2f;
            float radius = Math.min(x,y) - dp(45);
            if (radius <= 0) return;
            RectF bounds = new RectF(x-radius,y-radius,x+radius,y+radius);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(12));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Color.rgb(43,52,60));
            canvas.drawArc(bounds,-225,270,false,paint);
            paint.setColor(GREEN);
            if (soc > 0) canvas.drawArc(bounds,-225,270f*Math.min(100,soc)/100f,false,paint);
            if (low >= 0 && high <= 100 && high > low) {
                float inner = radius-dp(19);
                RectF range = new RectF(x-inner,y-inner,x+inner,y+inner);
                paint.setStrokeWidth(dp(4));
                paint.setColor(enabled ? GREEN : MUTE);
                canvas.drawArc(range,-225+270f*low/100f,270f*(high-low)/100f,false,paint);
                marker(canvas,x,y,radius,low,""+low+"%",radius+dp(24));
                marker(canvas,x,y,radius,high,""+high+"%",radius+dp(40));
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            paint.setTextSize(dp(56));
            paint.setColor(WHITE);
            canvas.drawText(soc < 0 ? "—" : soc + "%",x,y+dp(10),paint);
            paint.setTextSize(dp(13));
            paint.setColor(MUTE);
            canvas.drawText("BATTERY",x,y+dp(34),paint);
            paint.setTextSize(dp(12));
            paint.setColor(enabled ? GREEN : MUTE);
            canvas.drawText(low < 0 ? "Limits unknown" : "Resume " + low + "%  ·  Stop " + high + "%",x,y+dp(58),paint);
        }
    }
    private void action(String label, Runnable operation) {
        if (busy) return;
        busy = true;
        syncControls();
        status.setText(label + "…");
        worker.execute(() -> {
            operation.run();
            ChargeController.Snapshot s = ChargeController.read();
            runOnUiThread(() -> {
                busy = false;
                if (!isFinishing()) update(s);
            });
        });
    }
    private void apply() {
        final int start = startInput.getProgress(), stop = stopInput.getProgress();
        if (start < 10 || start >= stop || stop > 95) {
            status.setText("Required: 10 ≤ start < stop ≤ 95");
            return;
        }
        action("Applying thresholds", () -> {
            ChargeController.Result r = ChargeController.apply(start, stop);
            runOnUiThread(() -> { if (r.ok) saveLimits(start, stop); showResult(r); });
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
        if (worker.isShutdown() || busy || reading) return;
        reading = true;
        worker.execute(() -> {
            ChargeController.Snapshot s = ChargeController.read();
            runOnUiThread(() -> { reading = false; if (!isFinishing() && !busy) update(s); });
        });
    }
    private void update(ChargeController.Snapshot s) {
        ring.setState(s.soc, s.error.isEmpty() ? s.start : -1, s.error.isEmpty() ? s.stop : -1, s.error.isEmpty() && s.hookInstalled);
        activeLimits.setText(s.error.isEmpty() ? "Active thresholds " + s.start + "–" + s.stop + "%" : "Active thresholds unknown");
        activeLimits.setTextColor(s.error.isEmpty() && s.hookInstalled ? GREEN : MUTE);
        usb.setText(s.usbPresent == 1 ? "USB connected" : s.usbPresent == 0 ? "USB disconnected" : "USB unknown");
        usb.setTextColor(s.usbPresent == 1 ? GREEN : MUTE);
        detail.setText(s.mode());
        if (!s.error.isEmpty()) { ready = false; syncControls(); status.setText("ERROR: " + s.error); return; }
        ready = true;
        boolean enabled = s.hookInstalled;
        updatingSwitch = true;
        control.setChecked(enabled);
        updatingSwitch = false;
        if (!dragging && (firstSnapshot || s.start != confirmedStart || s.stop != confirmedStop) && s.start >= 0 && s.stop >= 0) {
            if (enabled && s.start >= 10 && s.stop <= 95 && s.start < s.stop) {
                startInput.setProgress(s.start);
                stopInput.setProgress(s.stop);
                saveLimits(s.start, s.stop);
            }
            firstSnapshot = false;
            confirmedStart = s.start;
            confirmedStop = s.stop;
        }
        syncControls();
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
                "Active thresholds: " + s.start + "–" + s.stop + "%");
        if (s.currentUa != Long.MIN_VALUE && s.soc >= 0) chart.add(s.currentUa / 1000f, s.soc);
    }
}
