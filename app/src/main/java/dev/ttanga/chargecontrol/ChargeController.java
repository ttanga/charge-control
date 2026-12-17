package dev.ttanga.chargecontrol;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;

final class ChargeController {

    static final class Result {
        final boolean ok;
        final String message;
        Result(boolean ok, String message) { this.ok = ok; this.message = message; }
    }

    static final class Snapshot {
        int soc = -1, androidSoc = -1, start = -1, stop = -1, chargeDisable = -1;
        long currentUa = Long.MIN_VALUE, voltageUv = Long.MIN_VALUE;
        int temp = Integer.MIN_VALUE, usbMax = -1, usbPresent = -1;
        boolean hookInstalled, matches;
        int desiredStart=-1, desiredStop=-1;
        String status = "Unknown";
        String chargerPath = "Unknown";
        String error = "";

        String mode() {
            if (!error.isEmpty()) return "Read error";
            if (usbPresent == 0) return "USB disconnected";
            if (chargeDisable == 1 && currentUa != Long.MIN_VALUE && Math.abs(currentUa) < 30000) return "Battery idle (external power)";
            if ("Charging".equalsIgnoreCase(status)) return "Charging";
            if ("Discharging".equalsIgnoreCase(status)) return "Discharging";
            if ("Not charging".equalsIgnoreCase(status)) return "Not charging";
            if ("Full".equalsIgnoreCase(status)) return "Full";
            if (currentUa != Long.MIN_VALUE && Math.abs(currentUa) < 30000) return "Near-zero battery current";
            return "Battery state unknown";
        }
    }

    static void close() {}
    static org.json.JSONObject request(String method,int start,int stop) throws Exception {
        return request(new org.json.JSONObject().put("method",method).put("start",start).put("stop",stop),5000);
    }
    static org.json.JSONObject request(org.json.JSONObject q,int timeout) throws Exception {
        try(android.net.LocalSocket socket=new android.net.LocalSocket()){
            socket.connect(new android.net.LocalSocketAddress("dev.ttanga.chargecontrol.v1",android.net.LocalSocketAddress.Namespace.ABSTRACT));
            socket.setSoTimeout(timeout);
            if(socket.getPeerCredentials().getUid()!=0) throw new SecurityException("Untrusted service");
            socket.getOutputStream().write((q.toString()+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            BufferedReader r=new BufferedReader(new InputStreamReader(socket.getInputStream()));
            org.json.JSONObject response=new org.json.JSONObject(r.readLine());
            if(!response.optBoolean("ok")) throw new java.io.IOException(response.optString("error"));
            return response.getJSONObject("data");
        }
    }
    static Result apply(int start,int stop){
        try{request("set_limits",start,stop);request("enable",0,0);return new Result(true,"Applied");}
        catch(Exception e){return new Result(false,e.toString());}
    }
    static Result disable(){
        try{request("disable",0,0);return new Result(true,"Disabled");}
        catch(Exception e){return new Result(false,e.toString());}
    }
    static Snapshot read(){
        Snapshot s=new Snapshot();
        try{
            org.json.JSONObject j=request("status",0,0),d=j.getJSONObject("desired");
            s.hookInstalled=d.getBoolean("enabled");
            s.start=j.optInt("start",-1);s.stop=j.optInt("stop",-1);
            s.desiredStart=d.getInt("start");s.desiredStop=d.getInt("stop");
            s.soc=j.optInt("soc",-1);s.androidSoc=j.optInt("android_soc",-1);
            s.currentUa=j.optLong("current_ua",Long.MIN_VALUE);s.voltageUv=j.optLong("voltage_uv",Long.MIN_VALUE);
            s.temp=j.optInt("temperature",Integer.MIN_VALUE);s.usbMax=j.optInt("usb_max",-1);s.usbPresent=j.optInt("usb_present",-1);
            s.chargeDisable=j.optInt("charge_disable",-1);s.status=j.optString("battery_status","Unknown");
            s.chargerPath=j.optString("charger_path","Unknown");
            s.matches=j.optBoolean("matches_desired");
            if(s.start<0 || s.stop<0) s.error=j.optString("threshold_error","Native charger thresholds unavailable");
        }catch(Exception e){s.error=e.toString();}
        return s;
    }
    static String fmtCurrent(long ua){return ua==Long.MIN_VALUE?"—":String.format(Locale.US,"%+.1f mA",ua/1000.0);}
}
