package main

import (
	"encoding/json"
	"testing"
)

func parse(t *testing.T, s string) map[string]json.RawMessage {
	var m map[string]json.RawMessage
	if err := json.Unmarshal([]byte(s), &m); err != nil {
		t.Fatal(err)
	}
	return m
}

func card(t *testing.T, out map[string]any) map[string]any {
	n := out["notification"].(map[string]any)
	return n["card"].(map[string]any)
}

var named = hints{Accounts: map[string]string{"home": "Home mail"}}

func TestCountOnlyCardNamesAccountFromHints(t *testing.T) {
	for _, in := range []string{
		`{"v":1,"kind":"mail-count","account":"home","count":3,"folder":"INBOX"}`,
		`{"message":{"v":1,"kind":"mail-count","account":"home","count":3}}`,
	} {
		c := card(t, build(parse(t, in), named))
		if c["body"] != "3 new messages in Home mail" || c["summary"] != "Mail" {
			t.Fatalf("card = %v", c)
		}
	}
}

func TestSingularAndUnknownAccount(t *testing.T) {
	c := card(t, build(parse(t, `{"kind":"mail-count","account":"x","count":1}`), hints{}))
	if c["body"] != "1 new message" {
		t.Fatalf("card = %v", c)
	}
}

func TestContentShownWhenRelaySentIt(t *testing.T) {
	c := card(t, build(parse(t, `{"kind":"mail-count","account":"home","count":2,"from":"Ann","subject":"Lunch?"}`), named))
	if c["summary"] != "Ann" || c["body"] != "Lunch?\n2 new messages in Home mail" {
		t.Fatalf("card = %v", c)
	}
}

func TestUnusablePayloadShowsNothing(t *testing.T) {
	for _, in := range []string{`{}`, `{"kind":"other","count":4}`, `{"kind":"mail-count","count":0}`, `{"message":"text"}`} {
		out := build(parse(t, in), named)
		if len(out["notification"].(map[string]any)) != 0 {
			t.Fatalf("%s produced %v", in, out)
		}
	}
}

func TestOutputIsValidJSONWithLaunchAction(t *testing.T) {
	raw, err := json.Marshal(build(parse(t, `{"kind":"mail-count","account":"home","count":2}`), named))
	if err != nil {
		t.Fatal(err)
	}
	var back map[string]any
	if json.Unmarshal(raw, &back) != nil {
		t.Fatal("invalid json")
	}
	c := card(t, back)
	if c["actions"].([]any)[0] != "appid://mail-demo.thomasredstone/mail-demo/current-user-version" {
		t.Fatalf("actions = %v", c["actions"])
	}
}
