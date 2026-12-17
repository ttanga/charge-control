package main
import("fmt";"os";"path/filepath";"time")
const maxLogSize=128*1024
func event(dir,msg string){
 queueTelegramEvent(dir,msg)
 p:=filepath.Join(dir,"events.log")
 if s,e:=os.Stat(p);e==nil&&s.Size()>=maxLogSize{if e=os.Rename(p,p+".1");e!=nil{fmt.Fprintln(os.Stderr,e);return}}
 f,e:=os.OpenFile(p,os.O_CREATE|os.O_APPEND|os.O_WRONLY,0600);if e!=nil{fmt.Fprintln(os.Stderr,e);return};defer f.Close()
 if _,e=fmt.Fprintf(f,"%s %s\n",time.Now().UTC().Format(time.RFC3339),msg);e!=nil{fmt.Fprintln(os.Stderr,e)}
}
type watchdog struct{h Hardware;c Config;dir string;fault,rangeFault,recoveryError string}
func(w *watchdog) check(){
 a,b,e:=w.h.thresholds()
 if e!=nil && w.h.power=="/sys/class/power_supply"{
  if base,err:=detectCharger("/sys");err==nil && base!=w.h.base{w.h.base=base;event(w.dir,"charger interface rediscovered: "+base);a,b,e=w.h.thresholds()}
 }
 x,y:=w.c.Start,w.c.Stop;if !w.c.Enabled{x,y=0,100}
 fault:=""
 if e!=nil{fault="threshold read failed: "+e.Error()}else if a!=x||b!=y{fault=fmt.Sprintf("threshold mismatch: actual %d-%d desired %d-%d",a,b,x,y)}
 if fault!=""{
 if w.fault!=fault{event(w.dir,fault);w.fault=fault;w.recoveryError=""}
 if e=w.h.apply(w.c);e!=nil{next:=fault+"; recovery failed: "+e.Error();if w.recoveryError!=next{event(w.dir,next)};w.recoveryError=next}else{event(w.dir,"thresholds restored");w.fault="";w.recoveryError=""}
 }else if w.fault!=""{event(w.dir,"thresholds healthy");w.fault="";w.recoveryError=""}
 s:=status(w.h,w.c);r:=""
 soc,ok:=s["soc"].(int);usb,known:=s["usb_present"].(int)
 if w.c.Enabled&&ok&&soc>=0&&soc<=100{if soc>w.c.Stop{r="battery above upper limit"}else if known&&usb==1&&soc<w.c.Start{r="battery below lower limit while powered"}}
 if r!=w.rangeFault{if r!=""{event(w.dir,fmt.Sprintf("%s: %d%%",r,soc))}else if w.rangeFault!=""&&ok&&known{event(w.dir,"battery range warning cleared")};w.rangeFault=r}
}
