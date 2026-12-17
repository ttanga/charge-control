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
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        if(!TelegramSettings.scanResult(request,result,data))super.onActivityResult(request,result,data);
    }
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Switch control;
    private SeekBar startInput, stopInput, editedBar;
    private TextView startValue, stopValue;
    private boolean busy, ready, dragging, reading, refreshingOnResume, hasConfirmedState;
    private int resumeGeneration;
    private ChargeController.Snapshot pendingSnapshot;
    private int confirmedStart = -1, confirmedStop = -1;
    private final Runnable commitSliders = () -> { finishEdit(editedBar); };
    private ChargeRing ring;
    private TextView status, diagnostic;
    private TextView gear;
    private ServiceInstaller.Info serviceInfo;
    private android.app.AlertDialog serviceDialog;
    private TextView serviceDetails, serviceResult;
    private Button serviceButton, copyError;
    private android.widget.ProgressBar serviceProgress;
    private boolean installing;
    private String installError = "";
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
        restoreSnapshot();
    }
    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        handler.removeCallbacks(tick);
        refreshingOnResume = true;
        pendingSnapshot = null;
        final int generation = ++resumeGeneration;
        handler.postDelayed(() -> {
            if (!foreground || generation != resumeGeneration) return;
            refreshingOnResume = false;
            if (pendingSnapshot != null && !busy) {
                ChargeController.Snapshot s = pendingSnapshot;
                pendingSnapshot = null;
                update(s);
            } else syncControls();
        }, 750);
        tick.run();
    }
    @Override protected void onPause() {
        foreground = false;
        ++resumeGeneration;
        pendingSnapshot = null;
        handler.removeCallbacks(tick);
        handler.removeCallbacks(commitSliders);
        worker.execute(ChargeController::close);
        super.onPause();
    }
    @Override protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    private String installedVersion() {
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return version == null ? "unknown" : version;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return "unknown";
        }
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
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        gear=text("⚙",30,WHITE);
        gear.setGravity(Gravity.CENTER);
        gear.setContentDescription("Settings");
        header.addView(gear,new LinearLayout.LayoutParams(dp(64),dp(48)));
        gear.setOnClickListener(v -> showSettingsMenu());
        outer.addView(header);
        TextView sub = text("Google Pixel native charger · v" + installedVersion() + "", 12, MUTE);
        outer.addView(sub);


        ring = new ChargeRing();
        outer.addView(ring, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout controls = column();
        controls.setBackgroundColor(Color.rgb(29,34,41));
        pad(controls, 16);
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(-1, -2);
        controlsParams.topMargin = dp(8);
        outer.addView(controls, controlsParams);

        control = new Switch(this);
        control.setChecked(getPreferences(MODE_PRIVATE).getBoolean("confirmed_enabled", false));
        control.jumpDrawablesToCurrentState();
        // Checked colors must not depend on temporary input availability.
        int[][] switchStates = new int[][] {
            new int[] { android.R.attr.state_checked },
            new int[] {}
        };
        control.setThumbTintList(new ColorStateList(switchStates,
            new int[] { GREEN, MUTE }));
        control.setTrackTintList(new ColorStateList(switchStates,
            new int[] { Color.rgb(45,105,75), Color.rgb(65,73,81) }));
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
                if (user && !dragging) scheduleCommit(bar);
            }
            public void onStartTrackingTouch(SeekBar bar) { dragging = true; handler.removeCallbacks(commitSliders); }
            public void onStopTrackingTouch(SeekBar bar) { dragging = false; handler.removeCallbacks(commitSliders); finishEdit(bar); }
        });
        stopInput.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (value < 11 || value > 95) { bar.setProgress(Math.max(11, Math.min(95, value))); return; }
                stopValue.setText(value + "%");
                if (user && !dragging) scheduleCommit(bar);
            }
            public void onStartTrackingTouch(SeekBar bar) { dragging = true; handler.removeCallbacks(commitSliders); }
            public void onStopTrackingTouch(SeekBar bar) { dragging = false; handler.removeCallbacks(commitSliders); finishEdit(bar); }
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
            pendingSnapshot = null;
            ++resumeGeneration;
            refreshingOnResume = false;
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
        android.graphics.drawable.GradientDrawable thumb = new android.graphics.drawable.GradientDrawable();
        thumb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        thumb.setColor(GREEN);
        thumb.setSize(dp(28), dp(28));
        bar.setThumb(thumb);
        bar.setThumbOffset(dp(14));
        bar.setPadding(dp(14), 0, dp(14), 0);
        parent.addView(bar, new LinearLayout.LayoutParams(-1, dp(64)));
        return bar;
    }

    private final class ThresholdBar extends SeekBar {
        private final boolean resume;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        ThresholdBar(boolean resume) { super(MainActivity.this); this.resume = resume; }
        @Override protected synchronized void onDraw(Canvas canvas) {
            
            float left = getPaddingLeft();
            float right = getWidth() - getPaddingRight();
            float y = getHeight() / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(65,73,81));
            canvas.drawRoundRect(left,y-dp(4),right,y+dp(4),dp(4),dp(4),paint);
            int saved = getProgress();
            if (hasConfirmedState && control.isChecked()) {
                float position = left+(right-left)*saved/100f;
                paint.setColor(GREEN);
                canvas.drawRoundRect(left,y-dp(4),position,y+dp(4),dp(4),dp(4),paint);
                canvas.drawCircle(position,y,dp(14),paint);
                return;
            }
            int actual = resume ? confirmedStart : confirmedStop;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(Color.argb(115,115,220,160));
            canvas.drawCircle(left+(right-left)*saved/100f,y,dp(7),paint);
            if (hasConfirmedState && actual >= 0 && actual <= 100) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(MUTE);
                canvas.drawCircle(left+(right-left)*actual/100f,y,dp(12),paint);
            }
        }
    }
    private void scheduleCommit(SeekBar bar) {
        editedBar = bar;
        handler.removeCallbacks(commitSliders);
        handler.postDelayed(commitSliders, 350);
    }
    private void finishEdit(SeekBar bar) {
        if (!ready || busy || !control.isChecked()) return;
        if (startInput.getProgress() >= stopInput.getProgress()) {
            if (bar == startInput) stopInput.setProgress(startInput.getProgress() + 1);
            else startInput.setProgress(stopInput.getProgress() - 1);
        }
        apply();
    }
    private void syncControls() {
        boolean enabled = hasConfirmedState && control.isChecked();
        control.setEnabled(ready && !busy);
        if(serviceButton!=null)serviceButton.setEnabled(!busy && !installing);
        for (SeekBar bar : new SeekBar[]{startInput, stopInput}) {
            bar.setEnabled(ready && enabled && !busy);
            bar.setProgressTintList(ColorStateList.valueOf(enabled ? GREEN : MUTE));
            bar.setThumbTintList(ColorStateList.valueOf(enabled ? GREEN : MUTE));
            bar.invalidate();
        }
        startValue.setText(enabled ? startInput.getProgress() + "%" : 
                (hasConfirmedState && confirmedStart >= 0 ? confirmedStart + "%" : "—") + "  ·  Saved " + startInput.getProgress() + "%");
        stopValue.setText(enabled ? stopInput.getProgress() + "%" :
                (hasConfirmedState && confirmedStop >= 0 ? confirmedStop + "%" : "—") + "  ·  Saved " + stopInput.getProgress() + "%");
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
        private String mode = "Waiting for data", usbState = "USB unknown", current = "—";
        void setState(ChargeController.Snapshot s) {
            soc = s.soc;
            low = s.error.isEmpty() ? s.start : -1;
            high = s.error.isEmpty() ? s.stop : -1;
            enabled = s.error.isEmpty() && s.hookInstalled;
            usbState = s.usbPresent == 1 ? "USB connected" : s.usbPresent == 0 ? "USB disconnected" : "USB unknown";
            current = ChargeController.fmtCurrent(s.currentUa);
            mode = s.error.isEmpty() ? s.mode() : "Diagnostics unavailable";
            setContentDescription("Battery " + soc + "%, " + mode + ", " + usbState + ", current " + current + ", active thresholds " + low + " to " + high);
            invalidate();
        }
        private void line(Canvas canvas, String value, float x, float y, int size, int color, float maxWidth) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            paint.setTextSize(dp(size));
            if (paint.measureText(value) > maxWidth) paint.setTextSize(paint.getTextSize() * maxWidth / paint.measureText(value));
            canvas.drawText(value,x,y,paint);
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float x = getWidth()/2f, y = getHeight()/2f;
            float radius = Math.min(x,y) - dp(16);
            if (radius <= 0) return;
            RectF bounds = new RectF(x-radius,y-radius,x+radius,y+radius);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(18));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Color.rgb(43,52,60));
            canvas.drawArc(bounds,-225,270,false,paint);
            paint.setColor(GREEN);
            if (soc > 0) canvas.drawArc(bounds,-225,270f*Math.min(100,soc)/100f,false,paint);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            float scale = Math.min(1f,radius/dp(135));
            line(canvas,soc < 0 ? "—" : soc + "%",x,y-dp(35)*scale,56,WHITE,radius*1.65f);
            line(canvas,mode,x,y-dp(7)*scale,16,GREEN,radius*1.65f);
            line(canvas,"Current: " + current,x,y+dp(18)*scale,16,WHITE,radius*1.65f);
            line(canvas,low < 0 ? "Active thresholds unknown" : "Active thresholds " + low + "–" + high + "%",x,y+dp(43)*scale,14,enabled ? GREEN : MUTE,radius*1.65f);
            line(canvas,usbState,x,y+dp(68)*scale,14,MUTE,radius*1.5f);
        }
    }
    private void action(String label, Runnable operation) {
        if (busy) return;
        busy = true;
        pendingSnapshot = null;
        ++resumeGeneration;
        refreshingOnResume = false;
        syncControls();
        status.setText(label + "…");
        worker.execute(() -> {
            operation.run();
            ChargeController.Snapshot s = ChargeController.read();
            ServiceInstaller.Info serviceState = ServiceInstaller.info(this);
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing()) return;
                updateServiceButton(serviceState);
                update(s);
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
    private void updateServiceButton(ServiceInstaller.Info info) {
        serviceInfo=info;
        boolean attention=info.needsAction();
        android.text.SpannableString icon=new android.text.SpannableString(attention?"⚙ •":"⚙");
        if(attention)icon.setSpan(new android.text.style.ForegroundColorSpan(Color.rgb(255,75,75)),2,3,0);
        gear.setText(icon);
        gear.setContentDescription(attention?"Settings, service action available":"Settings");
        renderServiceDialog();
    }
    private void showSettingsMenu(){
        android.widget.PopupMenu menu=new android.widget.PopupMenu(this,gear);
        menu.getMenu().add(0,1,0,"Settings");
        boolean attention=serviceInfo!=null && serviceInfo.needsAction();
        android.text.SpannableString label=new android.text.SpannableString(attention?"Service information  •":"Service information");
        if(attention)label.setSpan(new android.text.style.ForegroundColorSpan(Color.rgb(255,75,75)),label.length()-1,label.length(),0);
        menu.getMenu().add(0,2,1,label);
        menu.setOnMenuItemClickListener(item->{
            if(item.getItemId()==1)TelegramSettings.show(this,worker);
            else showServiceDialog();
            return true;
        });
        menu.show();
    }
    private void showServiceDialog(){
        LinearLayout content=column();pad(content,20);
        serviceDetails=new TextView(this);content.addView(serviceDetails);
        serviceProgress=new android.widget.ProgressBar(this);
        content.addView(serviceProgress,new LinearLayout.LayoutParams(-1,dp(36)));
        serviceButton=new Button(this);content.addView(serviceButton);
        serviceResult=new TextView(this);serviceResult.setTextIsSelectable(true);content.addView(serviceResult);
        copyError=new Button(this);copyError.setText("Copy error");content.addView(copyError);
        copyError.setOnClickListener(v->{
            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Service error",installError));
            Toast.makeText(this,"Error copied",Toast.LENGTH_SHORT).show();
        });
        serviceButton.setOnClickListener(v->installService());
        ScrollView scroll=new ScrollView(this);scroll.addView(content);
        serviceDialog=new android.app.AlertDialog.Builder(this).setTitle("Service information").setView(scroll).setNegativeButton("Close",null).create();
        serviceDialog.show();renderServiceDialog();refresh();
    }
    private String lastInstallResult="";
    private void renderServiceDialog(){
        if(serviceDialog==null||!serviceDialog.isShowing())return;
        ServiceInstaller.Info info=serviceInfo;
        serviceDetails.setText(info==null?"Checking service…":"Installed version: "+info.installed+"\nBundled version: "+info.bundled+"\nStatus: "+info.state);
        serviceProgress.setVisibility(installing?View.VISIBLE:View.GONE);
        serviceButton.setText(installing?"Updating service…":info==null?"Checking…":info.state);
        serviceButton.setVisibility(installing||info==null||info.needsAction()?View.VISIBLE:View.GONE);
        serviceButton.setEnabled(!busy&&!installing&&info!=null&&info.needsAction());
        serviceResult.setText(installing?"Installing service…":lastInstallResult);
        copyError.setVisibility(!installing&&!installError.isEmpty()?View.VISIBLE:View.GONE);
    }
    private void installService(){
        if(busy||installing)return;
        installing=true;installError="";lastInstallResult="";renderServiceDialog();
        action("Updating service",()->{
            ChargeController.Result r=ServiceInstaller.install(this);
            String error="";
            if(!r.ok){
                error=r.message;
                try(java.io.InputStream in=openFileInput("installer.log")){
                    java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
                    while((n=in.read(buf))!=-1)out.write(buf,0,n);
                    error+="\n\n"+out.toString("UTF-8");
                }catch(Exception ignored){}
            }
            final String details=error;
            runOnUiThread(()->{
                installing=false;installError=details;
                lastInstallResult=r.ok?"Success — service installed and verified":"Failed: "+r.message;
                renderServiceDialog();
            });
        });
    }

    private void refresh() {
        if (worker.isShutdown() || busy || reading || dragging) return;
        reading = true;
        final int generation = resumeGeneration;
        worker.execute(() -> {
            ChargeController.Snapshot s = ChargeController.read();
            ServiceInstaller.Info serviceState = ServiceInstaller.info(this);
            runOnUiThread(() -> {
                reading = false;
                if (isFinishing() || busy || !foreground) return;
                updateServiceButton(serviceState);
                if (generation != resumeGeneration) { refresh(); return; }
                if (refreshingOnResume) pendingSnapshot = s;
                else update(s);
            });
        });
    }
    private void update(ChargeController.Snapshot s) {
        if (!s.error.isEmpty()) { ready = false; syncControls(); status.setText("Refresh failed: " + s.error + " · showing last known state"); return; }
        renderSnapshot(s, true);
    }
    private void renderSnapshot(ChargeController.Snapshot s, boolean fresh) {
        ring.setState(s);
        hasConfirmedState = true;
        ready = fresh;
        boolean enabled = s.hookInstalled;
        updatingSwitch = true;
        if (control.isChecked() != enabled) control.setChecked(enabled);
        updatingSwitch = false;
        if (fresh) saveSnapshot(s);
        if (!dragging && (firstSnapshot || s.start != confirmedStart || s.stop != confirmedStop) && s.start >= 0 && s.stop >= 0) {
            if (s.desiredStart >= 10 && s.desiredStop <= 95 && s.desiredStart < s.desiredStop) {
                startInput.setProgress(s.desiredStart);
                stopInput.setProgress(s.desiredStop);
                saveLimits(s.desiredStart, s.desiredStop);
            }
            firstSnapshot = false;
            confirmedStart = s.start;
            confirmedStop = s.stop;
        }
        syncControls();
        if (!s.error.isEmpty()) {
            status.setText("ERROR: " + s.error);
        } else if (fresh && !s.matches) {
            status.setText("WARNING: thresholds differ from expected control state");
        } else {
            status.setText("Device thresholds " + s.start + "–" + s.stop +
                    "% · service " + (enabled ? "enabled" : "disabled"));
        }
        String voltage = s.voltageUv == Long.MIN_VALUE ? "—" :
                String.format(Locale.US, "%.3f V", s.voltageUv / 1000000.0);
        String temperature = s.temp == Integer.MIN_VALUE ? "—" :
                String.format(Locale.US, "%.1f °C", s.temp / 10.0);
        diagnostic.setText("Charger path: " + s.chargerPath + "\n" +
                "Driver SOC: " + s.soc + "%\n" +
                "Android SOC: " + s.androidSoc + "%\n" +
                "Battery current: " + ChargeController.fmtCurrent(s.currentUa) + "\n" +
                "Voltage: " + voltage + "\n" +
                "Temperature: " + temperature + "\n" +
                "USB current limit: " + (s.usbMax < 0 ? "—" : s.usbMax / 1000 + " mA") + "\n" +
                "Charge disabled: " + s.chargeDisable + "\n" +
                "Battery status: " + s.status + "\n" +
                "Active thresholds: " + s.start + "–" + s.stop + "%");
        if (fresh && s.currentUa != Long.MIN_VALUE && s.soc >= 0) chart.add(s.currentUa / 1000f, s.soc);
    }
    private void saveSnapshot(ChargeController.Snapshot s) {
        getPreferences(MODE_PRIVATE).edit()
            .putBoolean("confirmed_enabled", s.hookInstalled)
            .putBoolean("snapshot_valid", true)
            .putInt("snapshot_start", s.start).putInt("snapshot_stop", s.stop)
            .putInt("snapshot_soc", s.soc).putInt("snapshot_android_soc", s.androidSoc)
            .putLong("snapshot_current", s.currentUa).putLong("snapshot_voltage", s.voltageUv)
            .putInt("snapshot_temp", s.temp).putInt("snapshot_usb_max", s.usbMax)
            .putInt("snapshot_usb_present", s.usbPresent).putInt("snapshot_disable", s.chargeDisable)
            .putString("snapshot_status", s.status).apply();
    }
    private void restoreSnapshot() {
        android.content.SharedPreferences p = getPreferences(MODE_PRIVATE);
        if (!p.getBoolean("snapshot_valid", false)) return;
        ChargeController.Snapshot s = new ChargeController.Snapshot();
        s.hookInstalled = p.getBoolean("confirmed_enabled", false);
        s.start = p.getInt("snapshot_start", -1);
        s.stop = p.getInt("snapshot_stop", -1);
        s.soc = p.getInt("snapshot_soc", -1);
        s.androidSoc = p.getInt("snapshot_android_soc", -1);
        s.currentUa = p.getLong("snapshot_current", Long.MIN_VALUE);
        s.voltageUv = p.getLong("snapshot_voltage", Long.MIN_VALUE);
        s.temp = p.getInt("snapshot_temp", Integer.MIN_VALUE);
        s.usbMax = p.getInt("snapshot_usb_max", -1);
        s.usbPresent = p.getInt("snapshot_usb_present", -1);
        s.chargeDisable = p.getInt("snapshot_disable", -1);
        s.status = p.getString("snapshot_status", "Unknown");
        renderSnapshot(s, false);
        status.setText("Last confirmed settings · refreshing");
    }

}
