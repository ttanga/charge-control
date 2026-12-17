package main

import (
 "bufio"
 "encoding/json"
 "errors"
 "fmt"
 "io"
 "net"
 "os"
 "path/filepath"
 "strconv"
 "sync"
 "syscall"
 "time"
)
const socketName="@dev.ttanga.chargecontrol.v1"
type Request struct {
 Method string `json:"method"`
 Telegram TelegramConfig `json:"telegram,omitempty"`
 Start int `json:"start,omitempty"`
 Stop int `json:"stop,omitempty"`
}
type Response struct {
 OK bool `json:"ok"`
 Data any `json:"data,omitempty"`
 Error string `json:"error,omitempty"`
}
type API struct{
 listener *net.UnixListener
 mu sync.Mutex
 w *watchdog
 uid int
}
func allowed(peer uint32,uid int)bool{return peer==0||(uid>=10000&&uint32(uid)==peer)}
func peerUID(c *net.UnixConn)(uint32,error){
 raw,e:=c.SyscallConn();if e!=nil{return 0,e}
 var cred *syscall.Ucred;var inner error
 e=raw.Control(func(fd uintptr){cred,inner=syscall.GetsockoptUcred(int(fd),syscall.SOL_SOCKET,syscall.SO_PEERCRED)})
 if e!=nil{return 0,e};if inner!=nil{return 0,inner};if cred==nil{return 0,errors.New("missing peer credentials")};return cred.Uid,nil
}
func startAPI(w *watchdog,uid int)(*API,error){
 l,e:=net.ListenUnix("unix",&net.UnixAddr{Name:socketName,Net:"unix"});if e!=nil{return nil,e}
 a:=&API{listener:l,w:w,uid:uid};go a.serve();return a,nil
}
func(a *API)Close(){a.listener.Close()}
func(a *API)serve(){
 slots:=make(chan struct{},8)
 for{c,e:=a.listener.AcceptUnix();if e!=nil{return}
 select{case slots<-struct{}{}:go func(){defer func(){<-slots}();a.handle(c)}();default:c.Close()}
 }
}
func(a *API)handle(c *net.UnixConn){
 defer c.Close();c.SetDeadline(time.Now().Add(5*time.Second))
 uid,e:=peerUID(c);if e!=nil||!allowed(uid,a.uid){return}
 r:=bufio.NewReaderSize(c,4096);line,e:=r.ReadSlice('\n');if e!=nil{return}
 var req Request;if e=json.Unmarshal(line,&req);e!=nil{json.NewEncoder(c).Encode(Response{Error:"invalid request"});return}
 if req.Method=="test_telegram"{
 c.SetDeadline(time.Now().Add(40*time.Second))
 t:=loadTelegram(a.w.dir);if e:=telegramTest(t);e!=nil{json.NewEncoder(c).Encode(Response{Error:e.Error()})}else{json.NewEncoder(c).Encode(Response{OK:true,Data:map[string]any{"sent":true}})};return
 }
 a.mu.Lock();resp:=a.dispatch(req);a.mu.Unlock()
 json.NewEncoder(c).Encode(resp)
}
func(a *API)dispatch(req Request)Response{
 w:=a.w;c:=w.c
 fail:=func(e error)Response{return Response{Error:e.Error()}}
 switch req.Method{
 case "get_telegram":return Response{OK:true,Data:telegramPublic(loadTelegram(w.dir))}
 case "set_telegram":
 t:=req.Telegram;if t.Token==""{t.Token=loadTelegram(w.dir).Token};if e:=t.validate();e!=nil{return fail(e)};if e:=saveTelegram(w.dir,t);e!=nil{return fail(e)};return Response{OK:true,Data:telegramPublic(t)}
 case "version":return Response{OK:true,Data:map[string]any{"version":version,"api_version":1,"build_id":buildID()}}
 case "status":return Response{OK:true,Data:status(w.h,c)}
 case "get_config":return Response{OK:true,Data:c}
 case "get_logs":
 var logs string
 for _,name:=range []string{"events.log.1","events.log"}{
 f,e:=os.Open(filepath.Join(w.dir,name));if os.IsNotExist(e){continue};if e!=nil{return fail(e)}
 b,e:=io.ReadAll(io.LimitReader(f,maxLogSize+4096));f.Close();if e!=nil{return fail(e)};logs+=string(b)
 };return Response{OK:true,Data:logs}
 case "set_limits":c.Start=req.Start;c.Stop=req.Stop
 case "enable":c.Enabled=true
 case "disable":c.Enabled=false
 default:return fail(errors.New("unknown method"))
 }
 if e:=c.validate();e!=nil{return fail(e)}
 if e:=save(w.dir,c);e!=nil{return fail(e)}
 w.c=c
 event(w.dir,fmt.Sprintf("configuration changed: enabled=%t limits=%d-%d",c.Enabled,c.Start,c.Stop))
 if req.Method!="set_limits"||c.Enabled{if e:=w.h.apply(c);e!=nil{return fail(e)}}
 return Response{OK:true,Data:status(w.h,c)}
}
func liveCLI(args []string)(bool,error){
 req:=Request{Method:args[0]}
 switch args[0]{
 case "set":
 if len(args)!=3{return true,errors.New("expected START STOP")}
 var e error;req.Start,e=strconv.Atoi(args[1]);if e!=nil{return true,e};req.Stop,e=strconv.Atoi(args[2]);if e!=nil{return true,e};req.Method="set_limits"
 case "version","status","enable","disable","get_config","get_logs":
 if len(args)!=1{return true,errors.New("unexpected arguments")}
 default:return false,nil
 }
 c,e:=net.DialTimeout("unix",socketName,2*time.Second);if e!=nil{return false,nil};defer c.Close()
 c.SetDeadline(time.Now().Add(5*time.Second))
 if uid,e:=peerUID(c.(*net.UnixConn));e!=nil||uid!=0{return true,errors.New("untrusted daemon peer")}
 if e=json.NewEncoder(c).Encode(req);e!=nil{return true,e}
 var resp Response;if e=json.NewDecoder(io.LimitReader(c,1024*1024)).Decode(&resp);e!=nil{return true,e}
 if !resp.OK{return true,errors.New(resp.Error)}
 return true,json.NewEncoder(os.Stdout).Encode(resp.Data)
}
