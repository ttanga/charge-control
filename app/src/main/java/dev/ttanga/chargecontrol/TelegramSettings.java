package dev.ttanga.chargecontrol;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.*;
import android.view.WindowManager;
import java.util.concurrent.ExecutorService;
import org.json.JSONObject;

final class TelegramSettings {
    static final int QR_REQUEST=731;
    private static java.lang.ref.WeakReference<EditText> pendingToken=new java.lang.ref.WeakReference<>(null);
    static boolean scanResult(int request,int result,android.content.Intent data){
        if(request!=QR_REQUEST)return false;
        EditText field=pendingToken.get();pendingToken.clear();
        if(field!=null&&field.isAttachedToWindow()&&result==Activity.RESULT_OK&&data!=null){
            String value=data.getStringExtra("SCAN_RESULT");
            if(value!=null&&value.trim().matches("[0-9]+:[A-Za-z0-9_-]+"))field.setText(value.trim());
            else Toast.makeText(field.getContext(),"QR does not contain a valid bot token",Toast.LENGTH_LONG).show();
        }
        return true;
    }
    static void show(Activity a, ExecutorService worker){
        LinearLayout form=new LinearLayout(a);form.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*a.getResources().getDisplayMetrics().density);form.setPadding(pad,pad,pad,pad);
        TextView section=new TextView(a);section.setText("Telegram");section.setTextSize(20);form.addView(section);
        Switch enabled=new Switch(a);enabled.setText("Enable Telegram");form.addView(enabled);
        TextView tokenLabel=new TextView(a);tokenLabel.setText("Bot token");form.addView(tokenLabel);
        EditText token=new EditText(a);token.setHint("Bot Token");token.setSingleLine(true);
        token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout tokenRow=new LinearLayout(a);tokenRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        tokenRow.addView(token,new LinearLayout.LayoutParams(0,-2,1));
        Button scan=new Button(a);scan.setText("QR");scan.setContentDescription("Scan bot token QR code");tokenRow.addView(scan);form.addView(tokenRow);
        scan.setOnClickListener(v->{pendingToken=new java.lang.ref.WeakReference<>(token);
            android.content.Intent intent=new com.google.zxing.integration.android.IntentIntegrator(a).setCaptureActivity(TokenScanActivity.class).setDesiredBarcodeFormats(com.google.zxing.integration.android.IntentIntegrator.QR_CODE).setPrompt("Scan Telegram bot token").setBeepEnabled(false).setBarcodeImageEnabled(false).createScanIntent();
            a.startActivityForResult(intent,QR_REQUEST);
        });
        TextView chatLabel=new TextView(a);chatLabel.setText("Private Chat ID");form.addView(chatLabel);
        EditText chat=new EditText(a);chat.setHint("Private Chat ID");chat.setSingleLine(true);chat.setInputType(InputType.TYPE_CLASS_NUMBER);form.addView(chat);
        Switch notifications=new Switch(a);notifications.setText("Notifications");form.addView(notifications);
        Switch control=new Switch(a);control.setText("Remote control");form.addView(control);
        TextView status=new TextView(a);status.setText("Loading settings…");form.addView(status);
        Button save=new Button(a);save.setText("Save");form.addView(save);
        Button test=new Button(a);test.setText("Test saved connection");form.addView(test);
        ScrollView scroll=new ScrollView(a);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Settings").setView(scroll).setNegativeButton("Close",null).create();
        dialog.show();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        android.view.View[] fields={enabled,token,scan,chat,notifications,control,save,test};
        java.util.function.Consumer<Boolean> active=v->{for(android.view.View field:fields)field.setEnabled(v);};
        active.accept(false);
        worker.execute(()->{
            try{
                JSONObject j=ChargeController.request("get_telegram",0,0);
                a.runOnUiThread(()->{if(!dialog.isShowing())return;
                    enabled.setChecked(j.optBoolean("enabled"));notifications.setChecked(j.optBoolean("notifications"));control.setChecked(j.optBoolean("control"));
                    long id=j.optLong("chat_id");chat.setText(id>0?Long.toString(id):"");
                    token.setHint(j.optBoolean("configured")?"Token saved (leave blank to keep)":"Bot Token");
                    status.setText("Use a dedicated bot and private chat.");active.accept(true);
                });
            }catch(Exception e){a.runOnUiThread(()->status.setText("Service unavailable. Install or repair service first."));}
        });
        save.setOnClickListener(v->{
            final JSONObject q;
            try{
                String raw=chat.getText().toString().trim();long id=raw.isEmpty()?0:Long.parseLong(raw);
                if(enabled.isChecked()&&id<=0)throw new IllegalArgumentException();
                JSONObject t=new JSONObject().put("token",token.getText().toString().trim()).put("chat_id",id).put("enabled",enabled.isChecked()).put("notifications",notifications.isChecked()).put("control",control.isChecked());
                q=new JSONObject().put("method","set_telegram").put("telegram",t);
            }catch(Exception e){status.setText("Enter a valid positive private Chat ID.");return;}
            active.accept(false);status.setText("Saving…");
            worker.execute(()->{
                try{JSONObject j=ChargeController.request(q,5000);a.runOnUiThread(()->{if(!dialog.isShowing())return;token.setText("");token.setHint(j.optBoolean("configured")?"Token saved (leave blank to keep)":"Bot Token");status.setText("Settings saved.");active.accept(true);});}
                catch(Exception e){a.runOnUiThread(()->{status.setText("Save failed. Check token, Chat ID and service.");active.accept(true);});}
            });
        });
        test.setOnClickListener(v->{
            test.setEnabled(false);test.setText("Testing…");save.setEnabled(false);status.setText("Testing saved settings…");
            new Thread(()->{
                String result;try{result=ChargeController.request(new JSONObject().put("method","test_telegram"),42000).optBoolean("sent")?"Test message sent.":"Test failed.";}catch(Exception e){result="Test failed: "+e.getMessage();}
                final String message=result;a.runOnUiThread(()->{if(!dialog.isShowing())return;status.setText(message);test.setText("Test saved connection");test.setEnabled(true);save.setEnabled(true);});
            },"telegram-test").start();
        });
    }
}
