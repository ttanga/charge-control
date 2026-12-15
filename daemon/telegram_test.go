package main
import("encoding/json";"testing")
func TestTelegramAuthorization(t *testing.T){
 c:=TelegramConfig{Enabled:true,Control:true,ChatID:42}
 for _,v:=range []struct{raw string;want bool}{
 {`{"message":{"chat":{"id":42,"type":"private"},"from":{"id":42}}}`,true},
 {`{"message":{"chat":{"id":42,"type":"group"},"from":{"id":42}}}`,false},
 {`{"message":{"chat":{"id":42,"type":"private"},"from":{"id":43}}}`,false},
 {`{"message":{"chat":{"id":43,"type":"private"},"from":{"id":43}}}`,false},
 {`{"message":{"chat":{"id":42,"type":"private"},"from":{"id":42,"is_bot":true}}}`,false},
 {`{}`,false},
 }{var u telegramUpdate;if e:=json.Unmarshal([]byte(v.raw),&u);e!=nil{t.Fatal(e)};if authorized(c,u)!=v.want{t.Errorf("authorization mismatch: %s",v.raw)}}
}
