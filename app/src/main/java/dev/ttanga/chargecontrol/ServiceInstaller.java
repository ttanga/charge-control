package dev.ttanga.chargecontrol;
import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
final class ServiceInstaller {
    static JSONObject manifest(Context c) throws Exception {
        try(InputStream in=c.getAssets().open("daemon/manifest.json")){
            ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
            while((n=in.read(buf))!=-1)b.write(buf,0,n);
            return new JSONObject(b.toString("UTF-8"));
        }
    }
    static final class Info {
        final String installed,bundled,state;
        Info(String installed,String bundled,String state){this.installed=installed;this.bundled=bundled;this.state=state;}
        boolean needsAction(){return !"Current".equals(state);}
    }
    static Info info(Context c){
        String bundled="Unknown";
        try{
            JSONObject m=manifest(c);bundled=m.getString("version");
            JSONObject v=ChargeController.request("version",0,0);
            return new Info(v.getString("version"),bundled,m.getString("build_id").equals(v.getString("build_id"))?"Current":"Update service");
        }catch(Exception e){return new Info("Unavailable",bundled,"Install / repair service");}
    }
    static String state(Context c){return info(c).state;}
    static ChargeController.Result install(Context c){
        Process p=null;
        String stage="Reading APK manifest";
        StringBuilder journal=new StringBuilder();
        try{
            JSONObject m=manifest(c);String hash=m.getString("build_id");
            if(!hash.matches("[a-f0-9]{64}"))throw new IOException("Invalid manifest");
            stage="Extracting APK assets";
            File dir=new File(c.getCacheDir(),"daemon-stage");if(!dir.mkdirs()&&!dir.isDirectory())throw new IOException("Stage directory");
            for(String name:new String[]{"chargecontrold","supervisor.sh","install.sh"}){
                try(InputStream in=c.getAssets().open("daemon/"+name);OutputStream out=new FileOutputStream(new File(dir,name))){
                    byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }
            }
            String src="'"+dir.getAbsolutePath().replace("'","'\\''")+"'";
            String script="set -eux; id; umask 077; S=$(mktemp -d /data/adb/cc-stage.XXXXXX); trap 'rm -rf \"$S\"' EXIT; cp "+src+"/chargecontrold "+src+"/supervisor.sh "+src+"/install.sh \"$S/\"; /system/bin/sh \"$S/install.sh\" \"$S\" "+android.os.Process.myUid()+" "+hash;
            stage="Requesting Magisk root and running installer";
            p=new ProcessBuilder("su","-c",script).redirectErrorStream(true).start();
            final Process proc=p;
            java.util.concurrent.FutureTask<String> read=new java.util.concurrent.FutureTask<>(()->{
                ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
                while((n=proc.getInputStream().read(buf))!=-1){if(out.size()<32768)out.write(buf,0,n); synchronized(journal){if(journal.length()<32768)journal.append(new String(buf,0,n,StandardCharsets.UTF_8));}}
                return out.toString("UTF-8");
            });new Thread(read,"installer-output").start();
            if(!p.waitFor(120,java.util.concurrent.TimeUnit.SECONDS))throw new IOException("Installer timeout");
            String msg=read.get(5,java.util.concurrent.TimeUnit.SECONDS);
            if(p.exitValue()!=0)throw new IOException("Installer exit "+p.exitValue());
            stage="Verifying app IPC";
            if(!hash.equals(ChargeController.request("version",0,0).getString("build_id")))throw new IOException("Service not verified from app");
            return new ChargeController.Result(true,msg);
        }catch(Exception e){return new ChargeController.Result(false,stage+": "+e);}
        finally{if(p!=null&&p.isAlive())p.destroyForcibly(); synchronized(journal){try(FileOutputStream out=c.openFileOutput("installer.log",Context.MODE_PRIVATE)){out.write((stage+"\n"+journal).getBytes(StandardCharsets.UTF_8));}catch(IOException ignored){} android.util.Log.i("ChargeInstaller",stage+"\n"+journal);}}
    }
}
