package dev.ttanga.chargecontrol;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.*;
import android.view.WindowManager;
import java.util.concurrent.ExecutorService;
import org.json.JSONObject;

final class TelegramSettings {
    static void show(Activity a, ExecutorService worker){
        LinearLayout form=new LinearLayout(a);form.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(20*a.getResources().getDisplayMetrics().density);form.setPadding(pad,pad,pad,pad);
        Switch enabled=new Switch(a);enabled.setText("Enable Telegram");form.addView(enabled);
        EditText token=new EditText(a);token.setHint("Bot Token");token.setSingleLine(true);
        token.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);form.addView(token);
        EditText chat=new EditText(a);chat.setHint("Private Chat ID");chat.setSingleLine(true);chat.setInputType(InputType.TYPE_CLASS_NUMBER);form.addView(chat);
        Switch notifications=new Switch(a);notifications.setText("Notifications");form.addView(notifications);
        Switch control=new Switch(a);control.setText("Remote control");form.addView(control);
        TextView status=new TextView(a);status.setText("Loading settings…");form.addView(status);
        Button save=new Button(a);save.setText("Save");form.addView(save);
        Button test=new Button(a);test.setText("Test saved connection");form.addView(test);
        ScrollView scroll=new ScrollView(a);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Telegram").setView(scroll).setNegativeButton("Close",null).create();
        dialog.show();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        android.view.View[] fields={enabled,token,chat,notifications,control,save,test};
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
            active.accept(false);status.setText("Testing saved settings…");
            new Thread(()->{
                boolean ok=false;try{ok=ChargeController.request(new JSONObject().put("method","test_telegram"),42000).optBoolean("sent");}catch(Exception ignored){}
                final boolean sent=ok;a.runOnUiThread(()->{if(!dialog.isShowing())return;status.setText(sent?"Test message sent.":"Test failed. Check saved settings, network and start the bot.");active.accept(true);});
            },"telegram-test").start();
        });
    }
}
