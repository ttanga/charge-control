package main
import("os";"path/filepath";"strings";"testing")
func TestWatchdog(t *testing.T){
 d:=t.TempDir();h:=Hardware{d,d}
 for k,v:=range map[string]string{"charge_start_level":"0","charge_stop_level":"100"}{if e:=os.WriteFile(filepath.Join(d,k),[]byte(v),0600);e!=nil{t.Fatal(e)}}
 w:=watchdog{h:h,c:Config{true,50,60},dir:d};w.check();w.check()
 if status(h,w.c)["matches_desired"]!=true{t.Fatal("not restored")}
 b,e:=os.ReadFile(filepath.Join(d,"events.log"));if e!=nil||strings.Count(string(b),"thresholds restored")!=1{t.Fatalf("%s %v",b,e)}
}
