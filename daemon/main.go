package main

import (
 "encoding/json"
 "crypto/sha256"
 "io"
 "errors"
 "flag"
 "fmt"
 "os"
 "os/signal"
 "path/filepath"
 "strconv"
 "strings"
 "syscall"
 "time"
)

var version = "1.0.0"
func buildID() string { f,e:=os.Open("/proc/self/exe");if e!=nil{return ""};defer f.Close();h:=sha256.New();if _,e=io.Copy(h,f);e!=nil{return ""};return fmt.Sprintf("%x",h.Sum(nil)) }
func detectCharger(root string) (string,error) {
 driver:=filepath.Join(root,"bus/platform/drivers/google,charger")
 devices:=filepath.Join(root,"devices")
 candidates:=map[string]bool{}
 add:=func(path string){
  real,e:=filepath.EvalSymlinks(path);if e!=nil{return}
  rel,e:=filepath.Rel(devices,real);if e!=nil||rel==".."||strings.HasPrefix(rel,"../"){return}
  h:=Hardware{real,""}
  a,b,e:=h.thresholds();if e!=nil||a<0||b>100||a>=b{return}
  for _,name:=range []string{"charge_start_level","charge_stop_level"}{
   if syscall.Access(filepath.Join(real,name),2)!=nil{return}
  }
  candidates[real]=true
 }
 if entries,e:=os.ReadDir(driver);e==nil{
  for _,entry:=range entries{if entry.Type()&os.ModeSymlink!=0 && entry.Name()!="module"{add(filepath.Join(driver,entry.Name()))}}
 }
 if len(candidates)==0{
  filepath.WalkDir(devices,func(path string,d os.DirEntry,e error)error{
   if e!=nil{return nil}
   if d.Name()=="charge_start_level"{
    parent:=filepath.Dir(path)
    bound,e:=filepath.EvalSymlinks(filepath.Join(parent,"driver"))
    expected,ee:=filepath.EvalSymlinks(driver)
    if e==nil&&ee==nil&&bound==expected{add(parent)}
   }
   return nil
  })
 }
 if len(candidates)!=1{return "",fmt.Errorf("expected one native Google charger interface, found %d",len(candidates))}
 for path:=range candidates{return path,nil}
 return "",errors.New("native Google charger thresholds unavailable")
}
const stateDir = "/data/adb/charge-control"

type Config struct {
 Enabled bool `json:"enabled"`
 Start int `json:"start"`
 Stop int `json:"stop"`
}
func (c Config) validate() error {
 if c.Start < 10 || c.Stop > 95 || c.Start >= c.Stop { return errors.New("expected 10 <= start < stop <= 95") }
 return nil
}
type Hardware struct { base, power string }
func readInt(path string) (int,error) {
 b,e:=os.ReadFile(path); if e!=nil{return 0,e}; return strconv.Atoi(strings.TrimSpace(string(b)))
}
func (h Hardware) thresholds()(int,int,error){
 a,e:=readInt(filepath.Join(h.base,"charge_start_level")); if e!=nil{return 0,0,e}
 b,e:=readInt(filepath.Join(h.base,"charge_stop_level")); return a,b,e
}
func (h Hardware) apply(c Config) error {
 if e:=c.validate();e!=nil{return e}
 a,b:=c.Start,c.Stop; if !c.Enabled {a,b=0,100}
 old,oldStop,e:=h.thresholds();if e!=nil{return e}
 write:=func(name string,v int)error{
  if (name=="charge_start_level" && old==v)||(name=="charge_stop_level" && oldStop==v){return nil}
  return os.WriteFile(filepath.Join(h.base,name),[]byte(strconv.Itoa(v)+"\n"),0600)
 }
 // Avoid a transient inverted range when lowering the upper threshold.
 if old>=b || !c.Enabled {if e=write("charge_start_level",a);e!=nil{return e};if e=write("charge_stop_level",b);e!=nil{return e}} else {
 if e=write("charge_stop_level",b);e!=nil{return e};if e=write("charge_start_level",a);e!=nil{return e}
 }
 x,y,e:=h.thresholds();if e!=nil{return e};if x!=a||y!=b{return fmt.Errorf("readback mismatch: %d-%d",x,y)};return nil
}
func load(dir string)(Config,error){
 var c Config
 b,e:=os.ReadFile(filepath.Join(dir,"config.json"));if e!=nil{return c,e}
 e=json.Unmarshal(b,&c);if e!=nil{return c,e};return c,c.validate()
}
func save(dir string,c Config)error{
 if e:=c.validate();e!=nil{return e}
 b,e:=json.MarshalIndent(c,"","  ");if e!=nil{return e}
 f,e:=os.CreateTemp(dir,".config-");if e!=nil{return e};defer os.Remove(f.Name());defer f.Close()
 if _,e=f.Write(b);e!=nil{return e};if e=f.Sync();e!=nil{return e};if e=f.Close();e!=nil{return e}
 if e=os.Rename(f.Name(),filepath.Join(dir,"config.json"));e!=nil{return e}
 d,e:=os.Open(dir);if e!=nil{return e};defer d.Close();return d.Sync()
}
func status(h Hardware,c Config)map[string]any{
 m:=map[string]any{"charger_path":h.base,"version":version,"api_version":1,"build_id":buildID(),"desired":c}
 a,b,e:=h.thresholds();if e!=nil{m["threshold_error"]=e.Error()}else{m["start"]=a;m["stop"]=b;m["actual_enabled"]=a>=10&&b<=95&&a<b;m["matches_desired"]=(c.Enabled&&a==c.Start&&b==c.Stop)||(!c.Enabled&&a==0&&b==100)}
 for k,p:=range map[string]string{"soc":"maxfg/capacity","android_soc":"battery/capacity","current_ua":"maxfg/current_now","voltage_uv":"battery/voltage_now","temperature":"battery/temp","usb_max":"usb/current_max","usb_present":"usb/present","charge_disable":"battery/charge_disable"}{
 if v,e:=readInt(filepath.Join(h.power,p));e==nil{m[k]=v}else{m[k]=nil}
 }
 for _,p:=range []string{"battery/status","maxfg/status"} {
 if v,e:=os.ReadFile(filepath.Join(h.power,p));e==nil && strings.TrimSpace(string(v))!="" {m["battery_status"]=strings.TrimSpace(string(v));break}
 }
 if m["soc"]==nil {m["soc"]=m["android_soc"]}
 if m["current_ua"]==nil {if v,e:=readInt(filepath.Join(h.power,"battery/current_now"));e==nil{m["current_ua"]=v}}
 return m
}
func run()error{
 dir:=flag.String("state-dir",stateDir,"private state directory")
 uid:=flag.Int("app-uid",-1,"authorized Android app UID")
 flag.Parse()
 args:=flag.Args();if len(args)==0{return errors.New("commands: init START STOP, status, set START STOP, enable, disable, run, version")}
 if args[0]=="version"{fmt.Println(version);return nil}
 if args[0]=="build-id"{fmt.Println(buildID());return nil}
 if os.Geteuid()!=0{return errors.New("root required")}
 if args[0]=="probe"{base,e:=detectCharger("/sys");if e!=nil{return e};fmt.Println(base);return nil}
 if args[0]=="live-version"{handled,e:=liveCLI([]string{"version"});if !handled{return errors.New("daemon IPC unavailable")};return e}
 if args[0]!="run"&&args[0]!="init"{if handled,e:=liveCLI(args);handled{return e}}
 if e:=os.MkdirAll(*dir,0700);e!=nil{return e}
 if e:=os.Chmod(*dir,0700);e!=nil{return e}
 base,e:=detectCharger("/sys");if e!=nil{return e}
 h:=Hardware{base,"/sys/class/power_supply"}
 lock,e:=os.OpenFile(filepath.Join(*dir,"lock"),os.O_CREATE|os.O_RDWR,0600);if e!=nil{return e};defer lock.Close()
 if e=syscall.Flock(int(lock.Fd()),syscall.LOCK_EX|syscall.LOCK_NB);e!=nil{return fmt.Errorf("another instance owns state: %w",e)}
 c,e:=load(*dir)
 parse:=func()(int,int,error){if len(args)!=3{return 0,0,errors.New("expected START STOP")};a,e:=strconv.Atoi(args[1]);if e!=nil{return 0,0,e};b,e:=strconv.Atoi(args[2]);return a,b,e}
 if args[0]=="init"{
 if !errors.Is(e,os.ErrNotExist){return errors.New("configuration already exists or cannot be read")}
 a,b,e:=parse();if e!=nil{return e};return save(*dir,Config{false,a,b})
 }
 if e!=nil{return e}
 switch args[0]{
 case "status":return json.NewEncoder(os.Stdout).Encode(status(h,c))
 case "set":
 a,b,e:=parse();if e!=nil{return e};c.Start,c.Stop=a,b
 case "enable":c.Enabled=true
 case "disable":c.Enabled=false
 case "run":
 w:=watchdog{h:h,c:c,dir:*dir}
 w.check()
 api,e:=startAPI(&w,*uid);if e!=nil{return e};defer api.Close()
 done:=make(chan struct{});defer close(done);go api.telegramLoop(done)
 ctx:=make(chan os.Signal,1);signal.Notify(ctx,syscall.SIGTERM,syscall.SIGINT);defer signal.Stop(ctx)
 ticker:=time.NewTicker(30*time.Second);defer ticker.Stop()
 for{select{case <-ctx:return nil;case <-ticker.C: api.mu.Lock();w.check();api.mu.Unlock()
 }}
 default:return errors.New("unknown command")
 }
 if e=c.validate();e!=nil{return e}
 // Persist intent before touching hardware; a failed apply remains visible in status.
 if e=save(*dir,c);e!=nil{return e};if args[0]=="set"&&!c.Enabled{return nil};return h.apply(c)
}
func main(){if e:=run();e!=nil{fmt.Fprintln(os.Stderr,e);os.Exit(1)}}
