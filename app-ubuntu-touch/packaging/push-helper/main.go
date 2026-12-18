// mail-demo-push-helper is the click's push hook: lomiri-push-service runs it
// as `helper <in> <out>` with a 5 second budget and no network. It reads the
// payload sent by the ut-mail-push relay and writes one notification card.
//
// Payload (from the relay): {"v":1,"kind":"mail-count","account":"home",
// "count":3,"folder":"INBOX"} and, only for an account opted into content,
// "from" and "subject". The account's display name comes from the hints file
// the app keeps, so the push service never sees it.
package main

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
)

const (
	pkg   = "mail-demo.thomasredstone"
	appID = "mail-demo.thomasredstone_mail-demo"
)

type payload struct {
	V       int    `json:"v"`
	Kind    string `json:"kind"`
	Account string `json:"account"`
	Count   int    `json:"count"`
	From    string `json:"from"`
	Subject string `json:"subject"`
}

type hints struct {
	// Accounts maps the relay's account id to the name shown to the user.
	Accounts map[string]string `json:"accounts"`
}

// find locates the payload: lomiri-push-service may hand it over as the whole
// document or under "message".
func find(in map[string]json.RawMessage) (payload, bool) {
	try := func(raw json.RawMessage) (payload, bool) {
		var p payload
		if json.Unmarshal(raw, &p) != nil || p.Kind != "mail-count" {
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

func plural(n int) string {
	if n == 1 {
		return "1 new message"
	}
	return fmt.Sprintf("%d new messages", n)
}

// build returns the output document. An unusable payload yields an empty
// notification, which shows nothing.
func build(in map[string]json.RawMessage, h hints) map[string]any {
	p, ok := find(in)
	if !ok || p.Count < 1 {
		return map[string]any{"notification": map[string]any{}}
	}
	name := h.Accounts[p.Account]
	summary := "Mail"
	body := plural(p.Count)
	if name != "" {
		body += " in " + name
	}
	if p.Subject != "" || p.From != "" {
		summary = p.From
		if summary == "" {
			summary = "Mail"
		}
		if p.Subject != "" {
			body = p.Subject + "\n" + body
		}
	}
	return map[string]any{"notification": map[string]any{
		"tag":     "mail-" + p.Account,
		"sound":   true,
		"vibrate": true,
		"card": map[string]any{
			"summary": summary,
			"body":    body,
			"popup":   true,
			"persist": true,
			"actions": []string{"appid://mail-demo.thomasredstone/mail-demo/current-user-version"},
		},
		"emblem-counter": map[string]any{"count": p.Count, "visible": true},
	}}
}

func readHints() hints {
	var h hints
	home, err := os.UserHomeDir()
	if err != nil {
		return h
	}
	raw, err := os.ReadFile(filepath.Join(home, ".local", "share", pkg, "push-hints.json"))
	if err == nil {
		_ = json.Unmarshal(raw, &h)
	}
	return h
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
	out, _ := json.Marshal(build(in, readHints()))
	if err := os.WriteFile(os.Args[2], out, 0o600); err != nil {
		os.Exit(1)
	}
}
