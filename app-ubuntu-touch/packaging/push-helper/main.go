// mail-demo-push-helper is the click's push hook: lomiri-push-service runs it
// as `helper <in> <out>` with a 5 second budget and no network. It reads the
// payload sent by the ut-mail-push relay and writes one notification card.
//
// The relay seals everything (account, folder, count and, for accounts that
// opted in, sender and subject) so push.ubports.com only ever carries
// ciphertext. The payload is {"v":1,"kind":"mail","sealed":{"v":1,"n":..,"c":..,"t":..}}
// with base64 fields. The scheme is the one the Teams app uses (teams-ut
// push-helper, and ut-mail-push internal/seal):
//
//	ek = HMAC(pk, "enc")   mk = HMAC(pk, "mac")
//	tag = HMAC(mk, "v1" || nonce || ciphertext)           checked in constant time
//	keystream block i = HMAC(ek, nonce || u32be(i)), XORed over 32 byte chunks
//
// pk is HMAC-SHA256(deviceSecret, "ut-mail-push v1"). The app derives it and
// keeps it in push-key (64 hex characters) in its data directory, next to
// push-hints.json, so this helper never holds the secret that registers tokens.
// If the key is missing, wrong or the envelope was tampered with, the card is
// a plain "New mail": nothing from the payload is ever shown unopened.
package main

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"strings"
)

const pkg = "mail-demo.thomasredstone"

// plain is the sealed plaintext.
type plain struct {
	Account string `json:"account"`
	Folder  string `json:"folder"`
	Count   int    `json:"count"`
	From    string `json:"from"`
	Subject string `json:"subject"`
}

// envelope's byte slices are base64 in JSON.
type envelope struct {
	V int    `json:"v"`
	N []byte `json:"n"`
	C []byte `json:"c"`
	T []byte `json:"t"`
}

type payload struct {
	Kind   string          `json:"kind"`
	Sealed json.RawMessage `json:"sealed"`
}

type hints struct {
	// Accounts maps the relay's account id to the name shown to the user.
	Accounts map[string]string `json:"accounts"`
	// AppAccounts maps a relay account id to the app's account id (the same id when absent), for the tap target.
	AppAccounts map[string]string `json:"app_accounts"`
}

var errOpen = errors.New("cannot open envelope")

func mac(key []byte, parts ...[]byte) []byte {
	h := hmac.New(sha256.New, key)
	for _, p := range parts {
		h.Write(p)
	}
	return h.Sum(nil)
}

// open verifies the tag, then decrypts.
func open(pk []byte, e envelope) ([]byte, error) {
	if e.V != 1 || len(e.N) != 16 {
		return nil, errOpen
	}
	ek, mk := mac(pk, []byte("enc")), mac(pk, []byte("mac"))
	if !hmac.Equal(mac(mk, []byte("v1"), e.N, e.C), e.T) {
		return nil, errOpen
	}
	out := append([]byte(nil), e.C...)
	for i := 0; i*32 < len(out); i++ {
		var ctr [4]byte
		binary.BigEndian.PutUint32(ctr[:], uint32(i))
		ks := mac(ek, e.N, ctr[:])
		chunk := out[i*32:]
		if len(chunk) > 32 {
			chunk = chunk[:32]
		}
		for j := range chunk {
			chunk[j] ^= ks[j]
		}
	}
	return out, nil
}

// find locates the payload: lomiri-push-service may hand it over as the whole
// document or under "message".
func find(in map[string]json.RawMessage) (payload, bool) {
	try := func(raw json.RawMessage) (payload, bool) {
		var p payload
		if json.Unmarshal(raw, &p) != nil || p.Kind != "mail" {
			return p, false
		}
		return p, true
	}
	if raw, ok := in["message"]; ok {
		if p, ok := try(raw); ok {
			return p, true
		}
	}
	whole, _ := json.Marshal(in)
	return try(whole)
}

// decodeKey reads the 64 hex characters the app stores.
func decodeKey(text string) ([]byte, bool) {
	k, err := hex.DecodeString(strings.TrimSpace(text))
	return k, err == nil && len(k) == sha256.Size
}

func plural(n int) string {
	if n == 1 {
		return "1 new message"
	}
	return fmt.Sprintf("%d new messages", n)
}

var launch = []string{"appid://mail-demo.thomasredstone/mail-demo/current-user-version"}

var appAccountID = regexp.MustCompile(`^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$`)

// tapTarget opens that account's inbox through the url-dispatcher scheme the app registers; an account the app
// cannot name (or an id that is not a plain UUID) just launches the app.
func tapTarget(h hints, relayAccount string) []string {
	id := relayAccount
	if app := h.AppAccounts[relayAccount]; app != "" {
		id = app
	}
	if !appAccountID.MatchString(id) {
		return launch
	}
	return []string{"mail-demo://inbox/" + id}
}

// plainCard is what shows when the payload cannot be opened. It says nothing
// from the payload, only that mail arrived, and sets no count.
func plainCard() map[string]any {
	return map[string]any{"notification": map[string]any{
		"tag":     "mail",
		"sound":   true,
		"vibrate": true,
		"card": map[string]any{
			"summary": "Mail",
			"body":    "New mail",
			"popup":   true,
			"persist": true,
			"actions": launch,
		},
	}}
}

// build returns the output document. key is nil when the app has not stored
// one. A payload that is not ours yields an empty notification, which shows
// nothing; ours but unopenable yields the plain card.
func build(in map[string]json.RawMessage, h hints, key []byte) map[string]any {
	p, ok := find(in)
	if !ok {
		return map[string]any{"notification": map[string]any{}}
	}
	var env envelope
	if key == nil || json.Unmarshal(p.Sealed, &env) != nil {
		return plainCard()
	}
	raw, err := open(key, env)
	if err != nil {
		return plainCard()
	}
	var m plain
	if json.Unmarshal(raw, &m) != nil || m.Count < 1 {
		return plainCard()
	}
	summary := "Mail"
	body := plural(m.Count)
	if name := h.Accounts[m.Account]; name != "" {
		body += " in " + name
	}
	if m.Subject != "" || m.From != "" {
		if m.From != "" {
			summary = m.From
		}
		if m.Subject != "" {
			body = m.Subject + "\n" + body
		}
	}
	return map[string]any{"notification": map[string]any{
		"tag":     "mail-" + m.Account,
		"sound":   true,
		"vibrate": true,
		"card": map[string]any{
			"summary": summary,
			"body":    body,
			"popup":   true,
			"persist": true,
			"actions": tapTarget(h, m.Account),
		},
		"emblem-counter": map[string]any{"count": m.Count, "visible": true},
	}}
}

func dataDir() (string, bool) {
	home, err := os.UserHomeDir()
	if err != nil {
		return "", false
	}
	return filepath.Join(home, ".local", "share", pkg), true
}

func readHints(dir string) hints {
	var h hints
	if raw, err := os.ReadFile(filepath.Join(dir, "push-hints.json")); err == nil {
		_ = json.Unmarshal(raw, &h)
	}
	return h
}

func readKey(dir string) []byte {
	raw, err := os.ReadFile(filepath.Join(dir, "push-key"))
	if err != nil {
		return nil
	}
	k, ok := decodeKey(string(raw))
	if !ok {
		return nil
	}
	return k
}

func main() {
	if len(os.Args) < 3 {
		os.Exit(2)
	}
	raw, err := os.ReadFile(os.Args[1])
	if err != nil {
		os.Exit(1)
	}
	var in map[string]json.RawMessage
	_ = json.Unmarshal(raw, &in)
	var h hints
	var key []byte
	if dir, ok := dataDir(); ok {
		h, key = readHints(dir), readKey(dir)
	}
	out, _ := json.Marshal(build(in, h, key))
	if err := os.WriteFile(os.Args[2], out, 0o600); err != nil {
		os.Exit(1)
	}
}
