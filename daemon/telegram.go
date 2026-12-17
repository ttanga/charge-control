package main

import (
 "bytes"
 "encoding/json"
 "errors"
 "fmt"
 "io"
 "net/http"
 "net"
 "crypto/x509"
 "os"
 "os/exec"
 "context"
 "path/filepath"
 "regexp"
 "strconv"
 "strings"
 "sync"
 "time"
)
type TelegramConfig struct {
 Token string `json:"token,omitempty"`
 ChatID int64 `json:"chat_id"`
 Enabled bool `json:"enabled"`
 Notifications bool `json:"notifications"`
 Control bool `json:"control"`
}
var tokenPattern=regexp.MustCompile(`^[0-9]+:[A-Za-z0-9_-]+$`)
func(t TelegramConfig)validate()error{
 if t.Enabled && (!tokenPattern.MatchString(t.Token)||t.ChatID<=0){return errors.New("valid bot token and private chat ID required")}
 return nil
}
func loadTelegram(dir string)TelegramConfig{
 var t TelegramConfig;b,e:=os.ReadFile(filepath.Join(dir,"telegram.json"));if e==nil{if json.Unmarshal(b,&t)!=nil{return TelegramConfig{}}};return t
}
func saveTelegram(dir string,t TelegramConfig)error{
 b,e:=json.Marshal(t);if e!=nil{return e};f,e:=os.CreateTemp(dir,".telegram-");if e!=nil{return e};defer os.Remove(f.Name());defer f.Close()
 if _,e=f.Write(b);e!=nil{return e};if e=f.Sync();e!=nil{return e};if e=f.Close();e!=nil{return e};return os.Rename(f.Name(),filepath.Join(dir,"telegram.json"))
}
func telegramPublic(t TelegramConfig)map[string]any{return map[string]any{"configured":t.Token!="","chat_id":t.ChatID,"enabled":t.Enabled,"notifications":t.Notifications,"control":t.Control}}
// Telegram traffic is sparse. Fresh sockets avoid retaining connections
// bound to a previous Android network after Wi-Fi/mobile handover.
var tgTransport=&http.Transport{
 DialContext: (&net.Dialer{Timeout:5*time.Second,KeepAlive:-1}).DialContext,
 DisableKeepAlives:true,
 TLSHandshakeTimeout:5*time.Second,
 ResponseHeaderTimeout:25*time.Second,
}
var tgHTTP=&http.Client{Transport:tgTransport,Timeout:35*time.Second,CheckRedirect:func(*http.Request,[]*http.Request)error{return http.ErrUseLastResponse}}
var tgHealth struct{
 sync.Mutex
 failures map[string]string
}
func telegramHealth(method string, err error){
 tgHealth.Lock();defer tgHealth.Unlock()
 if tgHealth.failures==nil{tgHealth.failures=make(map[string]string)}
 old:=tgHealth.failures[method]
 if err==nil{
  if old!=""{fmt.Fprintf(os.Stderr,"%s Telegram %s recovered\n",time.Now().UTC().Format(time.RFC3339),method);delete(tgHealth.failures,method)}
  return
 }
 if old!=err.Error(){fmt.Fprintf(os.Stderr,"%s Telegram %s: %s\n",time.Now().UTC().Format(time.RFC3339),method,err.Error());tgHealth.failures[method]=err.Error()}
}

func telegramCall(t TelegramConfig,method string,payload any,out any)(err error){
 defer func(){if err!=nil{tgTransport.CloseIdleConnections()};telegramHealth(method,err)}()
 b,e:=json.Marshal(payload);if e!=nil{return e}
 r,e:=tgHTTP.Post("https://api.telegram.org/bot"+t.Token+"/"+method,"application/json",bytes.NewReader(b));if e!=nil{var dns *net.DNSError; var cert x509.UnknownAuthorityError; var host x509.HostnameError; var invalid x509.CertificateInvalidError; var ne net.Error; switch {case errors.As(e,&dns):return errors.New("Telegram DNS resolution failed");case errors.As(e,&cert)||errors.As(e,&host)||errors.As(e,&invalid):return errors.New("Telegram TLS certificate verification failed");case errors.As(e,&ne)&&ne.Timeout():return errors.New("Telegram network timeout");default:return errors.New("Telegram HTTPS connection failed")}};defer r.Body.Close()
 var envelope struct{OK bool `json:"ok"`;Result json.RawMessage `json:"result"`}
 if e=json.NewDecoder(io.LimitReader(r.Body,1024*1024)).Decode(&envelope);e!=nil||!envelope.OK||r.StatusCode!=200{return fmt.Errorf("Telegram API request failed (HTTP %d)",r.StatusCode)}
 if out!=nil{if json.Unmarshal(envelope.Result,out)!=nil{return errors.New("Telegram invalid response")}};return nil
}
var modelOnce sync.Once
var telegramModel string
func deviceModel()string{
 modelOnce.Do(func(){
  ctx,cancel:=context.WithTimeout(context.Background(),2*time.Second);defer cancel()
  b,e:=exec.CommandContext(ctx,"/system/bin/getprop","ro.product.model").Output()
  if e==nil{telegramModel=strings.Join(strings.Fields(string(b))," ")}
  if telegramModel==""||strings.EqualFold(telegramModel,"unknown"){telegramModel="Unknown device"}
  r:=[]rune(telegramModel);if len(r)>100{telegramModel=string(r[:100])}
 })
 return telegramModel
}
func telegramMessage(model,msg string)string{return "["+model+"]\n"+msg}
func sendTelegram(t TelegramConfig,msg string)error{return telegramCall(t,"sendMessage",map[string]any{"chat_id":t.ChatID,"text":telegramMessage(deviceModel(),msg)},nil)}
type tgEvent struct{ config TelegramConfig; message string }
var tgQueue struct{sync.Mutex; items []tgEvent}
func queueTelegramEvent(dir,msg string){
 if strings.HasPrefix(msg,"configuration changed:"){return}
 t:=loadTelegram(dir);if !t.Enabled||!t.Notifications||t.validate()!=nil{return}
 tgQueue.Lock();defer tgQueue.Unlock()
 if len(tgQueue.items)>=64{tgQueue.items=tgQueue.items[1:]}
 tgQueue.items=append(tgQueue.items,tgEvent{t,msg})
}
func flushTelegram(t TelegramConfig){
 for{
 tgQueue.Lock();if len(tgQueue.items)==0{tgQueue.Unlock();return};item:=tgQueue.items[0];tgQueue.Unlock()
 if item.config==t && t.Enabled && t.Notifications {if sendTelegram(t,item.message)!=nil{return}}
 tgQueue.Lock();if len(tgQueue.items)>0&&tgQueue.items[0]==item{tgQueue.items=tgQueue.items[1:]};tgQueue.Unlock()
 }
}
func(a *API)telegramLoop(done <-chan struct{}){
 ticker:=time.NewTicker(5*time.Second);defer ticker.Stop()
 go a.pollTelegram(done)
 for{select{case <-done:return;case <-ticker.C:
 t:=loadTelegram(a.w.dir);if !t.Enabled||t.validate()!=nil{continue};flushTelegram(t)
 }}
}
func telegramTest(t TelegramConfig)error{
 if !tokenPattern.MatchString(t.Token)||t.ChatID<=0{return errors.New("valid bot token and private chat ID required")}
 return sendTelegram(t,fmt.Sprintf("Charge Control %s: connection test",version))
}

type telegramUpdate struct{
 ID int64 `json:"update_id"`
 Message *struct{
 Text string `json:"text"`
 Date int64 `json:"date"`
 Chat struct{ID int64 `json:"id"`; Type string `json:"type"`} `json:"chat"`
 From struct{ID int64 `json:"id"`; Bot bool `json:"is_bot"`} `json:"from"`
 } `json:"message"`
}
func authorized(t TelegramConfig,u telegramUpdate)bool{
 m:=u.Message
 return t.Enabled&&t.Control&&t.ChatID>0&&m!=nil&&m.Chat.Type=="private"&&m.Chat.ID==t.ChatID&&m.From.ID==t.ChatID&&!m.From.Bot
}
func(a *API)pollTelegram(done <-chan struct{}){
 var previous TelegramConfig
 var offset int64
 var since int64
 for{
 select{case <-done:return;default:}
 t:=loadTelegram(a.w.dir)
 if !t.Enabled||!t.Control||t.validate()!=nil{previous=TelegramConfig{};select{case <-done:return;case <-time.After(5*time.Second):};continue}
 if t!=previous{offset=0;since=time.Now().Unix();previous=t}
 var updates []telegramUpdate
 if e:=telegramCall(t,"getUpdates",map[string]any{"offset":offset,"timeout":15,"allowed_updates":[]string{"message"}},&updates);e!=nil{select{case <-done:return;case <-time.After(5*time.Second):};continue}
 for _,u:=range updates{
 if u.ID>=offset{offset=u.ID+1}
 a.mu.Lock()
 current:=loadTelegram(a.w.dir)
 if current!=t||!authorized(current,u)||u.Message.Date<=since{a.mu.Unlock();continue}
 reply:=a.telegramCommand(u.Message.Text)
 a.mu.Unlock()
 if loadTelegram(a.w.dir)==t&&reply!=""{_ = sendTelegram(t,reply)}
 }
 }
}
// Caller holds API mutex; same dispatch as local UI.
func(a *API)telegramCommand(text string)string{
 f:=strings.Fields(text);if len(f)==0{return ""}
 req:=Request{}
 switch f[0]{
 case "/start","/help":return "/status — battery and service status\n/limits — current limits\n/limits 50 60 — set limits\n/enable — enable charge control\n/disable — restore stock charging\n/log — recent events\n/help — commands"
 case "/status":req.Method="status"
 case "/limits":
 if len(f)==1{req.Method="get_config"}else if len(f)==3{
 x,e:=strconv.Atoi(f[1]);y,e2:=strconv.Atoi(f[2]);if e!=nil||e2!=nil||x<10||y>95||x>=y{return "Expected 10 <= start < stop <= 95"}
 req.Method="set_limits";req.Start=x;req.Stop=y
 }else{return "Usage: /limits 50 60"}
 case "/enable":req.Method="enable"
 case "/disable":req.Method="disable"
 case "/log":req.Method="get_logs"
 default:return "Unknown command. Use /help."
 }
 if f[0]!="/limits"&&len(f)!=1{return "Unexpected arguments"}
 r:=a.dispatch(req);if !r.OK{return "Error: "+r.Error}
 if req.Method=="get_logs"{s,_:=r.Data.(string);if s==""{return "No events"};rr:=[]rune(s);if len(rr)>3500{s=string(rr[len(rr)-3500:])};return s}
 if req.Method=="get_config"{c:=a.w.c;return fmt.Sprintf("Charge control: %t\nSaved limits: %d–%d%%",c.Enabled,c.Start,c.Stop)}
 c:=a.w.c;s:=status(a.w.h,c)
 return fmt.Sprintf("Charge control: %t\nSaved limits: %d–%d%%\nActual limits: %v–%v%%\nBattery: %v%%\nUSB present: %v\nCurrent: %v µA\nMatches desired: %v",c.Enabled,c.Start,c.Stop,s["start"],s["stop"],s["soc"],s["usb_present"],s["current_ua"],s["matches_desired"])
}
