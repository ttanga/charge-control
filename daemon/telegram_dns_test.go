package main
import "testing"
func TestPingAddress(t *testing.T) {
 for _, c := range []struct{out,want string}{
 {"PING api.telegram.org (149.154.166.110) 56(84) bytes of data.\n0 received","149.154.166.110"},
 {"PING api.telegram.org(2001:db8::1) 56 data bytes","2001:db8::1"},
 {"PING other.example (192.0.2.1)",""},
 {"ping: unknown host api.telegram.org",""},
 } {
 ip:=pingAddress(c.out,"api.telegram.org"); got:="";if ip!=nil {got=ip.String()};if got!=c.want {t.Errorf("got %q want %q",got,c.want)}
 }
}
