package main
import("os";"path/filepath";"testing")
func TestAllowed(t *testing.T){
 if !allowed(0,-1)||!allowed(10123,10123)||allowed(10124,10123)||allowed(2000,2000)||allowed(10123,-1){t.Fatal("authorization mismatch")}
}
func TestDispatch(t *testing.T){
 d:=t.TempDir();h:=Hardware{d,d}
 for k,v:=range map[string]string{"charge_start_level":"0","charge_stop_level":"100"}{if e:=os.WriteFile(filepath.Join(d,k),[]byte(v),0600);e!=nil{t.Fatal(e)}}
 w:=watchdog{h:h,c:Config{false,50,60},dir:d};a:=API{w:&w}
 if a.dispatch(Request{Method:"set_limits",Start:90,Stop:50}).OK{t.Fatal("invalid accepted")}
 if !a.dispatch(Request{Method:"enable"}).OK{t.Fatal("enable failed")}
 if !a.dispatch(Request{Method:"set_limits",Start:55,Stop:65}).OK{t.Fatal("set failed")}
 if status(h,w.c)["matches_desired"]!=true{t.Fatal("hardware mismatch")}
 if !a.dispatch(Request{Method:"disable"}).OK{t.Fatal("disable failed")}
 if a.dispatch(Request{Method:"shell"}).OK{t.Fatal("unknown accepted")}
}

func TestSetLimitsWhileDisabled(t *testing.T){
 d:=t.TempDir();h:=Hardware{d,d}
 w:=watchdog{h:h,c:Config{false,50,60},dir:d};a:=API{w:&w}
 // Missing hardware must not prevent saving limits while disabled.
 if r:=a.dispatch(Request{Method:"set_limits",Start:20,Stop:30});!r.OK{t.Fatal(r.Error)}
 if c,e:=load(d);e!=nil||c!=(Config{false,20,30}){t.Fatalf("%+v %v",c,e)}
 for k,v:=range map[string]string{"charge_start_level":"0","charge_stop_level":"100"}{if e:=os.WriteFile(filepath.Join(d,k),[]byte(v),0600);e!=nil{t.Fatal(e)}}
 if r:=a.dispatch(Request{Method:"enable"});!r.OK{t.Fatal(r.Error)}
 if status(h,w.c)["matches_desired"]!=true{t.Fatal("hardware mismatch")}
}
