package main
import("os";"path/filepath";"testing")
func TestConfig(t *testing.T){
 d:=t.TempDir();c:=Config{true,50,60}
 if e:=save(d,c);e!=nil{t.Fatal(e)}
 got,e:=load(d);if e!=nil||got!=c{t.Fatalf("%+v %v",got,e)}
 if e:=save(d,Config{true,60,50});e==nil{t.Fatal("invalid config accepted")}
}
func TestApply(t *testing.T){
 d:=t.TempDir();h:=Hardware{d,d}
 for k,v:=range map[string]string{"charge_start_level":"70","charge_stop_level":"80"}{if e:=os.WriteFile(filepath.Join(d,k),[]byte(v),0600);e!=nil{t.Fatal(e)}}
 for _,c:=range []Config{{true,50,60},{true,70,80},{false,50,60}}{
 if e:=h.apply(c);e!=nil{t.Fatal(e)}
 if status(h,c)["matches_desired"]!=true{t.Fatal("mismatch")}
 }
 if e:=os.Remove(filepath.Join(d,"charge_stop_level"));e!=nil{t.Fatal(e)}
 if e:=h.apply(Config{true,50,60});e==nil{t.Fatal("missing sysfs accepted")}
}

func TestDetectCharger(t *testing.T){
 for _,rel:=range []string{"platform/google,charger","platform/soc/soc:google,charger","platform/unknown/new-device"}{
  t.Run(rel,func(t *testing.T){
   root:=t.TempDir();base:=filepath.Join(root,"devices",rel)
   driver:=filepath.Join(root,"bus/platform/drivers/google,charger")
   if _,e:=detectCharger(root);e==nil{t.Fatal("missing charger accepted")}
   for _,d:=range []string{base,driver}{if e:=os.MkdirAll(d,0700);e!=nil{t.Fatal(e)}}
   for k,v:=range map[string]string{"charge_start_level":"0","charge_stop_level":"100"}{
    if e:=os.WriteFile(filepath.Join(base,k),[]byte(v),0600);e!=nil{t.Fatal(e)}
   }
   link:=filepath.Join(driver,"device")
   if e:=os.Symlink(base,link);e!=nil{t.Fatal(e)}
   got,e:=detectCharger(root);if e!=nil||got!=base{t.Fatalf("%s %v",got,e)}
   if e:=os.Remove(link);e!=nil{t.Fatal(e)}
   if _,e:=detectCharger(root);e==nil{t.Fatal("unbound device accepted")}
   if e:=os.Symlink(driver,filepath.Join(base,"driver"));e!=nil{t.Fatal(e)}
   got,e=detectCharger(root);if e!=nil||got!=base{t.Fatalf("fallback: %s %v",got,e)}
  })
 }
}
func TestStatusOptionalFields(t *testing.T){
 d:=t.TempDir();b:=filepath.Join(d,"battery")
 if e:=os.Mkdir(b,0700);e!=nil{t.Fatal(e)}
 for k,v:=range map[string]string{"status":"Charging","current_now":"293437"}{
  if e:=os.WriteFile(filepath.Join(b,k),[]byte(v),0600);e!=nil{t.Fatal(e)}
 }
 s:=status(Hardware{d,d},Config{false,50,60})
 if s["battery_status"]!="Charging"||s["current_ua"]!=293437||s["charge_disable"]!=nil{t.Fatalf("%v",s)}
}

func TestApplySkipsUnchangedThresholds(t *testing.T){
 d:=t.TempDir();h:=Hardware{d,d}
 for k,v:=range map[string]string{"charge_start_level":"0","charge_stop_level":"100"}{if e:=os.WriteFile(filepath.Join(d,k),[]byte(v),0600);e!=nil{t.Fatal(e)}}
 if e:=h.apply(Config{false,20,30});e!=nil{t.Fatal(e)}
 for k,v:=range map[string]string{"charge_start_level":"0","charge_stop_level":"100"}{b,e:=os.ReadFile(filepath.Join(d,k));if e!=nil||string(b)!=v{t.Fatalf("unexpected rewrite of %s: %q %v",k,b,e)}}
 if e:=h.apply(Config{true,20,30});e!=nil{t.Fatal(e)}
 if e:=h.apply(Config{false,20,30});e!=nil{t.Fatal(e)}
}
