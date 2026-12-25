// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

// Package core is the one core of every DD-Remote controller: macOS, Windows, Linux, Android and iOS. It joins
// the owner's tailnet from user space (no Tailscale app, no VPN), finds the DD-Remote phones on it, opens a
// loopback port for the phone the user picks, and serves the app's own pages (starting, signing in, the phone
// list) so every platform shows the same ones. The window around it only shows a web view of Core.URL and passes
// the pages' bridge messages (controller/README.md) to the system.
package core

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"crypto/tls"
	"crypto/x509"
	"embed"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"maps"
	"net"
	"net/http"
	"net/http/httputil"
	"net/netip"
	"net/url"
	"os"
	"path"
	"path/filepath"
	"runtime"
	"slices"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"tailscale.com/client/local"
	"tailscale.com/envknob"
	"tailscale.com/ipn"
	"tailscale.com/ipn/ipnstate"
	"tailscale.com/net/netmon"
	"tailscale.com/net/netns"
	"tailscale.com/net/tsaddr"
	"tailscale.com/tailcfg"
	"tailscale.com/tsnet"
)

const phonePort = "47820"

// shellPort is fixed so the pages keep one origin, and with it what they remember, between runs.
const shellPort = 47829

// controllerPrefix starts every controller's name on the tailnet; every other "dd-remote-" device is a phone.
const controllerPrefix = "dd-remote-ctl-"

//go:embed shell
var shellFiles embed.FS

// ErrInUse means another running copy of the app already holds the state directory.
var ErrInUse = errors.New("the state directory is in use by another copy of DD-Remote")

// Options is what the window around the core tells it.
type Options struct {
	// Dir keeps the core's state: the sealed Tailscale login, pairing tokens and the phones' pinned keys.
	Dir string
	// Version is the app's version, shown in its pages.
	Version string
	// LicensesDir holds the open-source notices the app ships; the pages list them.
	LicensesDir string
	// UpdatesDir is the private download directory. Empty uses the updates subdirectory of Dir.
	UpdatesDir string
	// Device describes this controller to phones. Empty fields are read from the system where it allows that;
	// Android and iOS fill them in themselves.
	Device Device
	// Keys keeps the key that seals Dir. Nil uses the system's credential store (Keychain, DPAPI, Secret Service).
	Keys KeyStore
	// ProcessName is set by a core that runs as its own program: a leftover copy of that program still holding
	// Dir is ended. Empty, a held Dir is ErrInUse.
	ProcessName string
	// OnRestart is called once after the core has stopped itself because its pages asked to restart or sign out.
	// The window then starts a new core.
	OnRestart func()
}

// Core is one running core.
type Core struct {
	// URL is the address of the app's pages, with this run's key; the window shows it.
	URL      string
	server   *tsnet.Server
	shutdown func(then func())
}

// Stop ends the core: the pages, every phone tunnel and the tailnet. It returns within about two seconds.
func (c *Core) Stop() { c.shutdown(nil) }

// NetworkChanged asks the monitor to recheck the network described by the mobile app. An app resuming on the
// same path must keep its live streams. The monitor handles resets when it detects an actual route change.
func (c *Core) NetworkChanged() {
	if sys := c.server.Sys(); sys != nil {
		if mon, ok := sys.NetMon.GetOK(); ok {
			mon.InjectEvent()
		}
	}
}

// hub is what the pages show: the tailnet state, the phones, and events, pushed to every open page.
type hub struct {
	// Only explicit LAN pairings use the OS VPN for a shared-space address.
	virtualLAN         sync.Map // netip.Addr -> struct{}
	mu                 sync.Mutex
	version            string
	revision           uint64
	state              map[string]string
	phones             []phone
	clients            map[chan []byte]struct{}
	lan                map[string]lanDevice
	accountless        map[string]phone
	presence           map[string]time.Time
	presenceChecking   map[string]bool
	presenceChecked    map[string]bool
	presenceGeneration uint64
	presenceWake       chan struct{}
	presenceChecks     chan chan struct{}
	startLAN           sync.Once
	discoverLAN        func()
	tailnetChecks      chan chan bool
	tailnetDone        chan struct{}
}

func newHub(version string) *hub {
	return &hub{
		version: version, state: map[string]string{"state": "starting"}, phones: []phone{},
		lan: map[string]lanDevice{}, accountless: map[string]phone{}, clients: map[chan []byte]struct{}{},
		presence: map[string]time.Time{}, presenceChecking: map[string]bool{}, presenceChecked: map[string]bool{},
		presenceWake:  make(chan struct{}, 1),
		tailnetChecks: make(chan chan bool), tailnetDone: make(chan struct{}),
	}
}

func (h *hub) setTailnet(state map[string]string, phones []phone) {
	h.mu.Lock()
	defer h.mu.Unlock()
	peersChanged := !slices.Equal(h.phones, phones)
	if maps.Equal(h.state, state) && !peersChanged {
		return
	}
	h.state, h.phones = state, phones
	h.publishSnapshotLocked()
	if peersChanged {
		h.wakePresence()
	}
}

func (h *hub) publishSnapshotLocked() {
	h.revision++
	h.pushLocked(h.snapshotLocked())
}

func (h *hub) push(event map[string]any) {
	data, _ := json.Marshal(event)
	h.mu.Lock()
	defer h.mu.Unlock()
	h.pushLocked(data)
}

func (h *hub) pushLocked(data []byte) {
	for c := range h.clients {
		select {
		case c <- data:
		default: // a page that is not reading misses this one; it reads the full state when it comes back
		}
	}
}

func (h *hub) snapshot() []byte {
	h.mu.Lock()
	defer h.mu.Unlock()
	return h.snapshotLocked()
}

func (h *hub) snapshotLocked() []byte {
	phones := h.phonesLocked()
	now := time.Now()
	listed := make(map[string]bool, len(phones))
	for i := range phones {
		p := &phones[i]
		listed[p.IP] = true
		p.Discoverable = p.Route != "accountless" && p.Online
		p.Online = now.Before(h.presence[p.IP])
		p.Checking = !p.Online && h.presenceChecking[p.IP]
	}
	for ip := range h.presenceChecking {
		if !listed[ip] {
			listed[ip] = true
			p := phone{IP: ip, Online: now.Before(h.presence[ip])}
			p.Checking = !p.Online
			if addr, _ := netip.ParseAddr(ip); h.localRoute(addr) {
				p.Route = "lan"
			}
			phones = append(phones, p)
		}
	}
	for ip, until := range h.presence {
		addr, _ := netip.ParseAddr(ip)
		if !listed[ip] && now.Before(until) && h.localRoute(addr) {
			phones = append(phones, phone{IP: ip, Route: "lan", Online: true})
		}
	}
	slices.SortFunc(phones, func(a, b phone) int { return strings.Compare(a.IP, b.IP) })
	data, _ := json.Marshal(map[string]any{
		"version": h.version, "revision": h.revision, "state": h.state, "phones": phones,
	})
	return data
}

func (h *hub) hasPhone(ip string) bool {
	addr, err := netip.ParseAddr(strings.TrimSpace(ip))
	if err != nil {
		return false
	}
	norm := addr.String()
	h.mu.Lock()
	defer h.mu.Unlock()
	for _, p := range h.phonesLocked() {
		if p.IP == norm {
			return true
		}
	}
	return false
}

func (h *hub) phoneName(ip string) string {
	h.mu.Lock()
	defer h.mu.Unlock()
	for _, p := range h.phonesLocked() {
		if p.IP == ip {
			return p.Name
		}
	}
	return ""
}

// Start starts a core and returns once its pages are served; joining the tailnet goes on in the background and
// the pages show how it goes.
func Start(opts Options) (*Core, error) {
	if opts.Dir == "" {
		return nil, errors.New("no state directory")
	}
	if err := os.MkdirAll(opts.Dir, 0o700); err != nil {
		return nil, err
	}
	_ = os.Chmod(opts.Dir, 0o700)
	device := newDeviceInfo(opts.Device)
	// Ask the system what computer this is now, so the answer is ready when a phone page first wants it.
	go device.get()

	// Only one core owns this Tailscale state directory at a time.
	instLock, err := acquireInstanceLockFor(opts.Dir, opts.ProcessName)
	if err != nil {
		return nil, err
	}
	fail := func(err error) (*Core, error) {
		instLock.release()
		return nil, err
	}

	// A proxy tool that captures traffic with a virtual interface and fake addresses is common; without this,
	// tsnet binds to the physical interface and cannot reach Tailscale through it.
	netns.SetEnabled(false)
	// Tailscale's client uploads its logs to Tailscale's log server unless told not to. DD-Remote promises that
	// no server sees the owner's data, so the core opts out before tsnet reads the setting.
	envknob.SetNoLogsNoSupport()
	// Tailscale may also cache the tailnet's device list on disk in the clear; keep it in memory only (an
	// existing cache is deleted).
	envknob.Setenv("TS_USE_CACHED_NETMAP", "false")
	// What Tailscale keeps on disk besides its state (local socket statistics) stays in this core's directory too,
	// so signing out removes it, and Android and iOS, which have no home or cache directory for it, have a place.
	logs := filepath.Join(opts.Dir, "logs")
	if err := os.MkdirAll(logs, 0o700); err != nil {
		return fail(err)
	}
	os.Setenv("TS_LOGS_DIR", logs)

	// Pairing tokens and the Tailscale state (node and machine keys) are sealed with a key kept in the system's
	// credential store. Earlier builds kept both in the clear; those files are erased, never read.
	keys := opts.Keys
	if keys == nil {
		keys = systemKeys{dir: opts.Dir}
	}
	sealKey, err := stateKey(keys, opts.Dir)
	if err != nil {
		return fail(err)
	}
	_ = os.Remove(filepath.Join(opts.Dir, "tailscaled.state"))
	_ = os.Remove(filepath.Join(opts.Dir, "tokens.json"))
	store, err := openSealedStore(filepath.Join(opts.Dir, "tailnet-state.sealed"), sealKey)
	if err != nil {
		clear(sealKey)
		return fail(err)
	}
	tokenBox, err := newSealBox(sealKey, "pairing-tokens")
	if err != nil {
		clear(sealKey)
		return fail(err)
	}
	h := newHub(opts.Version)
	accountless, err := openAccountlessStore(opts.Dir, sealKey, h)
	clear(sealKey)
	if err != nil {
		return fail(err)
	}

	hostname := controllerHostname(device.fast())
	discard := func(string, ...any) {}
	s := &tsnet.Server{Dir: opts.Dir, Store: store, Hostname: hostname, Logf: discard, UserLogf: discard}

	key := randomHex(32)
	bootNonce := randomHex(8)
	ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", shellPort))
	if err != nil {
		ln, err = net.Listen("tcp", "127.0.0.1:0")
	}
	if err != nil {
		return fail(err)
	}
	ctx, cancel := context.WithCancel(context.Background())
	if !mobileLANDiscovery() {
		h.discoverLAN = func() { go discoverLan(ctx, h) }
	}
	shellHost := ln.Addr().String()
	shellOrigin := fmt.Sprintf("http://%s", shellHost)
	tokens := &tokenStore{dir: opts.Dir, box: tokenBox}
	derpCache := openDERPMapCache(filepath.Join(opts.Dir, "derpmap-cache.json"))
	proxies := &proxySet{dir: opts.Dir, bgCtx: ctx, server: s, byIP: map[netip.Addr]*proxy{}, hub: h, shellOrigin: shellOrigin, tokens: tokens, accountless: accountless, derpCache: derpCache}
	h.presenceChecks = make(chan chan struct{})
	if err := tokens.rekey(proxies.allPins()); err != nil {
		_ = ln.Close()
		cancel()
		return fail(err)
	}
	for id, peer := range accountless.peers {
		if proxies.pinFor(id) != "" {
			h.accountless[id] = peer.Phone
		}
	}
	var lcRef struct {
		sync.Mutex
		lc *local.Client
	}
	var shellSrv *http.Server
	var shutdownOnce sync.Once
	shutdownWith := func(beforeRelease, afterRelease func()) {
		shutdownOnce.Do(func() {
			cancel()
			if shellSrv != nil {
				_ = shellSrv.Close()
			}
			_ = ln.Close()
			proxies.closeAll()
			closed := make(chan struct{})
			go func() {
				_ = s.Close()
				close(closed)
			}()
			select {
			case <-closed:
			case <-time.After(1500 * time.Millisecond):
			}
			if beforeRelease != nil {
				beforeRelease()
			}
			instLock.release()
			if afterRelease != nil {
				afterRelease()
			}
		})
	}
	shutdown := func(then func()) {
		shutdownWith(nil, then)
	}
	restart := func(forget bool) {
		shutdownWith(func() {
			if forget {
				// Clear state files while still holding core.lock so a concurrent start cannot have fresh state removed.
				if entries, err := os.ReadDir(opts.Dir); err == nil {
					for _, e := range entries {
						if e.Name() == instanceLockName {
							continue
						}
						_ = os.RemoveAll(filepath.Join(opts.Dir, e.Name()))
					}
				}
				_ = keys.Delete(keyAccount(opts.Dir))
			}
		}, func() {
			if forget {
				_ = os.Remove(filepath.Join(opts.Dir, instanceLockName))
				_ = os.Remove(opts.Dir)
			}
			if opts.OnRestart != nil {
				opts.OnRestart()
			}
		})
	}
	lcFn := func() *local.Client { lcRef.Lock(); defer lcRef.Unlock(); return lcRef.lc }
	updatesDir := opts.UpdatesDir
	if updatesDir == "" {
		updatesDir = filepath.Join(opts.Dir, "updates")
	}
	shellSrv = &http.Server{
		Handler:           shellHandler(h, key, shellHost, shellOrigin, proxies, opts.Dir, opts.LicensesDir, device.get, lcFn, restart, newUpdateService(updatesDir, opts.Version)),
		ReadHeaderTimeout: 10 * time.Second,
		BaseContext:       func(net.Listener) context.Context { return ctx },
	}
	go shellSrv.Serve(ln)
	go h.watchPresence(ctx, proxies.presenceTargets, proxies.checkPresence)

	go func() {
		joinTailnet(ctx, s, h, hostname, proxies, func(lc *local.Client) {
			lcRef.Lock()
			lcRef.lc = lc
			lcRef.Unlock()
		})
	}()
	// The non-secret boot nonce makes reloading the fixed shell port after a restart or sign-out a full
	// document load instead of a same-document fragment change.
	return &Core{URL: fmt.Sprintf("http://%s/?s=%s#k=%s", shellHost, bootNonce, key), server: s, shutdown: shutdown}, nil
}

// joinTailnet brings the tailnet up and then watches for phones until ctx ends; the pages see every step.
func joinTailnet(ctx context.Context, s *tsnet.Server, h *hub, hostname string, proxies *proxySet, gotClient func(*local.Client)) {
	defer close(h.tailnetDone)
	failed := func(err error) {
		if ctx.Err() == nil {
			h.setTailnet(map[string]string{"state": "error", "message": err.Error()}, []phone{})
		}
	}
	if err := s.Start(); err != nil {
		failed(err)
		return
	}
	if monitor, ok := s.Sys().NetMon.GetOK(); ok {
		monitor.RegisterChangeCallback(func(change *netmon.ChangeDelta) {
			if !change.IsInitialState && (change.DefaultInterfaceChanged || change.InterfaceIPsChanged || change.TimeJumped()) {
				if proxies.accountless != nil && (change.DefaultInterfaceChanged || change.TimeJumped()) {
					// Waking from sleep or switching networks can leave a Tailcat tunnel on dead sockets.
					// The next dial or presence check registers again.
					proxies.accountless.resetClients(false)
				}
				proxies.networkChanged()
				h.wakePresence()
				h.push(map[string]any{"type": "network_changed"})
			}
		})
	}
	lc, err := s.LocalClient()
	if err != nil {
		failed(err)
		return
	}
	gotClient(lc)
	watchTailnet(ctx, lc.Status, h, hostname)
}

func sleepCtx(ctx context.Context, d time.Duration) {
	t := time.NewTimer(d)
	defer t.Stop()
	select {
	case <-ctx.Done():
	case <-t.C:
	}
}

// controllerHostname is this controller's name on the tailnet: the prefix that tells phones and controllers
// apart, the platform, and the device's own name.
func controllerHostname(d Device) string {
	slug := func(s string) string {
		var b strings.Builder
		dash := false
		for _, r := range strings.ToLower(s) {
			if (r >= 'a' && r <= 'z') || (r >= '0' && r <= '9') {
				b.WriteRune(r)
				dash = false
			} else if !dash && b.Len() > 0 {
				b.WriteByte('-')
				dash = true
			}
		}
		return strings.TrimSuffix(b.String(), "-")
	}
	name := controllerPrefix + slug(d.Platform)
	if n := slug(d.Name); n != "" {
		name += "-" + n
	}
	if len(name) > 63 { // a DNS label
		name = strings.TrimSuffix(name[:63], "-")
	}
	return name
}

func isController(hostname string) bool {
	return strings.HasPrefix(strings.ToLower(hostname), controllerPrefix)
}

func randomHex(n int) string {
	b := make([]byte, n)
	rand.Read(b)
	return hex.EncodeToString(b)
}

func allowedHost(host, want string) bool {
	return want != "" && strings.EqualFold(strings.TrimSpace(host), want)
}

func writeFileAtomic(path string, data []byte, perm os.FileMode) error {
	dir := filepath.Dir(path)
	tmp, err := os.CreateTemp(dir, ".tmp-*")
	if err != nil {
		return err
	}
	tmpPath := tmp.Name()
	cleanup := true
	defer func() {
		if cleanup {
			os.Remove(tmpPath)
		}
	}()
	if err := tmp.Chmod(perm); err != nil {
		tmp.Close()
		return err
	}
	if _, err := tmp.Write(data); err != nil {
		tmp.Close()
		return err
	}
	if err := tmp.Sync(); err != nil {
		tmp.Close()
		return err
	}
	if err := tmp.Close(); err != nil {
		return err
	}
	if err := os.Rename(tmpPath, path); err != nil {
		return err
	}
	cleanup = false
	return nil
}

func isValidSha256Hex(s string) bool {
	if len(s) != 64 {
		return false
	}
	for i := 0; i < len(s); i++ {
		c := s[i]
		if !((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')) {
			return false
		}
	}
	return true
}

// tokenStore keeps per-phone pairing tokens in the owner-only state directory instead of WebView storage, sealed
// with the state key, so tokens survive port changes and are wiped automatically on sign-out or key reset. A file
// the key cannot open reads as no tokens: the phones pair again.
type tokenStore struct {
	mu     sync.Mutex
	dir    string
	box    *sealBox
	cached map[string]string
}

func (ts *tokenStore) file() string { return filepath.Join(ts.dir, "tokens.sealed") }

func (ts *tokenStore) loadLocked() map[string]string {
	if ts.cached == nil {
		ts.cached = map[string]string{}
		if data, err := os.ReadFile(ts.file()); err == nil {
			if plain, err := ts.box.open(data); err == nil {
				_ = json.Unmarshal(plain, &ts.cached)
				clear(plain)
			}
		}
	}
	return ts.cached
}

// Scope native keys to the pinned phone and this pairing, independent of network route.
func quickScope(pin, token string) string {
	if pin == "" || token == "" {
		return ""
	}
	sum := sha256.Sum256([]byte("DD-Remote quick scope v1\x00" + pin + "\x00" + token))
	return hex.EncodeToString(sum[:])
}

func (ps *proxySet) tokenIdentity(ip string) string { return ps.pinFor(ip) }

// Convert existing disk keys once using the previously verified address bindings.
func (ts *tokenStore) rekey(pins []pinnedPhone) error {
	ts.mu.Lock()
	defer ts.mu.Unlock()
	saved := ts.loadLocked()
	next := make(map[string]string, len(saved))
	for key, token := range saved {
		if isValidSha256Hex(key) {
			next[key] = token
		}
	}
	for key, token := range saved {
		if pin, ok := strings.CutPrefix(key, "lan:"); ok && isValidSha256Hex(pin) && next[pin] == "" {
			next[pin] = token
		}
	}
	for _, p := range pins {
		if next[p.Pin] == "" && saved[p.IP] != "" {
			next[p.Pin] = saved[p.IP]
		}
	}
	if maps.Equal(saved, next) {
		return nil
	}
	return ts.saveLocked(next)
}

func (ts *tokenStore) get(identity string) string {
	if !isValidSha256Hex(identity) {
		return ""
	}
	ts.mu.Lock()
	defer ts.mu.Unlock()
	return ts.loadLocked()[identity]
}

func (ts *tokenStore) set(identity, token string) error {
	if !isValidSha256Hex(identity) {
		return errors.New("device is not verified")
	}
	ts.mu.Lock()
	defer ts.mu.Unlock()
	next := maps.Clone(ts.loadLocked())
	if next == nil {
		next = map[string]string{}
	}
	if strings.TrimSpace(token) == "" {
		delete(next, identity)
	} else {
		next[identity] = token
	}
	return ts.saveLocked(next)
}

func (ts *tokenStore) saveLocked(next map[string]string) error {
	data, err := json.Marshal(next)
	if err != nil {
		return err
	}
	defer clear(data)
	if err := writeFileAtomic(ts.file(), ts.box.seal(data), 0o600); err != nil {
		return err
	}
	ts.cached = next
	return nil
}

func listLicenses(dir string) []string {
	if dir == "" {
		return []string{}
	}
	entries, err := os.ReadDir(dir)
	if err != nil {
		return []string{}
	}
	names := make([]string, 0, len(entries))
	for _, entry := range entries {
		if entry.Type().IsRegular() && !strings.HasPrefix(entry.Name(), ".") {
			names = append(names, entry.Name())
		}
	}
	sort.Strings(names)
	return names
}

func readLicense(dir, name string) (string, error) {
	if dir == "" || name == "" || filepath.Base(name) != name || strings.ContainsAny(name, `/\`) || strings.HasPrefix(name, ".") {
		return "", errors.New("invalid license name")
	}
	path := filepath.Join(dir, name)
	info, err := os.Lstat(path)
	if err != nil || !info.Mode().IsRegular() {
		return "", errors.New("license not found")
	}
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	data, err := io.ReadAll(io.LimitReader(f, 512*1024))
	if err != nil {
		return "", err
	}
	return string(data), nil
}

// shellTypes are the pages' content types. Go reads them from the registry on Windows, where other software often
// registers .css or .svg under a wrong type; with nosniff the page then loads without its styles.
var shellTypes = map[string]string{
	".html": "text/html; charset=utf-8",
	".js":   "text/javascript; charset=utf-8",
	".css":  "text/css; charset=utf-8",
	".svg":  "image/svg+xml",
	".png":  "image/png",
	".json": "application/json",
}

func staticTypes(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		name := r.URL.Path
		if strings.HasSuffix(name, "/") {
			name += "index.html"
		}
		if t, ok := shellTypes[strings.ToLower(path.Ext(name))]; ok {
			w.Header().Set("Content-Type", t)
		}
		next.ServeHTTP(w, r)
	})
}

// shellHandler serves the app's pages and their API. Every request is restricted to the exact loopback Host
// (blocking DNS rebinding) and authenticated by the per-launch key, so another program on this computer cannot drive it.
func mobileLANDiscovery() bool { return runtime.GOOS == "ios" || runtime.GOOS == "android" }

func shellHandler(h *hub, key, shellHost, shellOrigin string, proxies *proxySet, dir, licensesDir string, device func() Device, lc func() *local.Client, restart func(forget bool), updates *updateService) http.Handler {
	files, _ := fs.Sub(shellFiles, "shell")
	mux := http.NewServeMux()
	mux.Handle("/", staticTypes(http.FileServer(http.FS(files))))
	authorized := func(r *http.Request, allowQuery bool) bool {
		got := r.Header.Get("X-Key")
		if got == "" && allowQuery {
			got = r.URL.Query().Get("k")
		}
		return subtle.ConstantTimeCompare([]byte(got), []byte(key)) == 1
	}
	registerAPI := func(path string, allowQuery bool, fn func(w http.ResponseWriter, r *http.Request)) {
		mux.HandleFunc(path, func(w http.ResponseWriter, r *http.Request) {
			if origin := r.Header.Get("Origin"); origin != "" && !strings.EqualFold(origin, shellOrigin) {
				http.Error(w, "forbidden origin", http.StatusForbidden)
				return
			}
			if !authorized(r, allowQuery) {
				http.Error(w, "forbidden", http.StatusForbidden)
				return
			}
			w.Header().Set("Cache-Control", "no-store")
			fn(w, r)
		})
	}
	api := func(path string, fn func(w http.ResponseWriter, r *http.Request)) { registerAPI(path, false, fn) }
	api("/api/updates/check", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(updates.check(r.Context(), r.URL.Query().Get("auto") == "1"))
	})
	api("/api/updates/download", updates.streamDownload)
	api("/api/updates/verify", updates.verifyDownloaded)
	api("/api/state", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		w.Write(h.snapshot())
	})
	api("/api/devices/refresh", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		ctx := r.Context()
		var presenceDone chan struct{}
		if h.presenceChecks != nil {
			// A foreground refresh should return what has answered. Slower probes keep running in the
			// background and publish their results to the same list.
			probe, stopProbe := context.WithTimeout(ctx, presenceRefreshWait)
			defer stopProbe()
			presenceDone = make(chan struct{})
			go func() {
				if !h.refreshPresence(probe) && ctx.Err() == nil {
					h.wakePresence()
				}
				close(presenceDone)
			}()
		}
		sync, stopSync := context.WithTimeout(ctx, tailnetRefreshWait)
		h.refreshTailnet(sync)
		stopSync()
		if presenceDone != nil {
			<-presenceDone
		}
		if ctx.Err() != nil {
			return
		}
		w.Header().Set("Content-Type", "application/json")
		w.Write(h.snapshot())
	})
	api("/api/device", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(device())
	})
	registerAPI("/api/events", true, func(w http.ResponseWriter, r *http.Request) {
		flusher, ok := w.(http.Flusher)
		if !ok {
			http.Error(w, "streaming unsupported", http.StatusInternalServerError)
			return
		}
		w.Header().Set("Content-Type", "text/event-stream")
		c := make(chan []byte, 16)
		h.mu.Lock()
		h.clients[c] = struct{}{}
		snapshot := h.snapshotLocked()
		h.mu.Unlock()
		defer func() { h.mu.Lock(); delete(h.clients, c); h.mu.Unlock() }()
		fmt.Fprintf(w, "data: %s\n\n", snapshot)
		flusher.Flush()
		tick := time.NewTicker(20 * time.Second)
		defer tick.Stop()
		for {
			select {
			case <-r.Context().Done():
				return
			case data := <-c:
				fmt.Fprintf(w, "data: %s\n\n", data)
				flusher.Flush()
			case <-tick.C:
				fmt.Fprint(w, ": keep-alive\n\n")
				flusher.Flush()
			}
		}
	})
	api("/api/lan/discover", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		if h.discoverLAN != nil {
			h.startLAN.Do(h.discoverLAN)
		}
		w.WriteHeader(http.StatusNoContent)
	})
	api("/api/lan/discovered", func(w http.ResponseWriter, r *http.Request) {
		if !mobileLANDiscovery() || r.Method != http.MethodPost {
			http.Error(w, "not supported", http.StatusMethodNotAllowed)
			return
		}
		var body struct{ IP string }
		err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 128)).Decode(&body)
		addr, parseErr := netip.ParseAddr(body.IP)
		if err != nil || parseErr != nil || !onLAN(addr) {
			http.Error(w, "not a local peer", http.StatusBadRequest)
			return
		}
		h.rememberLAN(phone{Name: "DD-Remote", IP: addr.String(), Online: true, Route: "lan"})
		w.WriteHeader(http.StatusNoContent)
	})
	api("/api/lan/verify", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		var body struct {
			IP      string
			Channel string
			Manual  bool
		}
		err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 192)).Decode(&body)
		addr, parseErr := netip.ParseAddr(strings.TrimSpace(body.IP))
		if body.Channel == "" {
			body.Channel = "lan"
		}
		if err != nil || parseErr != nil || !pairingEndpoint(addr, body.Channel) {
			http.Error(w, "invalid local device", http.StatusBadRequest)
			return
		}
		if !(body.Manual && body.Channel == "lan") && !h.hasPairingDevice(addr, body.Channel) {
			http.Error(w, "local device not found", http.StatusNotFound)
			return
		}
		ctx, cancel := context.WithTimeout(r.Context(), 4*time.Second)
		defer cancel()
		pin, err := proxies.probePairKey(ctx, addr.String(), body.Channel)
		if err != nil {
			http.Error(w, "local device not reachable", http.StatusBadGateway)
			return
		}
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]string{"pin": pin})
	})
	api("/api/lan/pair", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		var body struct {
			Invitation string
			IP         string
			Code       string
			Pin        string
			Channel    string
			Manual     bool
		}
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1024)).Decode(&body); err != nil {
			http.Error(w, "invalid local invitation", http.StatusBadRequest)
			return
		}
		ctx, cancel := context.WithTimeout(r.Context(), 6*time.Second)
		defer cancel()
		channel := body.Channel
		if channel == "" {
			channel = "lan"
		}
		var invite lanInvite
		var err error
		if body.Invitation != "" && body.IP == "" && body.Code == "" && body.Pin == "" {
			invite, err = parseDeviceInvite(body.Invitation, channel)
			if err != nil {
				http.Error(w, "invalid local invitation", http.StatusBadRequest)
				return
			}
		} else if body.Invitation == "" {
			addr, parseErr := netip.ParseAddr(strings.TrimSpace(body.IP))
			if parseErr != nil || !pairingEndpoint(addr, channel) || !validPairingCode(body.Code) ||
				!isValidSha256Hex(body.Pin) || body.Pin != strings.ToLower(body.Pin) {
				http.Error(w, "invalid pairing codes", http.StatusBadRequest)
				return
			}
			if !(body.Manual && channel == "lan") && !h.hasPairingDevice(addr, channel) {
				http.Error(w, "local device not found", http.StatusNotFound)
				return
			}
			invite = lanInvite{ip: addr.String(), pin: body.Pin, code: body.Code, manual: true}
		} else {
			http.Error(w, "invalid local invitation", http.StatusBadRequest)
			return
		}
		if channel == "tailscale" && !h.hasPhone(invite.ip) {
			http.Error(w, "Tailscale device not found", http.StatusNotFound)
			return
		}
		invite.localOnly = body.Channel != ""
		invite.channel = channel
		p, err := proxies.pairInvite(ctx, invite, device())
		if err != nil {
			if errors.Is(err, errLANKeyMismatch) {
				http.Error(w, "verification code differs", http.StatusPreconditionFailed)
				return
			}
			http.Error(w, "unverified local device", http.StatusBadGateway)
			return
		}
		if p.Route == "accountless" {
			h.rememberAccountless(p)
		} else if p.Route == "lan" {
			h.rememberLAN(p)
		}
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(p)
	})
	api("/api/tailcat/invite", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost || proxies.accountless == nil {
			http.Error(w, "not supported", http.StatusMethodNotAllowed)
			return
		}
		var body struct{ Invitation, ID, Via, Action string }
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&body); err != nil {
			http.Error(w, "invalid pairing request", http.StatusBadRequest)
			return
		}
		switch body.Action {
		case "prepare":
			proxies.warmTailcatDERP()
			w.WriteHeader(http.StatusNoContent)
		case "start":
			invite, err := parseTailcatInvitation(body.Invitation)
			if err != nil || (body.Via != "qr" && body.Via != "code") {
				http.Error(w, "invalid invitation", http.StatusBadRequest)
				return
			}
			w.Header().Set("Content-Type", "application/json")
			json.NewEncoder(w).Encode(proxies.startTailcatPairing(invite, device(), body.Via))
		case "status":
			w.Header().Set("Content-Type", "application/json")
			json.NewEncoder(w).Encode(proxies.tailcatPairing.status(body.ID))
		case "cancel":
			if body.ID != "" {
				proxies.tailcatPairing.stop(body.ID)
			}
			w.WriteHeader(http.StatusNoContent)
		default:
			http.Error(w, "invalid pairing request", http.StatusBadRequest)
		}
	})
	api("/api/connect", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		var body struct {
			IP, Name string
		}
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&body); err != nil {
			http.Error(w, "invalid device", http.StatusBadRequest)
			return
		}
		body.IP = strings.TrimSpace(body.IP)
		if !h.hasPhone(body.IP) && proxies.pinFor(body.IP) == "" {
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusForbidden)
			json.NewEncoder(w).Encode(map[string]any{"error": "unknown phone"})
			return
		}
		w.Header().Set("Content-Type", "application/json")
		if proxies.pinFor(body.IP) == "" {
			ctx, cancel := context.WithTimeout(r.Context(), 14*time.Second)
			pin, err := proxies.probeKey(ctx, body.IP)
			cancel()
			if err != nil {
				w.WriteHeader(http.StatusBadGateway)
				json.NewEncoder(w).Encode(map[string]any{"error": err.Error()})
				return
			}
			if !proxies.adoptKnownLANKey(body.IP, pin) {
				json.NewEncoder(w).Encode(map[string]any{
					"needsTrust": true,
					"ip":         strings.TrimSpace(body.IP),
					"name":       body.Name,
					"pin":        pin,
				})
				return
			}
		}
		id, _ := netip.ParseAddr(body.IP)
		expected := proxies.pinFor(body.IP)
		ctx, cancel := context.WithTimeout(r.Context(), 20*time.Second)
		target := proxies.findRoute(ctx, id, body.IP, expected, true)
		cancel()
		if target == nil || expected == "" || expected != proxies.pinFor(body.IP) {
			// Report a changed key only for the address the owner chose and when no trusted route worked.
			check, stop := context.WithTimeout(r.Context(), 1500*time.Millisecond)
			if key, err := proxies.probeKey(check, body.IP); err == nil && key != expected && expected == proxies.pinFor(body.IP) {
				h.push(map[string]any{"type": "pin_mismatch", "ip": body.IP, "name": body.Name, "oldPin": expected, "newPin": key})
			}
			stop()
			w.WriteHeader(http.StatusBadGateway)
			json.NewEncoder(w).Encode(map[string]any{"error": "phone_unreachable"})
			return
		}
		port, proxyKey, err := proxies.open(body.IP, body.Name)
		if err != nil {
			w.WriteHeader(http.StatusBadGateway)
			json.NewEncoder(w).Encode(map[string]any{"error": err.Error()})
			return
		}
		proxies.mu.Lock()
		p := proxies.byIP[id]
		proxies.mu.Unlock()
		if p != nil {
			proxies.setRoute(id, p, nil, target)
		}
		json.NewEncoder(w).Encode(map[string]any{
			"url":      fmt.Sprintf("http://127.0.0.1:%d/_dd_auth?k=%s", port, url.QueryEscape(proxyKey)),
			"endpoint": proxies.endpoint(body.IP),
		})
	})
	api("/api/route", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		var body struct{ IP string }
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 256)).Decode(&body); err != nil {
			http.Error(w, "invalid device", http.StatusBadRequest)
			return
		}
		ctx, cancel := context.WithTimeout(r.Context(), routeRequestTimeout)
		defer cancel()
		endpoint, changed := proxies.reroute(ctx, body.IP)
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]any{"endpoint": endpoint, "changed": changed})
	})
	api("/api/token", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		switch r.Method {
		case http.MethodGet:
			pin := proxies.tokenIdentity(r.URL.Query().Get("ip"))
			token := proxies.tokens.get(pin)
			json.NewEncoder(w).Encode(map[string]any{"token": token, "quickScope": quickScope(pin, token)})
		case http.MethodPost:
			var body struct{ IP, Token string }
			if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&body); err != nil {
				http.Error(w, "invalid pairing", http.StatusBadRequest)
				return
			}
			if err := proxies.writeToken(body.IP, "", body.Token); err != nil {
				w.WriteHeader(http.StatusBadRequest)
				json.NewEncoder(w).Encode(map[string]any{"error": err.Error()})
				return
			}
			w.WriteHeader(http.StatusNoContent)
		default:
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		}
	})
	api("/api/pin", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]any{"pin": proxies.pinFor(r.URL.Query().Get("ip"))})
	})
	api("/api/pins", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(map[string]any{"pins": proxies.allPins()})
	})
	api("/api/pin/reset", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		var body struct {
			IP     string `json:"ip"`
			NewPin string `json:"newPin"`
			Forget bool   `json:"forget"`
		}
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&body); err != nil {
			http.Error(w, "invalid device", http.StatusBadRequest)
			return
		}
		if err := proxies.resetPin(body.IP, body.NewPin, body.Forget); err != nil {
			w.Header().Set("Content-Type", "application/json")
			w.WriteHeader(http.StatusBadRequest)
			json.NewEncoder(w).Encode(map[string]any{"error": err.Error()})
			return
		}
		w.WriteHeader(http.StatusNoContent)
	})
	api("/api/licenses", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		name := r.URL.Query().Get("name")
		if name == "" {
			json.NewEncoder(w).Encode(map[string]any{"files": listLicenses(licensesDir)})
			return
		}
		text, err := readLicense(licensesDir, name)
		if err != nil {
			w.WriteHeader(http.StatusNotFound)
			json.NewEncoder(w).Encode(map[string]any{"error": err.Error()})
			return
		}
		json.NewEncoder(w).Encode(map[string]any{"name": name, "text": text})
	})
	api("/api/restart", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		w.WriteHeader(http.StatusNoContent)
		go func() {
			time.Sleep(150 * time.Millisecond)
			if restart != nil {
				restart(false)
			}
		}()
	})
	api("/api/logout", func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "post only", http.StatusMethodNotAllowed)
			return
		}
		if c := lc(); c != nil {
			ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
			c.Logout(ctx)
			cancel()
		}
		w.WriteHeader(http.StatusNoContent)
		// The core stops and forgets this controller's tailnet identity, saved tokens and pinned keys; the window
		// starts a new core for a new login.
		go func() {
			time.Sleep(300 * time.Millisecond)
			if restart != nil {
				restart(true)
			}
		}()
	})
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !allowedHost(r.Host, shellHost) {
			http.Error(w, "forbidden host", http.StatusForbidden)
			return
		}
		w.Header().Set("X-Content-Type-Options", "nosniff")
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("Referrer-Policy", "no-referrer")
		w.Header().Set("Content-Security-Policy", "default-src 'self'; img-src 'self' data: blob:; media-src 'self' blob:; style-src 'self'; script-src 'self'; connect-src 'self'; frame-src http://127.0.0.1:*; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
		mux.ServeHTTP(w, r)
	})
}

type phone struct {
	Name         string `json:"name"`
	IP           string `json:"ip"`
	Online       bool   `json:"online"`
	Checking     bool   `json:"checking,omitempty"`
	Discoverable bool   `json:"discoverable,omitempty"`
	TailnetPeer  bool   `json:"tailnetPeer,omitempty"`
	Route        string `json:"route,omitempty"`
	TailcatPath  string `json:"tailcatPath,omitempty"`
	DisplayName  string `json:"displayName,omitempty"`
	Model        string `json:"model,omitempty"`
}

func tailnetRoute(peer *ipnstate.PeerStatus) string {
	if !peer.Active {
		return ""
	}
	switch {
	case peer.CurAddr != "":
		return "direct"
	case peer.PeerRelay != "":
		return "peerRelay"
	case peer.Relay != "":
		return "derp"
	default:
		return ""
	}
}

func phoneAddress(addresses []netip.Addr) netip.Addr {
	var ipv6 netip.Addr
	for _, addr := range addresses {
		if !tsaddr.IsTailscaleIP(addr) {
			continue
		}
		if addr.Is4() {
			// Keep the same per-phone proxy origin and pairing for existing dual-stack phones.
			return addr
		}
		if !ipv6.IsValid() {
			ipv6 = addr
		}
	}
	return ipv6
}

func tailnetState(status *ipnstate.Status, hostname string) map[string]string {
	switch status.BackendState {
	case ipn.NeedsLogin.String():
		if strings.HasPrefix(status.AuthURL, "https://") {
			return map[string]string{"state": "needs_login", "url": status.AuthURL}
		}
	case ipn.NeedsMachineAuth.String():
		return map[string]string{"state": "needs_approval"}
	case ipn.Running.String():
		if len(status.TailscaleIPs) > 0 {
			if status.Self != nil && status.Self.DNSName != "" {
				hostname = strings.TrimSuffix(status.Self.DNSName, ".")
			}
			out := map[string]string{"state": "running", "self": hostname}
			if status.Self != nil {
				if status.Self.Online {
					out["online"] = "true"
				} else {
					out["online"] = "false"
				}
				if profile, ok := status.User[status.Self.UserID]; ok {
					account := strings.TrimSpace(profile.LoginName)
					if account == "" {
						account = strings.TrimSpace(profile.DisplayName)
					}
					if account != "" {
						out["account"] = account
					}
				}
				if status.Self.Tags != nil && status.Self.Tags.Len() > 0 {
					out["selfTagged"] = "true"
				}
			}
			if status.CurrentTailnet != nil {
				tailnet := strings.TrimSpace(status.CurrentTailnet.MagicDNSSuffix)
				if tailnet == "" {
					tailnet = strings.TrimSpace(status.CurrentTailnet.Name)
				}
				if tailnet != "" {
					out["tailnet"] = tailnet
				}
			}
			return out
		}
	case ipn.Stopped.String():
		return map[string]string{"state": "error"}
	}
	return map[string]string{"state": "starting"}
}

// tailnetRefreshWait bounds how long a manual refresh waits for Tailscale before answering with the last list.
const tailnetRefreshWait = 8 * time.Second

// A manual refresh wakes the poller and waits for a usable status, including after an iOS foreground resume.
func (h *hub) refreshTailnet(ctx context.Context) {
	result := make(chan bool, 1)
	for ctx.Err() == nil {
		select {
		case h.tailnetChecks <- result:
		case <-h.tailnetDone:
			return
		case <-ctx.Done():
			return
		}
		select {
		case ready := <-result:
			if ready {
				return
			}
		case <-h.tailnetDone:
			return
		case <-ctx.Done():
			return
		}
		sleepCtx(ctx, time.Second)
	}
}

// Read and publish the current backend state and peers together.
func watchTailnet(ctx context.Context, readStatus func(context.Context) (*ipnstate.Status, error), h *hub, hostname string) {
	state := map[string]string{"state": "starting"}
	list := []phone{}
	var check chan bool
	for ctx.Err() == nil {
		probe, cancel := context.WithTimeout(ctx, 2*time.Second)
		status, err := readStatus(probe)
		cancel()
		next := []phone{}
		ready := false
		if err == nil {
			state = tailnetState(status, hostname)
			phase := state["state"]
			// Tailscale may still report Running with its previous peer map while its map stream reconnects.
			ready = phase != "starting" && (phase != "running" || status.Self != nil && status.Self.Online)
			if phase == "running" && status.Self != nil && status.Self.UserID != 0 {
				selfTagged := status.Self.Tags != nil && status.Self.Tags.Len() > 0
				filtered := 0
				for _, p := range status.Peer {
					if !strings.HasPrefix(strings.ToLower(p.HostName), "dd-remote-") || isController(p.HostName) {
						continue
					}
					// The Android transport accepts personal devices owned by the same user.
					if selfTagged || p.UserID != status.Self.UserID || p.ShareeNode || p.AltSharerUserID != 0 ||
						(p.Tags != nil && p.Tags.Len() != 0) {
						filtered++
						continue
					}
					ip := phoneAddress(p.TailscaleIPs)
					if ip.IsValid() {
						next = append(next, phone{
							Name:        p.HostName,
							IP:          ip.String(),
							Online:      p.Online,
							TailnetPeer: true,
							Route:       tailnetRoute(p),
						})
					}
				}
				if filtered > 0 {
					state["filteredPeers"] = strconv.Itoa(filtered)
				}
				sort.Slice(next, func(i, j int) bool { return next[i].Name < next[j].Name })
			}
		} else {
			next = slices.Clone(list)
			for i := range next {
				next[i].Route = ""
			}
		}
		list = next
		h.setTailnet(state, list)
		if check != nil {
			check <- ready
			check = nil
		}
		timer := time.NewTimer(3 * time.Second)
		select {
		case check = <-h.tailnetChecks:
		case <-timer.C:
		case <-ctx.Done():
		}
		timer.Stop()
	}
}

// ---- loopback proxy to one phone

type proxy struct {
	port      int
	name      string
	secret    string
	listener  net.Listener
	transport *http.Transport
	server    *http.Server
	cancel    context.CancelFunc
	idle      *time.Timer // Owned by proxySet.mu.
	inFlight  int         // Owned by proxySet.mu.
	routeMu   sync.Mutex

	mu           sync.Mutex
	target       *url.URL
	authCodes    map[string]time.Time
	nextProbe    time.Time
	probeRunning bool
	active       int
}

// issueAuthCode mints a single-use short-lived URL token for /_dd_auth so the HttpOnly cookie secret never appears in a URL.
func (p *proxy) issueAuthCode() string {
	now := time.Now()
	code := randomHex(32)
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.authCodes == nil {
		p.authCodes = map[string]time.Time{}
	}
	for k, exp := range p.authCodes {
		if !now.Before(exp) {
			delete(p.authCodes, k)
		}
	}
	if len(p.authCodes) >= 16 {
		var oldestKey string
		var oldestExp time.Time
		for k, exp := range p.authCodes {
			if oldestKey == "" || exp.Before(oldestExp) {
				oldestKey, oldestExp = k, exp
			}
		}
		if oldestKey != "" {
			delete(p.authCodes, oldestKey)
		}
	}
	p.authCodes[code] = now.Add(2 * time.Minute)
	return code
}

func (p *proxy) consumeAuthCode(got string) bool {
	if got == "" {
		return false
	}
	now := time.Now()
	p.mu.Lock()
	defer p.mu.Unlock()
	matched := ""
	for k, exp := range p.authCodes {
		if !now.Before(exp) {
			delete(p.authCodes, k)
			continue
		}
		if subtle.ConstantTimeCompare([]byte(got), []byte(k)) == 1 {
			matched = k
		}
	}
	if matched == "" {
		return false
	}
	delete(p.authCodes, matched)
	return true
}

// Tailscale can discover a direct path while the page is already loading over DERP.
// Coalesce the page launch and control-socket retries for the same phone.
func (p *proxy) probePath(ps *proxySet, networkChanged bool) {
	now := time.Now()
	p.mu.Lock()
	ip, _ := netip.ParseAddr(p.target.Hostname())
	tailcat := ps.accountless != nil && accountlessPrefix.Contains(ip)
	tailnet := ps.server != nil && tsaddr.IsTailscaleIP(ip) && !ps.hub.localRoute(ip)
	if (!tailcat && !tailnet) || p.probeRunning ||
		((networkChanged || tailcat) && p.active == 0) ||
		(!networkChanged && now.Before(p.nextProbe)) {
		p.mu.Unlock()
		return
	}
	p.probeRunning = true
	p.nextProbe = now.Add(12 * time.Second)
	p.mu.Unlock()

	go func() {
		defer func() {
			p.mu.Lock()
			p.probeRunning = false
			p.mu.Unlock()
		}()
		ctx, cancel := context.WithTimeout(context.Background(), 9*time.Second)
		defer cancel()
		if tailcat {
			ps.accountless.probePath(ctx, ip.String())
			return
		}
		client, err := ps.server.LocalClient()
		if err != nil {
			return
		}
		probeDirectPath(ctx, time.Second, func(ctx context.Context) (*ipnstate.PingResult, error) {
			return client.Ping(ctx, ip, tailcfg.PingDisco)
		})
	}()
}

// Recheck relayed sessions even when the WebSocket survives the other device switching networks.
func (p *proxy) watchPath(ctx context.Context, ps *proxySet) {
	tick := time.NewTicker(15 * time.Second)
	defer tick.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-tick.C:
			p.probePath(ps, false)
		}
	}
}

func probeDirectPath(ctx context.Context, interval time.Duration, ping func(context.Context) (*ipnstate.PingResult, error)) string {
	tick := time.NewTicker(interval)
	defer tick.Stop()
	path := ""
	for ctx.Err() == nil {
		probe, cancel := context.WithTimeout(ctx, 1500*time.Millisecond)
		result, err := ping(probe)
		cancel()
		if err == nil && result != nil && result.Err == "" {
			if result.Endpoint != "" {
				return "direct"
			}
			if result.DERPRegionID != 0 {
				path = "derp"
			}
		}
		select {
		case <-ctx.Done():
			return path
		case <-tick.C:
		}
	}
	return path
}

type proxySet struct {
	mu             sync.Mutex
	dir            string
	bgCtx          context.Context
	server         *tsnet.Server
	dialFn         func(ctx context.Context, network, addr string) (net.Conn, error)
	byIP           map[netip.Addr]*proxy
	hub            *hub
	tokens         *tokenStore
	shellOrigin    string
	accountless    *accountlessStore
	derpCache      *derpMapCache
	tailcatPairing tailcatPairing
	closed         bool
	pins           map[string]string    // Immutable between writes, accessed under mu.
	lastUsed       map[string]time.Time // Most recent successful route selection per IP, accessed under mu.
	ports          map[string]int       // Retains each page's browser storage, accessed under mu.
	selected       netip.Addr        // The last tunnel opened by the controller window.
}

func (ps *proxySet) dial(ctx context.Context, network, addr string) (net.Conn, error) {
	if ps.dialFn != nil {
		return ps.dialFn(ctx, network, addr)
	}
	if endpoint, err := netip.ParseAddrPort(addr); err == nil {
		if ps.hub.localRoute(endpoint.Addr()) {
			return dialLan(ctx, network, addr)
		}
		if accountlessPrefix.Contains(endpoint.Addr()) {
			if ps.accountless == nil || network != "tcp" || strconv.Itoa(int(endpoint.Port())) != phonePort {
				return nil, errors.New("invalid accountless endpoint")
			}
			return ps.accountless.dial(ctx, endpoint.Addr().String(), endpoint.Port())
		}
	}
	return ps.server.Dial(ctx, network, addr)
}

func proxyCookieName(port int) string {
	return fmt.Sprintf("dd_proxy_%d", port)
}

// proxyAuthMiddleware restricts a per-phone loopback proxy exclusively to the desktop shell WebView:
// initial navigation redeems a single-use /_dd_auth?k=<code> token for a distinct per-port HttpOnly SameSite=Strict
// session cookie, blocking other local processes and browsers on the machine from reaching the phone tunnel.
func proxyAuthMiddleware(proxyHost, proxyOrigin, shellOrigin, cookieName, cookieSecret string, consumeAuth func(string) bool, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !allowedHost(r.Host, proxyHost) {
			http.Error(w, "forbidden host", http.StatusForbidden)
			return
		}
		if !allowedProxyOrigin(r.Method, r.Header.Get("Origin"), proxyOrigin, shellOrigin) {
			http.Error(w, "forbidden origin", http.StatusForbidden)
			return
		}
		if sfs := strings.ToLower(strings.TrimSpace(r.Header.Get("Sec-Fetch-Site"))); sfs != "" {
			dest := strings.ToLower(strings.TrimSpace(r.Header.Get("Sec-Fetch-Dest")))
			iframeNav := r.Method == http.MethodGet && (r.URL.Path == "/_dd_auth" || r.URL.Path == "/") && (dest == "" || dest == "iframe")
			if sfs != "same-origin" && !(iframeNav && (sfs == "same-site" || sfs == "none")) {
				http.Error(w, "forbidden site", http.StatusForbidden)
				return
			}
		}
		if r.URL.Path == "/_dd_auth" {
			if r.Method != http.MethodGet {
				http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
				return
			}
			got := r.URL.Query().Get("k")
			if consumeAuth == nil || !consumeAuth(got) {
				http.Error(w, "forbidden", http.StatusForbidden)
				return
			}
			http.SetCookie(w, &http.Cookie{
				Name:     cookieName,
				Value:    cookieSecret,
				Path:     "/",
				HttpOnly: true,
				SameSite: http.SameSiteStrictMode,
			})
			w.Header().Set("Cache-Control", "no-store")
			http.Redirect(w, r, "/", http.StatusFound)
			return
		}
		c, err := r.Cookie(cookieName)
		if err != nil || subtle.ConstantTimeCompare([]byte(c.Value), []byte(cookieSecret)) != 1 {
			http.Error(w, "forbidden", http.StatusForbidden)
			return
		}
		r.Header.Del("Cookie")
		next.ServeHTTP(w, r)
	})
}

// probeKey completes a TLS-only handshake with the phone (sending zero HTTP bytes) to read its SPKI SHA-256
// so the owner can verify the code in the trusted desktop shell before any remote HTML/JS is loaded.
func (ps *proxySet) probeKey(ctx context.Context, ip string) (string, error) {
	return ps.probePairKey(ctx, ip, "")
}

func (ps *proxySet) probePairKey(ctx context.Context, ip, channel string) (string, error) {
	addr, target, err := phoneTarget(ip)
	if err != nil {
		return "", err
	}
	rawConn, err := ps.pairDial(channel)(ctx, "tcp", target.Host)
	if err != nil {
		return "", err
	}
	defer rawConn.Close()
	if deadline, ok := ctx.Deadline(); ok {
		_ = rawConn.SetDeadline(deadline)
	}
	var gotPin string
	tlsConn := tls.Client(rawConn, &tls.Config{
		MinVersion:         tls.VersionTLS12,
		InsecureSkipVerify: true,
		VerifyPeerCertificate: func(raw [][]byte, _ [][]*x509.Certificate) error {
			if len(raw) == 0 {
				return errors.New("no certificate")
			}
			cert, err := x509.ParseCertificate(raw[0])
			if err != nil {
				return err
			}
			sum := sha256.Sum256(cert.RawSubjectPublicKeyInfo)
			gotPin = hex.EncodeToString(sum[:])
			return nil
		},
	})
	if err := tlsConn.HandshakeContext(ctx); err != nil {
		return "", err
	}
	_ = addr
	if !isValidSha256Hex(gotPin) {
		return "", errors.New("missing phone key")
	}
	return gotPin, nil
}

func allowedProxyOrigin(method, origin, proxyOrigin, shellOrigin string) bool {
	if method != http.MethodGet && method != http.MethodHead {
		return origin != "" && strings.EqualFold(origin, proxyOrigin)
	}
	if origin == "" {
		return true
	}
	return strings.EqualFold(origin, proxyOrigin) || (shellOrigin != "" && strings.EqualFold(origin, shellOrigin))
}

func hardenProxyResponse(resp *http.Response, shellOrigin string) {
	resp.Header.Del("Set-Cookie")
	resp.Header.Del("Clear-Site-Data")
	resp.Header.Del("Refresh")
	if resp.StatusCode >= 300 && resp.StatusCode < 400 {
		resp.Header.Del("Location")
	}
	resp.Header.Set("X-Content-Type-Options", "nosniff")
	resp.Header.Set("Referrer-Policy", "no-referrer")
	resp.Header.Set("Permissions-Policy", "clipboard-read=(), clipboard-write=(), camera=(), microphone=(), geolocation=()")
	ancestors := "'none'"
	if shellOrigin != "" {
		ancestors = shellOrigin
	}
	// Always enforce the controller's own strict CSP rather than inheriting upstream directives.
	resp.Header.Set("Content-Security-Policy",
		"default-src 'self'; img-src 'self' blob: data:; media-src 'self' blob:; style-src 'self'; script-src 'self'; connect-src 'self' ws: wss:; object-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors "+ancestors)
}

func (ps *proxySet) networkChanged() {
	ps.mu.Lock()
	defer ps.mu.Unlock()
	for _, p := range ps.byIP {
		p.probePath(ps, true)
	}
}

func (p *proxy) close() {
	p.cancel()
	_ = p.server.Close()
	_ = p.listener.Close()
	p.transport.CloseIdleConnections()
}

func (ps *proxySet) closeAll() {
	ps.tailcatPairing.stop("")
	if ps.accountless != nil {
		defer ps.accountless.resetClients(true)
	}
	ps.mu.Lock()
	ps.closed = true
	list := ps.byIP
	ps.byIP = nil
	for _, p := range list {
		if p.idle != nil {
			p.idle.Stop()
		}
	}
	ps.mu.Unlock()
	for _, p := range list {
		p.close()
	}
}

const proxyIdleTimeout = 2 * time.Minute

// Idle callbacks check the current deadline under the same lock used to admit requests.
func (ps *proxySet) armIdle(addr netip.Addr, p *proxy) {
	if p.idle != nil {
		p.idle.Stop()
		p.idle = nil
	}
	if addr == ps.selected {
		return
	}
	var timer *time.Timer
	timer = time.AfterFunc(proxyIdleTimeout, func() {
		ps.mu.Lock()
		if ps.byIP[addr] != p || p.inFlight != 0 || p.idle != timer {
			ps.mu.Unlock()
			return
		}
		delete(ps.byIP, addr)
		ps.mu.Unlock()
		p.close()
	})
	p.idle = timer
}

func (ps *proxySet) selectProxy(addr netip.Addr, p *proxy) {
	previous := ps.selected
	ps.selected = addr
	ps.armIdle(addr, p)
	if old := ps.byIP[previous]; old != nil && old != p {
		ps.armIdle(previous, old)
	}
}

// Reuse the phone's browser origin when available, and let the OS assign new ports.
func (ps *proxySet) listen(ip string) (net.Listener, error) {
	file := filepath.Join(ps.dir, "ports.json")
	if ps.ports == nil {
		ps.ports = map[string]int{}
		if data, err := os.ReadFile(file); err == nil {
			var saved map[string]int
			if json.Unmarshal(data, &saved) == nil {
				for address, port := range saved {
					if port >= 1024 && port <= 65535 {
						ps.ports[address] = port
					}
				}
			}
		}
	}
	if port := ps.ports[ip]; port != 0 {
		if ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", port)); err == nil {
			return ln, nil
		}
	}
	reserved := make(map[int]bool, len(ps.ports))
	for _, port := range ps.ports {
		reserved[port] = true
	}
	// Keep collisions bound until the next attempt so the OS cannot offer them again in this allocation.
	var collisions []net.Listener
	defer func() {
		for _, ln := range collisions {
			ln.Close()
		}
	}()
	for {
		ln, err := net.Listen("tcp", "127.0.0.1:0")
		if err != nil {
			return nil, err
		}
		port := ln.Addr().(*net.TCPAddr).Port
		if reserved[port] {
			collisions = append(collisions, ln)
			continue
		}
		ps.ports[ip] = port
		data, _ := json.Marshal(ps.ports)
		_ = writeFileAtomic(file, data, 0o600)
		return ln, nil
	}
}

func phoneEndpoint(addr netip.Addr) bool {
	return tsaddr.IsTailscaleIP(addr) || lanAddress(addr) || accountlessPrefix.Contains(addr)
}

func phoneTarget(ip string) (netip.Addr, *url.URL, error) {
	addr, err := netip.ParseAddr(ip)
	if err != nil || addr.Zone() != "" || !phoneEndpoint(addr) {
		return netip.Addr{}, nil, errors.New("invalid device address")
	}
	return addr, &url.URL{Scheme: "https", Host: net.JoinHostPort(addr.String(), phonePort)}, nil
}

func (ps *proxySet) open(ip, name string) (int, string, error) {
	addr, target, err := phoneTarget(ip)
	if err != nil {
		return 0, "", err
	}
	ip = addr.String()
	ps.mu.Lock()
	defer ps.mu.Unlock()
	expected := ps.pinsLocked()[ip]
	if ps.closed || expected == "" {
		return 0, "", errors.New("device proxy is unavailable")
	}
	if p, ok := ps.byIP[addr]; ok {
		ps.selectProxy(addr, p)
		p.probePath(ps, false)
		return p.port, p.issueAuthCode(), nil
	}
	ln, err := ps.listen(ip)
	if err != nil {
		return 0, "", err
	}
	p := &proxy{listener: ln, name: name, target: target}
	rp := &httputil.ReverseProxy{}
	tlsSessions := tls.NewLRUClientSessionCache(16)
	transport := &http.Transport{
		DialTLSContext: func(ctx context.Context, network, address string) (net.Conn, error) {
			host, _, _ := net.SplitHostPort(address)
			endpoint, _ := netip.ParseAddr(host)
			timeout := 10 * time.Second
			if accountlessPrefix.Contains(endpoint) {
				// Leave room for Tailcat's up-to-10s relay handshake plus WireGuard, TCP, and TLS on weak links.
				timeout = 18 * time.Second
			}
			ctx, cancel := context.WithTimeout(ctx, timeout)
			defer cancel()
			rawConn, err := ps.dial(ctx, network, address)
			if err != nil {
				return nil, err
			}
			conn := tls.Client(rawConn, &tls.Config{
				MinVersion:         tls.VersionTLS12,
				InsecureSkipVerify: true,
				ClientSessionCache: tlsSessions,
				VerifyPeerCertificate: func(raw [][]byte, _ [][]*x509.Certificate) error {
					// A changed alternate address never triggers an identity replacement for the original address.
					if host == ip {
						if err := ps.pin(ip, raw); err != nil {
							return err
						}
					}
					return verifyPhoneKey(expected, raw)
				},
			})
			if err := conn.HandshakeContext(ctx); err != nil {
				rawConn.Close()
				return nil, err
			}
			return conn, nil
		},
		ResponseHeaderTimeout: 15 * time.Second,
	}
	rp.Transport = transport
	rp.Rewrite = func(request *httputil.ProxyRequest) {
		p.mu.Lock()
		target := p.target
		p.mu.Unlock()
		request.SetURL(target)
		if request.In.Header.Get("Origin") != "" {
			request.Out.Header.Set("Origin", "https://"+target.Host)
		}
	}
	port := ln.Addr().(*net.TCPAddr).Port
	proxyHost := fmt.Sprintf("127.0.0.1:%d", port)
	proxyOrigin := "http://" + proxyHost
	secret := randomHex(32)
	cookieName := proxyCookieName(port)
	rp.ModifyResponse = func(resp *http.Response) error {
		hardenProxyResponse(resp, ps.shellOrigin)
		return nil
	}
	rp.ErrorHandler = func(w http.ResponseWriter, r *http.Request, err error) {
		// A phone that restarted leaves pooled connections to its old server that never answer;
		// drop them so the next request dials the phone again instead of waiting on a dead one.
		transport.CloseIdleConnections()
		w.WriteHeader(http.StatusBadGateway)
	}
	p.port, p.secret, p.transport = port, secret, transport
	ps.byIP[addr] = p
	ps.selectProxy(addr, p)
	p.probePath(ps, false)
	inner := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		ps.mu.Lock()
		if ps.byIP[addr] != p {
			ps.mu.Unlock()
			http.Error(w, "proxy closed", http.StatusServiceUnavailable)
			return
		}
		p.inFlight++
		ps.mu.Unlock()
		defer func() {
			ps.mu.Lock()
			p.inFlight--
			if ps.byIP[addr] == p && p.inFlight == 0 {
				ps.armIdle(addr, p)
			}
			ps.mu.Unlock()
		}()
		if r.URL.Path == "/ws" && strings.EqualFold(r.Header.Get("Upgrade"), "websocket") {
			p.mu.Lock()
			p.active++
			p.mu.Unlock()
			defer func() {
				p.mu.Lock()
				p.active--
				p.mu.Unlock()
			}()
			if ps.server != nil || ps.accountless != nil {
				p.probePath(ps, false)
				go p.watchPath(r.Context(), ps)
			}
		}
		rp.ServeHTTP(w, r)
	})
	var ctx context.Context
	ctx, p.cancel = context.WithCancel(context.Background())
	p.server = &http.Server{
		Handler:           proxyAuthMiddleware(proxyHost, proxyOrigin, ps.shellOrigin, cookieName, secret, p.consumeAuthCode, inner),
		ReadHeaderTimeout: 10 * time.Second,
		BaseContext:       func(net.Listener) context.Context { return ctx },
	}
	go p.server.Serve(ln)
	return port, p.issueAuthCode(), nil
}

type pinnedPhone struct {
	IP   string `json:"ip"`
	Pin  string `json:"pin"`
	Name string `json:"name,omitempty"`
}

func (ps *proxySet) allPins() []pinnedPhone {
	ps.mu.Lock()
	pins := ps.pinsLocked()
	names := map[string]string{}
	for addr, p := range ps.byIP {
		if p.name != "" {
			names[addr.String()] = p.name
		}
	}
	ps.mu.Unlock()

	out := make([]pinnedPhone, 0, len(pins))
	for ip, pin := range pins {
		name := ""
		if ps.hub != nil {
			name = ps.hub.phoneName(ip)
		}
		if name == "" {
			name = names[ip]
		}
		out = append(out, pinnedPhone{IP: ip, Pin: pin, Name: name})
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Name != out[j].Name {
			return out[i].Name < out[j].Name
		}
		return out[i].IP < out[j].IP
	})
	return out
}

// resetPin updates an address binding or forgets the device across all of its verified addresses.
func (ps *proxySet) resetPin(ip, newPin string, forget bool) error {
	return ps.bindPin(ip, newPin, forget, "")
}

func (ps *proxySet) bindPin(ip, newPin string, forget bool, channel string) error {
	addr, err := netip.ParseAddr(strings.TrimSpace(ip))
	if err != nil || addr.Zone() != "" || !phoneEndpoint(addr) {
		return errors.New("invalid device address")
	}
	norm := addr.String()
	clean := strings.ToLower(strings.TrimSpace(newPin))
	if !forget && !isValidSha256Hex(clean) {
		return errors.New("invalid key fingerprint")
	}
	file := filepath.Join(ps.dir, "keys.json")
	ps.mu.Lock()
	pins := maps.Clone(ps.pinsLocked())
	old := pins[norm]
	affected := []netip.Addr{addr}
	if forget {
		delete(pins, norm)
		for ip, pin := range pins {
			if old != "" && pin == old {
				delete(pins, ip)
				if other, err := netip.ParseAddr(ip); err == nil {
					affected = append(affected, other)
				}
			}
		}
	} else {
		pins[norm] = clean
	}
	if ps.tokens != nil && isValidSha256Hex(old) && !slices.Contains(slices.Collect(maps.Values(pins)), old) {
		if err := ps.tokens.set(old, ""); err != nil {
			ps.mu.Unlock()
			return err
		}
	}
	// Store the route with the pin so a restart cannot silently change which
	// network a manually paired 100.x address uses.
	stored := make(map[string]string, len(pins))
	for ip, pin := range pins {
		a, _ := netip.ParseAddr(ip)
		local := ps.hub.localRoute(a)
		if a == addr && channel != "" {
			local = channel == "lan"
		}
		if virtualAddress(a) && local {
			ip = "lan:" + ip
		}
		stored[ip] = pin
	}
	data, _ := json.Marshal(stored)
	if err := writeFileAtomic(file, data, 0o600); err != nil {
		ps.mu.Unlock()
		return err
	}
	ps.pins = pins
	if ps.hub != nil {
		for _, a := range affected {
			if _, ok := stored["lan:"+a.String()]; ok {
				ps.hub.virtualLAN.Store(a, struct{}{})
			} else {
				ps.hub.virtualLAN.Delete(a)
			}
		}
	}
	var closing []*proxy
	for _, addr := range affected {
		p := ps.byIP[addr]
		if p != nil {
			delete(ps.byIP, addr)
			if p.idle != nil {
				p.idle.Stop()
			}
			closing = append(closing, p)
		}
	}
	ps.mu.Unlock()
	if ps.hub != nil && (forget || old != clean) {
		cleared := make([]string, 0, len(affected))
		for _, addr := range affected {
			cleared = append(cleared, addr.String())
		}
		ps.hub.clearPresence(cleared...)
	}
	for _, p := range closing {
		p.close()
	}
	if forget && ps.accountless != nil {
		for _, removed := range affected {
			if accountlessPrefix.Contains(removed) {
				if err := ps.accountless.put(removed.String(), accountlessPeer{}); err != nil {
					return err
				}
				if ps.hub != nil {
					ps.hub.rememberAccountless(phone{IP: removed.String()})
				}
			}
		}
	}
	if ps.hub != nil {
		for _, addr := range affected {
			ip := addr.String()
			ps.hub.push(map[string]any{"type": "phone_pin", "ip": ip, "pin": pins[ip]})
		}
	}
	return nil
}

func (ps *proxySet) writeToken(ip, expected, token string) error {
	addr, _, err := phoneTarget(strings.TrimSpace(ip))
	if err != nil {
		return err
	}
	ps.mu.Lock()
	defer ps.mu.Unlock()
	pin := ps.pinsLocked()[addr.String()]
	if expected != "" && pin != expected {
		return errors.New("device identity changed before pairing completed")
	}
	if err := ps.tokens.set(pin, token); err != nil {
		return err
	}
	if ps.hub != nil {
		ps.hub.wakePresence()
	}
	return nil
}

// pinFor returns the verified SHA-256 hex of the phone's TLS public key (SPKI), or empty if not yet seen.
func (ps *proxySet) pinFor(ip string) string {
	addr, err := netip.ParseAddr(strings.TrimSpace(ip))
	if err != nil || addr.Zone() != "" || !phoneEndpoint(addr) {
		return ""
	}
	norm := addr.String()
	ps.mu.Lock()
	defer ps.mu.Unlock()
	return ps.pinsLocked()[norm]
}

func (ps *proxySet) pinsLocked() map[string]string {
	if ps.pins == nil {
		var stored map[string]string
		if data, err := os.ReadFile(filepath.Join(ps.dir, "keys.json")); err == nil && json.Unmarshal(data, &stored) == nil {
			ps.pins = make(map[string]string, len(stored))
			for ip, pin := range stored {
				if raw, ok := strings.CutPrefix(ip, "lan:"); ok {
					addr, err := netip.ParseAddr(raw)
					if err != nil || !virtualAddress(addr) || ps.hub == nil {
						continue
					}
					ps.hub.virtualLAN.Store(addr, struct{}{})
					ip = addr.String()
				}
				ps.pins[ip] = pin
			}
		}
		if ps.pins == nil {
			ps.pins = map[string]string{}
		}
	}
	return ps.pins
}

func verifyPhoneKey(expected string, raw [][]byte) error {
	if len(raw) == 0 {
		return errors.New("no certificate")
	}
	cert, err := x509.ParseCertificate(raw[0])
	if err != nil {
		return err
	}
	sum := sha256.Sum256(cert.RawSubjectPublicKeyInfo)
	if subtle.ConstantTimeCompare([]byte(expected), []byte(hex.EncodeToString(sum[:]))) != 1 {
		return errors.New("phone identity changed")
	}
	return nil
}

// pin strictly verifies each phone's public key against the owner-confirmed pin in keys.json.
// No blind TOFU: an unpinned phone must first be probed and confirmed by the owner in the desktop shell.
func (ps *proxySet) pin(ip string, raw [][]byte) error {
	if len(raw) == 0 {
		return errors.New("no certificate")
	}
	cert, err := x509.ParseCertificate(raw[0])
	if err != nil {
		return err
	}
	sum := sha256.Sum256(cert.RawSubjectPublicKeyInfo)
	got := hex.EncodeToString(sum[:])
	ps.mu.Lock()
	want, ok := ps.pinsLocked()[ip]
	if !ok || want == "" {
		ps.mu.Unlock()
		return errors.New("the phone's key is not trusted yet")
	}
	if subtle.ConstantTimeCompare([]byte(want), []byte(got)) != 1 {
		name := ""
		if addr, err := netip.ParseAddr(ip); err == nil {
			if p := ps.byIP[addr]; p != nil {
				name = p.name
			}
		}
		ps.mu.Unlock()
		if name == "" && ps.hub != nil {
			name = ps.hub.phoneName(ip)
		}
		if ps.hub != nil {
			ps.hub.push(map[string]any{"type": "pin_mismatch", "ip": ip, "name": name, "oldPin": want, "newPin": got})
		}
		return errors.New("the phone's key changed")
	}

	ps.mu.Unlock()
	return nil
}
