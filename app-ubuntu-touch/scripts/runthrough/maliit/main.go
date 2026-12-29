// maliitfake: a stand-in for Maliit's input-method server, for the run-through harness on the PC.
//
// The app finds Maliit like this (see MaliitKeyboard.kt): it asks the session bus for the property
// org.maliit.Server.Address.address on /org/maliit/server/address of the name org.maliit.server, then opens a
// peer-to-peer D-Bus connection to that address (no bus, no Hello). The app exports its input context
// at /com/meego/inputmethod/inputcontext and calls the server at /com/meego/inputmethod/uiserver1.
// This program does the server's half of that, on a PRIVATE session bus the harness starts:
//
//	maliitfake serve -bus ADDR -listen unix:path=SOCK -ctl CTLSOCK -log FILE
//	maliitfake ctl CTLSOCK COMMAND [ARGS]
//
// Everything the app calls is appended to the log, one line each (seq, ms, event, details). ctl commands:
// wait-connected SECS, preedit TEXT, commit TEXT, backspace, enter, area X Y W H, imhide, ping.
// It never touches a bus other than the one given with -bus.
package main

import (
	"bufio"
	"bytes"
	"crypto/rand"
	"encoding/binary"
	"encoding/hex"
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/godbus/dbus/v5"
)

const (
	serverPath  = "/com/meego/inputmethod/uiserver1"
	contextPath = "/com/meego/inputmethod/inputcontext"
	contextIf   = "com.meego.inputmethod.inputcontext1"
	serverIf    = "com.meego.inputmethod.uiserver1"

	qtKeyPress   = 6
	qtKeyRelease = 7
	qtBackspace  = 0x01000003
	qtReturn     = 0x01000004
)

type fake struct {
	mu      sync.Mutex
	log     *os.File
	seq     int
	peer    *peer
	changed chan struct{}
}

type peer struct {
	conn    net.Conn
	mu      sync.Mutex // serialises writes
	serial  uint32
	pending map[uint32]chan *dbus.Message
	pmu     sync.Mutex
}

func (f *fake) record(event, format string, a ...any) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.seq++
	fmt.Fprintf(f.log, "%d %d %s %s\n", f.seq, time.Now().UnixMilli(), event, fmt.Sprintf(format, a...))
}

func main() {
	if len(os.Args) < 2 {
		fmt.Fprintln(os.Stderr, "usage: maliitfake serve|ctl ...")
		os.Exit(2)
	}
	switch os.Args[1] {
	case "serve":
		serve(os.Args[2:])
	case "ctl":
		ctl(os.Args[2:])
	default:
		fmt.Fprintln(os.Stderr, "unknown command", os.Args[1])
		os.Exit(2)
	}
}

// ---- the property the app reads from the session bus -----------------------------------------------------------

type props struct{ address string }

func (p props) Get(iface, name string) (dbus.Variant, *dbus.Error) {
	if iface == "org.maliit.Server.Address" && name == "address" {
		return dbus.MakeVariant(p.address), nil
	}
	return dbus.Variant{}, dbus.MakeFailedError(fmt.Errorf("no property %s.%s", iface, name))
}

func serve(args []string) {
	fs := flag.NewFlagSet("serve", flag.ExitOnError)
	bus := fs.String("bus", "", "private session bus address (required)")
	listen := fs.String("listen", "", "peer address to publish, unix:path=...")
	ctlPath := fs.String("ctl", "", "control socket path")
	logPath := fs.String("log", "", "call log file")
	fs.Parse(args)
	if *bus == "" || !strings.HasPrefix(*listen, "unix:path=") || *ctlPath == "" || *logPath == "" {
		fmt.Fprintln(os.Stderr, "serve needs -bus, -listen unix:path=..., -ctl and -log")
		os.Exit(2)
	}
	lf, err := os.Create(*logPath)
	check(err)
	f := &fake{log: lf, changed: make(chan struct{}, 1)}

	conn, err := dbus.Connect(*bus)
	check(err)
	check(conn.Export(props{*listen}, "/org/maliit/server/address", "org.freedesktop.DBus.Properties"))
	rep, err := conn.RequestName("org.maliit.server", dbus.NameFlagDoNotQueue)
	check(err)
	if rep != dbus.RequestNameReplyPrimaryOwner {
		check(fmt.Errorf("org.maliit.server is already owned on that bus"))
	}

	sock := strings.TrimPrefix(*listen, "unix:path=")
	os.Remove(sock)
	l, err := net.Listen("unix", sock)
	check(err)
	go func() {
		for {
			c, err := l.Accept()
			if err != nil {
				return
			}
			go f.session(c)
		}
	}()

	os.Remove(*ctlPath)
	cl, err := net.Listen("unix", *ctlPath)
	check(err)
	f.record("ready", "address=%s", *listen)
	for {
		c, err := cl.Accept()
		if err != nil {
			return
		}
		go f.control(c)
	}
}

func check(err error) {
	if err != nil {
		fmt.Fprintln(os.Stderr, "maliitfake:", err)
		os.Exit(1)
	}
}

// ---- peer-to-peer D-Bus, server side ------------------------------------------------------------------------------

// saslServer does the server half of D-Bus authentication on an accepted socket.
func saslServer(r *bufio.Reader, w io.Writer, trace func(string)) error {
	if b, err := r.ReadByte(); err != nil || b != 0 {
		return fmt.Errorf("no leading NUL byte")
	}
	guid := make([]byte, 16)
	rand.Read(guid)
	for {
		line, err := r.ReadString('\n')
		if err != nil {
			return err
		}
		line = strings.TrimRight(line, "\r\n")
		trace(line)
		switch {
		case strings.HasPrefix(line, "AUTH EXTERNAL"):
			fmt.Fprintf(w, "OK %s\r\n", hex.EncodeToString(guid))
		case strings.HasPrefix(line, "AUTH"):
			fmt.Fprint(w, "REJECTED EXTERNAL\r\n")
		case line == "NEGOTIATE_UNIX_FD":
			fmt.Fprint(w, "AGREE_UNIX_FD\r\n") // dbus-java gives up without it; no message of ours carries a descriptor
		case line == "BEGIN":
			return nil
		case line == "CANCEL":
			fmt.Fprint(w, "REJECTED EXTERNAL\r\n")
		default:
			fmt.Fprint(w, "ERROR\r\n")
		}
	}
}

func (f *fake) session(c net.Conn) {
	r := bufio.NewReader(c)
	if err := saslServer(r, c, func(s string) { f.record("sasl", "%q", s) }); err != nil {
		f.record("auth-failed", "%v", err)
		c.Close()
		return
	}
	p := &peer{conn: c, pending: map[uint32]chan *dbus.Message{}}
	f.mu.Lock()
	f.peer = p
	f.mu.Unlock()
	select {
	case f.changed <- struct{}{}:
	default:
	}
	f.record("connect", "peer authenticated")
	for {
		msg, err := dbus.DecodeMessage(r)
		if err != nil {
			f.record("disconnect", "%v", err)
			f.mu.Lock()
			if f.peer == p {
				f.peer = nil
			}
			f.mu.Unlock()
			c.Close()
			return
		}
		f.dispatch(p, msg)
	}
}

func (f *fake) dispatch(p *peer, msg *dbus.Message) {
	switch msg.Type {
	case dbus.TypeMethodReply, dbus.TypeError:
		serial, _ := msg.Headers[dbus.FieldReplySerial].Value().(uint32)
		p.pmu.Lock()
		ch := p.pending[serial]
		p.pmu.Unlock()
		if ch != nil {
			ch <- msg
		}
	case dbus.TypeMethodCall:
		member, _ := msg.Headers[dbus.FieldMember].Value().(string)
		path, _ := msg.Headers[dbus.FieldPath].Value().(dbus.ObjectPath)
		iface, _ := msg.Headers[dbus.FieldInterface].Value().(string)
		known := path == serverPath && iface == serverIf
		if known {
			f.recordCall(member, msg.Body)
		} else {
			f.record("other-call", "%s %s.%s", path, iface, member)
		}
		if msg.Flags&dbus.FlagNoReplyExpected != 0 {
			return
		}
		reply := &dbus.Message{Type: dbus.TypeMethodReply, Headers: map[dbus.HeaderField]dbus.Variant{
			dbus.FieldReplySerial: dbus.MakeVariant(msg.Serial()),
		}}
		if !known && iface != "org.freedesktop.DBus.Peer" {
			reply.Type = dbus.TypeError
			reply.Headers[dbus.FieldErrorName] = dbus.MakeVariant("org.freedesktop.DBus.Error.UnknownMethod")
		}
		p.send(reply, nil)
	}
}

func (f *fake) recordCall(member string, body []interface{}) {
	switch member {
	case "updateWidgetInformation":
		st, _ := body[0].(map[string]dbus.Variant)
		changed, _ := body[1].(bool)
		f.record(member, "hiddenText=%v focusState=%v predictionEnabled=%v focusChanged=%v",
			st["hiddenText"].Value(), st["focusState"].Value(), st["predictionEnabled"].Value(), changed)
	default:
		f.record(member, "")
	}
}

func (p *peer) send(m *dbus.Message, wait chan *dbus.Message) error {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.serial++
	if wait != nil {
		p.pmu.Lock()
		p.pending[p.serial] = wait
		p.pmu.Unlock()
	}
	var buf bytes.Buffer
	if err := m.EncodeTo(&buf, binary.LittleEndian); err != nil {
		return err
	}
	// the message serial is not settable through the library; it sits at bytes 8..12 of the fixed header
	b := buf.Bytes()
	binary.LittleEndian.PutUint32(b[8:12], p.serial)
	_, err := p.conn.Write(b)
	return err
}

// call sends a method call to the app's input context and waits for its reply.
func (f *fake) call(member, sig string, args ...interface{}) error {
	f.mu.Lock()
	p := f.peer
	f.mu.Unlock()
	if p == nil {
		return fmt.Errorf("the app is not connected")
	}
	m := &dbus.Message{Type: dbus.TypeMethodCall, Headers: map[dbus.HeaderField]dbus.Variant{
		dbus.FieldPath:      dbus.MakeVariant(dbus.ObjectPath(contextPath)),
		dbus.FieldInterface: dbus.MakeVariant(contextIf),
		dbus.FieldMember:    dbus.MakeVariant(member),
	}, Body: args}
	if sig != "" {
		m.Headers[dbus.FieldSignature] = dbus.MakeVariant(dbus.ParseSignatureMust(sig))
	}
	ch := make(chan *dbus.Message, 1)
	if err := p.send(m, ch); err != nil {
		return err
	}
	select {
	case rep := <-ch:
		if rep.Type == dbus.TypeError {
			return fmt.Errorf("the app answered with an error: %v", rep.Headers[dbus.FieldErrorName].Value())
		}
		return nil
	case <-time.After(5 * time.Second):
		return fmt.Errorf("the app did not answer %s", member)
	}
}

type format struct{ A, B, C int32 }

func (f *fake) preedit(text string) error {
	f.record("send-preedit", "%q", text)
	return f.call("updatePreedit", "sa(iii)iii", text, []format{}, int32(0), int32(0), int32(len([]rune(text))))
}

func (f *fake) commit(text string) error {
	f.record("send-commit", "%q", text)
	return f.call("commitString", "siii", text, int32(0), int32(0), int32(0))
}

func (f *fake) key(code int32) error {
	for _, t := range []int32{qtKeyPress, qtKeyRelease} {
		if err := f.call("keyEvent", "iiisbiy", t, code, int32(0), "", false, int32(1), byte(0)); err != nil {
			return err
		}
	}
	return nil
}

// ---- control socket --------------------------------------------------------------------------------------------------

func (f *fake) control(c net.Conn) {
	defer c.Close()
	line, err := bufio.NewReader(c).ReadString('\n')
	if err != nil {
		return
	}
	line = strings.TrimRight(line, "\r\n")
	cmd, rest, _ := strings.Cut(line, " ")
	var res error
	switch cmd {
	case "ping":
	case "wait-connected":
		secs, _ := strconv.Atoi(rest)
		deadline := time.Now().Add(time.Duration(secs) * time.Second)
		for {
			f.mu.Lock()
			up := f.peer != nil
			f.mu.Unlock()
			if up {
				break
			}
			if time.Now().After(deadline) {
				res = fmt.Errorf("the app did not connect")
				break
			}
			time.Sleep(100 * time.Millisecond)
		}
	case "preedit":
		res = f.preedit(rest)
	case "commit":
		res = f.commit(rest)
	case "backspace":
		f.record("send-key", "backspace")
		res = f.key(qtBackspace)
	case "enter":
		f.record("send-key", "enter")
		res = f.key(qtReturn)
	case "area":
		var x, y, w, h int32
		fmt.Sscan(rest, &x, &y, &w, &h)
		f.record("send-area", "%d %d %d %d", x, y, w, h)
		res = f.call("updateInputMethodArea", "iiii", x, y, w, h)
	case "imhide":
		f.record("send-imhide", "")
		res = f.call("notifyImInitiatedHiding", "")
	default:
		res = fmt.Errorf("unknown command %q", cmd)
	}
	if res != nil {
		fmt.Fprintf(c, "err %v\n", res)
		return
	}
	fmt.Fprintln(c, "ok")
}

func ctl(args []string) {
	if len(args) < 2 {
		fmt.Fprintln(os.Stderr, "usage: maliitfake ctl CTLSOCK COMMAND [ARGS]")
		os.Exit(2)
	}
	c, err := net.DialTimeout("unix", args[0], 3*time.Second)
	check(err)
	defer c.Close()
	c.SetDeadline(time.Now().Add(60 * time.Second))
	fmt.Fprintln(c, strings.Join(args[1:], " "))
	out, _ := io.ReadAll(c)
	fmt.Print(string(out))
	if !strings.HasPrefix(string(out), "ok") {
		os.Exit(1)
	}
}
