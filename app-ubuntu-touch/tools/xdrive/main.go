// xdrive: a guarded X11 (XTEST) driver for the Ubuntu Touch run-through harness.
//
// Every action is checked first, in the same process that performs it:
//   - /proc/<pid>/cmdline must contain the -need string (the run-through instance's own data directory),
//   - the target is the largest mapped window whose _NET_WM_PID is <pid>,
//   - key events additionally require the X input focus to be inside that window.
//
// If any check fails nothing is sent and the exit status is 3. Usage:
//
//	xdrive -pid P -need rt-mail <command> [args]     one command
//	xdrive -pid P -need rt-mail run < script         one command per line (the guard runs before each)
//
// Commands: status, hash, pixel X Y, click X Y, dclick X Y, down X Y, up X Y, move X Y, drag X1 Y1 X2 Y2, scroll N,
// type TEXT, key NAME[+NAME...] ..., shot FILE.png, sleep MS, settle MS, expect-painted, wmstate 1|3, takefocus.
// X and Y are window-relative pixels, or fractions of the window size when written with a decimal point.
package main

import (
	"bufio"
	"bytes"
	"crypto/sha256"
	"flag"
	"fmt"
	"image"
	"image/png"
	"os"
	"strconv"
	"strings"
	"time"

	"github.com/jezek/xgb"
	"github.com/jezek/xgb/xproto"
	"github.com/jezek/xgb/xtest"
)

const exitGuard = 3

type driver struct {
	c      *xgb.Conn
	root   xproto.Window
	pid    int
	need   string
	win    xproto.Window
	keymap map[xproto.Keysym][2]int
	scale  float64 // pixels per dp for integer coordinates
}

func fail(code int, format string, a ...any) {
	fmt.Fprintf(os.Stderr, format+"\n", a...)
	os.Exit(code)
}

func (d *driver) atom(name string) xproto.Atom {
	r, err := xproto.InternAtom(d.c, true, uint16(len(name)), name).Reply()
	if err != nil {
		return 0
	}
	return r.Atom
}

func (d *driver) windowPid(w xproto.Window) int {
	r, err := xproto.GetProperty(d.c, false, w, d.atom("_NET_WM_PID"), xproto.AtomCardinal, 0, 1).Reply()
	if err != nil || r.ValueLen == 0 {
		return 0
	}
	return int(xgb.Get32(r.Value))
}

func (d *driver) walk(w xproto.Window, f func(xproto.Window)) {
	f(w)
	r, err := xproto.QueryTree(d.c, w).Reply()
	if err != nil {
		return
	}
	for _, ch := range r.Children {
		d.walk(ch, f)
	}
}

func (d *driver) geometry(w xproto.Window) (int16, int16, int, int, bool) {
	g, err := xproto.GetGeometry(d.c, xproto.Drawable(w)).Reply()
	if err != nil {
		return 0, 0, 0, 0, false
	}
	t, err := xproto.TranslateCoordinates(d.c, w, d.root, 0, 0).Reply()
	if err != nil {
		return 0, 0, 0, 0, false
	}
	return t.DstX, t.DstY, int(g.Width), int(g.Height), true
}

// guard re-checks the instance and returns its window; it exits with exitGuard if anything is off.
func (d *driver) guard() xproto.Window {
	cmd, err := os.ReadFile(fmt.Sprintf("/proc/%d/cmdline", d.pid))
	if err != nil || !bytes.Contains(cmd, []byte(d.need)) {
		fail(exitGuard, "guard: pid %d is not running or its command line lacks %q; not acting", d.pid, d.need)
	}
	var best xproto.Window
	bestArea := -1
	d.walk(d.root, func(w xproto.Window) {
		if d.windowPid(w) != d.pid {
			return
		}
		a, err := xproto.GetWindowAttributes(d.c, w).Reply()
		if err != nil || a.MapState != xproto.MapStateViewable {
			return
		}
		if _, _, wd, ht, ok := d.geometry(w); ok && wd*ht > bestArea {
			best, bestArea = w, wd*ht
		}
	})
	if bestArea < 0 || d.windowPid(best) != d.pid {
		fail(exitGuard, "guard: no mapped window of pid %d; not acting", d.pid)
	}
	d.win = best
	return best
}

// guardFocus additionally requires the X input focus to sit inside the instance's window.
func (d *driver) guardFocus() {
	w := d.guard()
	f, err := xproto.GetInputFocus(d.c).Reply()
	if err != nil {
		fail(exitGuard, "guard: cannot read input focus; not typing")
	}
	for cur := f.Focus; cur != 0 && cur != d.root; {
		if cur == w || d.windowPid(cur) == d.pid {
			return
		}
		t, err := xproto.QueryTree(d.c, cur).Reply()
		if err != nil {
			break
		}
		cur = t.Parent
	}
	fail(exitGuard, "guard: input focus is not in the run-through window; not typing")
}

func (d *driver) coord(s string, size int) int {
	if strings.Contains(s, ".") {
		f, err := strconv.ParseFloat(s, 64)
		if err != nil {
			fail(2, "bad coordinate %q", s)
		}
		return int(f * float64(size))
	}
	v, err := strconv.Atoi(s)
	if err != nil {
		fail(2, "bad coordinate %q", s)
	}
	// Integers are dp. A negative value is measured back from the far edge.
	if v < 0 {
		return size + int(float64(v)*d.scale)
	}
	return int(float64(v) * d.scale)
}

func (d *driver) fake(typ byte, detail byte, x, y int16) {
	if err := xtest.FakeInputChecked(d.c, typ, detail, 0, d.root, x, y, 0).Check(); err != nil {
		fail(1, "xtest: %v", err)
	}
}

func (d *driver) point(xs, ys string) (int16, int16) {
	w := d.guard()
	ox, oy, wd, ht, _ := d.geometry(w)
	return ox + int16(d.coord(xs, wd)), oy + int16(d.coord(ys, ht))
}

func (d *driver) loadKeymap() {
	s := xproto.Setup(d.c)
	n := byte(s.MaxKeycode - s.MinKeycode + 1)
	r, err := xproto.GetKeyboardMapping(d.c, s.MinKeycode, n).Reply()
	if err != nil {
		fail(1, "keymap: %v", err)
	}
	d.keymap = map[xproto.Keysym][2]int{}
	per := int(r.KeysymsPerKeycode)
	for i := 0; i < int(n); i++ {
		for j := 0; j < 2 && j < per; j++ {
			ks := r.Keysyms[i*per+j]
			if _, ok := d.keymap[ks]; !ok && ks != 0 {
				d.keymap[ks] = [2]int{int(s.MinKeycode) + i, j}
			}
		}
	}
}

var named = map[string]xproto.Keysym{
	"Return": 0xff0d, "BackSpace": 0xff08, "Tab": 0xff09, "Escape": 0xff1b, "Down": 0xff54, "Up": 0xff52,
	"Left": 0xff51, "Right": 0xff53, "Delete": 0xffff, "Home": 0xff50, "End": 0xff57, "space": 0x20,
	"ctrl": 0xffe3, "shift": 0xffe1, "alt": 0xffe9,
}

// press sends one keysym with the modifiers held. Shifted characters use the keymap's second column.
func (d *driver) press(ks xproto.Keysym, mods []xproto.Keysym) {
	if d.keymap == nil {
		d.loadKeymap()
	}
	k, ok := d.keymap[ks]
	if !ok && ks >= 0x100 {
		ks |= 0x01000000 // unicode keysym form
		k, ok = d.keymap[ks]
	}
	if !ok {
		fail(2, "no key for keysym %x", ks)
	}
	hold := append([]xproto.Keysym{}, mods...)
	if k[1] == 1 {
		hold = append(hold, 0xffe1)
	}
	codes := []byte{}
	for _, m := range hold {
		mk, ok := d.keymap[m]
		if !ok {
			fail(2, "no key for modifier %x", m)
		}
		codes = append(codes, byte(mk[0]))
		d.fake(xproto.KeyPress, byte(mk[0]), 0, 0)
	}
	d.fake(xproto.KeyPress, byte(k[0]), 0, 0)
	d.fake(xproto.KeyRelease, byte(k[0]), 0, 0)
	for i := len(codes) - 1; i >= 0; i-- {
		d.fake(xproto.KeyRelease, codes[i], 0, 0)
	}
	d.c.Sync()
	time.Sleep(25 * time.Millisecond)
}

func (d *driver) key(spec string) {
	parts := strings.Split(spec, "+")
	var mods []xproto.Keysym
	for _, m := range parts[:len(parts)-1] {
		ks, ok := named[m]
		if !ok {
			fail(2, "unknown modifier %q", m)
		}
		mods = append(mods, ks)
	}
	last := parts[len(parts)-1]
	ks, ok := named[last]
	if !ok {
		r := []rune(last)
		if len(r) != 1 {
			fail(2, "unknown key %q", last)
		}
		ks = xproto.Keysym(r[0])
	}
	d.press(ks, mods)
}

func (d *driver) typeText(s string) {
	for _, r := range s {
		ks := xproto.Keysym(r)
		if r == '\n' {
			ks = 0xff0d
		}
		d.press(ks, nil)
	}
}

func (d *driver) image(w xproto.Window) (*image.RGBA, bool) {
	_, _, wd, ht, ok := d.geometry(w)
	if !ok || wd == 0 || ht == 0 {
		return nil, false
	}
	img, err := xproto.GetImage(d.c, xproto.ImageFormatZPixmap, xproto.Drawable(w), 0, 0, uint16(wd), uint16(ht), 0xffffffff).Reply()
	if err != nil {
		return nil, false
	}
	out := image.NewRGBA(image.Rect(0, 0, wd, ht))
	for i := 0; i+3 < len(img.Data) && i/4 < wd*ht; i += 4 {
		o := (i / 4) * 4
		out.Pix[o], out.Pix[o+1], out.Pix[o+2], out.Pix[o+3] = img.Data[i+2], img.Data[i+1], img.Data[i], 255
	}
	return out, true
}

// blackFraction is the share of near-black pixels; the app's splash window is mostly black, its UI is not.
func blackFraction(img *image.RGBA) float64 {
	black, total := 0, 0
	for y := 0; y < img.Bounds().Dy(); y += 8 {
		for x := 0; x < img.Bounds().Dx(); x += 8 {
			c := img.RGBAAt(x, y)
			total++
			if c.R < 4 && c.G < 4 && c.B < 4 {
				black++
			}
		}
	}
	if total == 0 {
		return 1
	}
	return float64(black) / float64(total)
}

func (d *driver) hash(w xproto.Window) (string, bool) {
	img, ok := d.image(w)
	if !ok {
		return "", false
	}
	h := sha256.Sum256(img.Pix)
	return fmt.Sprintf("%x", h[:8]), true
}

func (d *driver) exec(f []string) {
	need := func(n int) {
		if len(f) < n+1 {
			fail(2, "%s needs %d arguments", f[0], n)
		}
	}
	switch f[0] {
	case "status":
		w := d.guard()
		x, y, wd, ht, _ := d.geometry(w)
		img, _ := d.image(w)
		fmt.Printf("window=%d x=%d y=%d w=%d h=%d black=%.2f\n", w, x, y, wd, ht, blackFraction(img))
	case "hash": // a short hash of the window image, to tell whether the screen changed
		h, _ := d.hash(d.guard())
		fmt.Println(h)
	case "pixel": // pixel X Y: the colour at a window-relative point as RRGGBB (negative = from the far edge)
		need(2)
		w := d.guard()
		img, ok := d.image(w)
		if !ok {
			fail(1, "cannot read the window image")
		}
		c := img.RGBAAt(d.coord(f[1], img.Bounds().Dx()), d.coord(f[2], img.Bounds().Dy()))
		fmt.Printf("%02x%02x%02x\n", c.R, c.G, c.B)
	case "expect-painted": // exit 4 while the window still looks like the splash
		w := d.guard()
		img, ok := d.image(w)
		if !ok || blackFraction(img) > 0.2 {
			fail(4, "window has not painted past the splash")
		}
	case "click", "dclick", "down", "up", "move":
		need(2)
		px, py := d.point(f[1], f[2])
		// Compose ignores a press that arrives with the pointer move: hover first, then press, then release.
		d.fake(xproto.MotionNotify, 0, px, py)
		d.c.Sync()
		if f[0] != "up" {
			time.Sleep(150 * time.Millisecond)
		}
		if f[0] == "click" || f[0] == "dclick" || f[0] == "down" {
			d.fake(xproto.ButtonPress, 1, 0, 0)
			d.c.Sync()
		}
		if f[0] == "click" || f[0] == "dclick" {
			time.Sleep(70 * time.Millisecond)
		}
		if f[0] == "click" || f[0] == "dclick" || f[0] == "up" {
			d.fake(xproto.ButtonRelease, 1, 0, 0)
		}
		if f[0] == "dclick" {
			time.Sleep(80 * time.Millisecond)
			d.fake(xproto.ButtonPress, 1, 0, 0)
			d.c.Sync()
			time.Sleep(70 * time.Millisecond)
			d.fake(xproto.ButtonRelease, 1, 0, 0)
		}
		d.c.Sync()
	case "drag": // a straight press-move-release between two points, in steps
		need(4)
		x1, y1 := d.point(f[1], f[2])
		x2, y2 := d.point(f[3], f[4])
		d.fake(xproto.MotionNotify, 0, x1, y1)
		d.c.Sync()
		time.Sleep(150 * time.Millisecond)
		d.fake(xproto.ButtonPress, 1, 0, 0)
		for i := 1; i <= 10; i++ {
			d.c.Sync()
			time.Sleep(20 * time.Millisecond)
			d.fake(xproto.MotionNotify, 0, x1+(x2-x1)*int16(i)/10, y1+(y2-y1)*int16(i)/10)
		}
		d.fake(xproto.ButtonRelease, 1, 0, 0)
		d.c.Sync()
	case "scroll": // scroll N: positive scrolls down, over the window centre
		need(1)
		n, _ := strconv.Atoi(f[1])
		px, py := d.point("0.5", "0.5")
		d.fake(xproto.MotionNotify, 0, px, py)
		btn := byte(5)
		if n < 0 {
			btn, n = 4, -n
		}
		for i := 0; i < n; i++ {
			d.fake(xproto.ButtonPress, btn, 0, 0)
			d.fake(xproto.ButtonRelease, btn, 0, 0)
		}
		d.c.Sync()
	case "wmstate": // wmstate 1|3: sets WM_STATE Normal or Iconic, as a window manager does, leaving the window mapped
		need(1)
		w := d.guard()
		n, err := strconv.Atoi(f[1])
		state := d.atom("WM_STATE")
		if err != nil || (n != 1 && n != 3) || state == 0 {
			fail(2, "wmstate takes 1 (Normal) or 3 (Iconic)")
		}
		// the property's type is WM_STATE itself (ICCCM 4.1.3.1); toolkits ignore a CARDINAL one
		data := make([]byte, 8)
		xgb.Put32(data, uint32(n))
		xproto.ChangeProperty(d.c, xproto.PropModeReplace, w, state, state, 32, 2, data)
		d.c.Sync()
	case "takefocus": // gives the window the input focus as a window manager does: SetInputFocus and WM_TAKE_FOCUS
		w := d.guard()
		protocols, take := d.atom("WM_PROTOCOLS"), d.atom("WM_TAKE_FOCUS")
		if protocols == 0 || take == 0 {
			fail(1, "the server has no WM_PROTOCOLS or WM_TAKE_FOCUS atom")
		}
		xproto.SetInputFocus(d.c, xproto.InputFocusParent, w, xproto.TimeCurrentTime)
		// AWT reports focus to its windows from the WM_TAKE_FOCUS message, not from the X focus change alone
		msg := xproto.ClientMessageEvent{Format: 32, Window: w, Type: protocols,
			Data: xproto.ClientMessageDataUnionData32New([]uint32{uint32(take), uint32(xproto.TimeCurrentTime), 0, 0, 0})}
		xproto.SendEvent(d.c, false, w, xproto.EventMaskNoEvent, string(msg.Bytes()))
		d.c.Sync()
	case "type":
		d.guardFocus()
		d.typeText(strings.Join(f[1:], " "))
	case "key":
		need(1)
		for _, k := range f[1:] {
			d.guardFocus()
			d.key(k)
		}
	case "shot":
		need(1)
		w := d.guard()
		img, ok := d.image(w)
		if !ok {
			fail(1, "cannot read window image")
		}
		out, err := os.Create(f[1])
		if err != nil {
			fail(1, "%v", err)
		}
		defer out.Close()
		if err := png.Encode(out, img); err != nil {
			fail(1, "%v", err)
		}
	case "sleep":
		need(1)
		ms, _ := strconv.Atoi(f[1])
		time.Sleep(time.Duration(ms) * time.Millisecond)
	case "settle": // wait until the window image is unchanged for 600 ms, at most the given milliseconds
		need(1)
		ms, _ := strconv.Atoi(f[1])
		deadline := time.Now().Add(time.Duration(ms) * time.Millisecond)
		w := d.guard()
		prev, _ := d.hash(w)
		stable := time.Now()
		for time.Now().Before(deadline) {
			time.Sleep(150 * time.Millisecond)
			h, _ := d.hash(d.guard())
			if h != prev {
				prev, stable = h, time.Now()
			} else if time.Since(stable) > 600*time.Millisecond {
				return
			}
		}
	default:
		fail(2, "unknown command %q", f[0])
	}
}

// fields splits a script line: the text after "type" is taken verbatim, others split on spaces and honour "quotes".
func fields(line string) []string {
	line = strings.TrimSpace(line)
	if strings.HasPrefix(line, "type ") {
		return []string{"type", line[5:]}
	}
	var out []string
	var cur strings.Builder
	q := false
	for _, r := range line {
		switch {
		case r == '"':
			q = !q
		case r == ' ' && !q:
			if cur.Len() > 0 {
				out = append(out, cur.String())
				cur.Reset()
			}
		default:
			cur.WriteRune(r)
		}
	}
	if cur.Len() > 0 {
		out = append(out, cur.String())
	}
	return out
}

func main() {
	pid := flag.Int("pid", 0, "pid of the run-through instance")
	need := flag.String("need", "rt-mail", "string that must appear in the pid's command line")
	scale := flag.Float64("scale", 1, "pixels per dp for integer coordinates (2.5 on the Fairphone 4)")
	flag.Parse()
	if *pid == 0 || flag.NArg() == 0 {
		fail(2, "usage: xdrive -pid P -need STR (command args | run < script)")
	}
	c, err := xgb.NewConn()
	if err != nil {
		fail(1, "%v", err)
	}
	if err := xtest.Init(c); err != nil {
		fail(1, "%v", err)
	}
	d := &driver{c: c, root: xproto.Setup(c).DefaultScreen(c).Root, pid: *pid, need: *need, scale: *scale}
	d.guard()
	if flag.Arg(0) == "run" {
		sc := bufio.NewScanner(os.Stdin)
		sc.Buffer(make([]byte, 1<<16), 1<<20)
		for sc.Scan() {
			line := strings.TrimSpace(sc.Text())
			if line == "" || strings.HasPrefix(line, "#") {
				continue
			}
			d.exec(fields(line))
		}
		return
	}
	d.exec(flag.Args())
}
