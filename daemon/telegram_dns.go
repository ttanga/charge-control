package main

import (
 "context"
 "errors"
 "net"
 "net/http"
 "os/exec"
 "runtime"
 "strings"
 "time"
)

// Android's native ping resolves through libc/netd even in a pure-Go build.
// Only use its numeric header address; ICMP replies are not required.
func pingAddress(output, host string) net.IP {
 for _, line := range strings.Split(output, "\n") {
  if !strings.HasPrefix(line, "PING "+host+"(") && !strings.HasPrefix(line, "PING "+host+" ") { continue }
  for _, field := range strings.FieldsFunc(line, func(r rune) bool { return r=='(' || r==')' || r==' ' || r=='\t' }) {
   if ip := net.ParseIP(field); ip != nil { return ip }
  }
 }
 return nil
}

func telegramTransport() *http.Transport {
 tr := http.DefaultTransport.(*http.Transport).Clone()
 if runtime.GOOS != "android" { return tr }
 dialer := &net.Dialer{Timeout: 10*time.Second, KeepAlive: 30*time.Second}
 tr.DialContext = func(ctx context.Context, network, address string) (net.Conn,error) {
  host, port, err := net.SplitHostPort(address)
  if err != nil || host != "api.telegram.org" { return dialer.DialContext(ctx,network,address) }
  // Resolve anew on each connection; no static DNS server or cached IP.
  for _, command := range []string{"/system/bin/ping","/system/bin/ping6"} {
   probe, cancel := context.WithTimeout(ctx, 4*time.Second)
   output, _ := exec.CommandContext(probe,command,"-n","-c","1","-W","1",host).CombinedOutput()
   cancel()
   if ip := pingAddress(string(output),host); ip != nil {
    conn, e := dialer.DialContext(ctx,network,net.JoinHostPort(ip.String(),port))
    if e == nil { return conn,nil }; err=e
   }
  }
  if err != nil { return nil,err }
  if ctx.Err()!=nil { return nil,ctx.Err() }
  return nil,&net.DNSError{Err:errors.New("Android system lookup returned no address").Error(),Name:host}
 }
 return tr
}
