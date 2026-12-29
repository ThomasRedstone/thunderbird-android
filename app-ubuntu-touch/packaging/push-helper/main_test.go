package main

import (
	"crypto/rand"
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

// The fixed vector shared with the relay (ut-mail-push internal/seal) and the
// app (PushRelayRegistrarTest): secret "vector-device-secret-0123456789"
// derives vectorKey, which opens vectorEnvelope to vectorPlaintext.
const (
	vectorKey       = "2d77393ab99174556f3076a872f2aa02ae656e84a8c1efd411299f9e436ee9a1"
	vectorPlaintext = `{"account":"home","folder":"INBOX","count":3,"from":"Ann","subject":"Lunch?"}`
	vectorEnvelope  = `{"v":1,"n":"MDEyMzQ1Njc4OWFiY2RlZg==","c":"uynILUssxxIHsATLsdn7nPqN2JXYouVr7d4tCDnkx+Vc3TXxcp/D6oSGMKQ6zlSJGTR1G/wU7qA8SB8isTzs6OKjme2PLwDM/HLBhaw=","t":"Ob7ik4fy0lILu8zLCfLbosV7wKQx4WY34RwJv48OmuA="}`
)

func parse(t *testing.T, s string) map[string]json.RawMessage {
	t.Helper()
	var m map[string]json.RawMessage
	if err := json.Unmarshal([]byte(s), &m); err != nil {
		t.Fatal(err)
	}
	return m
}

func key(t *testing.T) []byte {
	t.Helper()
	k, ok := decodeKey(vectorKey + "\n")
	if !ok {
		t.Fatal("bad key")
	}
	return k
}

func note(out map[string]any) map[string]any { return out["notification"].(map[string]any) }

func card(t *testing.T, out map[string]any) map[string]any {
	t.Helper()
	c, ok := note(out)["card"].(map[string]any)
	if !ok {
		t.Fatalf("no card in %v", out)
	}
	return c
}

var named = hints{Accounts: map[string]string{"home": "Home mail"}}

func payloadJSON(env string) string { return `{"v":1,"kind":"mail","sealed":` + env + `}` }

func assertPlainCard(t *testing.T, out map[string]any) {
	t.Helper()
	c := card(t, out)
	if c["summary"] != "Mail" || c["body"] != "New mail" {
		t.Fatalf("card = %v", c)
	}
	if _, has := note(out)["emblem-counter"]; has {
		t.Fatalf("plain card must not set a count: %v", out)
	}
	if strings.Contains(mustJSON(t, out), "Lunch") || strings.Contains(mustJSON(t, out), "Ann") {
		t.Fatalf("content leaked: %v", out)
	}
}

func mustJSON(t *testing.T, v any) string {
	t.Helper()
	b, err := json.Marshal(v)
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func TestOpensTheSharedVector(t *testing.T) {
	for _, in := range []string{payloadJSON(vectorEnvelope), `{"message":` + payloadJSON(vectorEnvelope) + `}`} {
		out := build(parse(t, in), named, key(t))
		c := card(t, out)
		if c["summary"] != "Ann" || c["body"] != "Lunch?\n3 new messages in Home mail" {
			t.Fatalf("card = %v", c)
		}
		if note(out)["tag"] != "mail-home" || note(out)["emblem-counter"].(map[string]any)["count"] != 3 {
			t.Fatalf("notification = %v", note(out))
		}
	}
}

func TestCountOnlyPlaintextShowsNoSenderOrSubject(t *testing.T) {
	env := sealForTest(t, key(t), `{"account":"home","folder":"INBOX","count":1}`)
	c := card(t, build(parse(t, payloadJSON(env)), named, key(t)))
	if c["summary"] != "Mail" || c["body"] != "1 new message in Home mail" {
		t.Fatalf("card = %v", c)
	}
}

func TestWrongKeyShowsPlainCard(t *testing.T) {
	wrong := append([]byte(nil), key(t)...)
	wrong[0] ^= 1
	assertPlainCard(t, build(parse(t, payloadJSON(vectorEnvelope)), named, wrong))
}

func TestMissingKeyShowsPlainCard(t *testing.T) {
	assertPlainCard(t, build(parse(t, payloadJSON(vectorEnvelope)), named, nil))
}

func TestTamperedEnvelopeShowsPlainCard(t *testing.T) {
	for name, edit := range map[string]func(map[string]any){
		"tag":        func(e map[string]any) { e["t"] = flip(e["t"].(string)) },
		"ciphertext": func(e map[string]any) { e["c"] = flip(e["c"].(string)) },
		"nonce":      func(e map[string]any) { e["n"] = flip(e["n"].(string)) },
		"version":    func(e map[string]any) { e["v"] = 2 },
		"short nonce": func(e map[string]any) {
			e["n"] = "AAAA"
		},
	} {
		var e map[string]any
		_ = json.Unmarshal([]byte(vectorEnvelope), &e)
		edit(e)
		assertPlainCard(t, build(parse(t, payloadJSON(mustJSON(t, e))), named, key(t)))
		_ = name
	}
}

// flip changes the first base64 character to a different valid one.
func flip(s string) string {
	if s[0] == 'A' {
		return "B" + s[1:]
	}
	return "A" + s[1:]
}

func TestSealedMissingOrNotAnObjectShowsPlainCard(t *testing.T) {
	for _, in := range []string{`{"kind":"mail"}`, `{"kind":"mail","sealed":"text"}`, `{"kind":"mail","sealed":null}`, `{"kind":"mail","sealed":{}}`} {
		assertPlainCard(t, build(parse(t, in), named, key(t)))
	}
}

func TestClearFieldsInThePayloadAreNeverShown(t *testing.T) {
	in := `{"v":1,"kind":"mail","account":"home","count":9,"from":"Mallory","subject":"Hello"}`
	assertPlainCard(t, build(parse(t, in), named, key(t)))
}

func TestUnusablePayloadShowsNothing(t *testing.T) {
	for _, in := range []string{`{}`, `{"kind":"other","count":4}`, `{"message":"text"}`} {
		if out := build(parse(t, in), named, key(t)); len(note(out)) != 0 {
			t.Fatalf("%s produced %v", in, out)
		}
	}
}

func TestOpenedButEmptyCountShowsPlainCard(t *testing.T) {
	env := sealForTest(t, key(t), `{"account":"home","count":0}`)
	assertPlainCard(t, build(parse(t, payloadJSON(env)), named, key(t)))
}

func TestOutputIsValidJSONWithLaunchAction(t *testing.T) {
	for _, k := range [][]byte{key(t), nil} {
		var back map[string]any
		if err := json.Unmarshal([]byte(mustJSON(t, build(parse(t, payloadJSON(vectorEnvelope)), named, k))), &back); err != nil {
			t.Fatal(err)
		}
		c := card(t, back)
		if c["actions"].([]any)[0] != "appid://mail-demo.thomasredstone/mail-demo/current-user-version" {
			t.Fatalf("actions = %v", c["actions"])
		}
	}
}

func TestKeyFile(t *testing.T) {
	dir := t.TempDir()
	if readKey(dir) != nil {
		t.Fatal("key from nowhere")
	}
	for _, bad := range []string{"", "zz", vectorKey[:62], vectorKey + "00"} {
		os.WriteFile(filepath.Join(dir, "push-key"), []byte(bad), 0o600)
		if readKey(dir) != nil {
			t.Fatalf("accepted %q", bad)
		}
	}
	os.WriteFile(filepath.Join(dir, "push-key"), []byte(vectorKey+"\n"), 0o600)
	if k := readKey(dir); k == nil || len(k) != 32 {
		t.Fatal("good key refused")
	}
}

// sealForTest is the relay's Seal, for building envelopes with other plaintexts.
func sealForTest(t *testing.T, pk []byte, plaintext string) string {
	t.Helper()
	nonce := make([]byte, 16)
	if _, err := rand.Read(nonce); err != nil {
		t.Fatal(err)
	}
	ek, mk := mac(pk, []byte("enc")), mac(pk, []byte("mac"))
	c := []byte(plaintext)
	for i := 0; i*32 < len(c); i++ {
		ks := mac(ek, nonce, []byte{0, 0, 0, byte(i)})
		chunk := c[i*32:]
		if len(chunk) > 32 {
			chunk = chunk[:32]
		}
		for j := range chunk {
			chunk[j] ^= ks[j]
		}
	}
	return mustJSON(t, envelope{V: 1, N: nonce, C: c, T: mac(mk, []byte("v1"), nonce, c)})
}

func TestSealedCardOpensTheAccountInboxWhenTheAppNamesIt(t *testing.T) {
	const id = "0b6f2c1e-3d4a-4c7e-9a10-5e2f6d7a8b90"
	h := hints{Accounts: map[string]string{"home": "Home mail"}, AppAccounts: map[string]string{"home": id}}
	sealed := sealForTest(t, key(t), `{"account":"home","count":2}`)
	c := card(t, build(parse(t, payloadJSON(sealed)), h, key(t)))
	if got := c["actions"].([]string)[0]; got != "mail-demo://inbox/"+id {
		t.Fatalf("actions = %v", c["actions"])
	}
}

func TestUnsafeAccountIdFallsBackToLaunch(t *testing.T) {
	h := hints{AppAccounts: map[string]string{"home": "../x?y"}}
	if got := tapTarget(h, "home")[0]; got != launch[0] {
		t.Fatalf("target = %v", got)
	}
}
