package main

import (
 "bytes"
 "encoding/json"
 "errors"
 "fmt"
 "io"
 "net/http"
 "os"
 "path/filepath"
 "regexp"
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
var tgHTTP=&http.Client{Timeout:35*time.Second,CheckRedirect:func(*http.Request,[]*http.Request)error{return http.ErrUseLastResponse}}
func telegramCall(t TelegramConfig,method string,payload any,out any)error{
 b,e:=json.Marshal(payload);if e!=nil{return e}
 r,e:=tgHTTP.Post("https://api.telegram.org/bot"+t.Token+"/"+method,"application/json",bytes.NewReader(b));if e!=nil{return errors.New("Telegram network request failed")};defer r.Body.Close()
 var envelope struct{OK bool `json:"ok"`;Result json.RawMessage `json:"result"`}
 if e=json.NewDecoder(io.LimitReader(r.Body,1024*1024)).Decode(&envelope);e!=nil||!envelope.OK||r.StatusCode!=200{return errors.New("Telegram API request failed")}
 if out!=nil{return json.Unmarshal(envelope.Result,out)};return nil
}
func sendTelegram(t TelegramConfig,msg string)error{return telegramCall(t,"sendMessage",map[string]any{"chat_id":t.ChatID,"text":msg},nil)}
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
 for{select{case <-done:return;case <-ticker.C:
 t:=loadTelegram(a.w.dir);if !t.Enabled||t.validate()!=nil{continue};flushTelegram(t)
 }}
}
func telegramTest(t TelegramConfig)error{
 if !tokenPattern.MatchString(t.Token)||t.ChatID<=0{return errors.New("valid bot token and private chat ID required")}
 return sendTelegram(t,fmt.Sprintf("Charge Control %s: connection test",version))
}
