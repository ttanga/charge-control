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
