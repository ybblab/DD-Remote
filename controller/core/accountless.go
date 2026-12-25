// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package core

import (
	"context"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"maps"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/tailscale/tailcat"
	"tailscale.com/types/key"
)

// A private identifier for the local proxy. It is never assigned to an interface or dialed on the network.
var accountlessPrefix = netip.MustParsePrefix("fd58:2f32:835b:4ff2::/64")

func accountlessID(pin string) netip.Addr {
	addr := accountlessPrefix.Addr().As16()
	if len(pin) >= 16 {
		_, _ = hex.Decode(addr[8:], []byte(pin[:16]))
	}
	return netip.AddrFrom16(addr)
}

type accountlessPeer struct {
	Phone phone
	Addr  tailcat.Addr
	Key   key.NodePrivate
}

type accountlessClient struct {
	*tailcat.Client
	lastReceived atomic.Int64
}

func (c *accountlessClient) received() { c.lastReceived.Store(time.Now().UnixNano()) }

func (c *accountlessClient) recentlyReceived() bool {
	return time.Since(time.Unix(0, c.lastReceived.Load())) < 10*time.Second
}

type accountlessConn struct {
	net.Conn
	client *accountlessClient
}

func (c *accountlessConn) Read(p []byte) (int, error) {
	n, err := c.Conn.Read(p)
	if n > 0 {
		c.client.received()
	}
	return n, err
}

type accountlessStore struct {
	hub     *hub
	mu      sync.Mutex
	file    string
	box     *sealBox
	peers   map[string]accountlessPeer
	clients    map[string]*accountlessClient
	misses     map[string]int // Failed presence checks in a row of the current client.
	pathMisses map[string]int // Consecutive direct-path probes with no reply.
	closed     bool
}

// presenceMissLimit is how many presence checks in a row may fail before the client is rebuilt. A client that
// keeps failing is usually stuck on sockets or a relay session from before a sleep or a phone restart.
const presenceMissLimit = 3

// pathMissLimit is how many consecutive failed path probes reset a cached "direct" state back to unknown
// so video falls back to conservative relay limits instead of overflowing a downgraded link.
const pathMissLimit = 2

func openAccountlessStore(dir string, secret []byte, hub *hub) (*accountlessStore, error) {
	box, err := newSealBox(secret, "accountless-devices")
	if err != nil {
		return nil, err
	}
	s := &accountlessStore{hub: hub, file: filepath.Join(dir, "accountless.sealed"), box: box,
		peers: map[string]accountlessPeer{}, clients: map[string]*accountlessClient{},
		misses: map[string]int{}, pathMisses: map[string]int{}}
	data, err := os.ReadFile(s.file)
	if errors.Is(err, os.ErrNotExist) {
		return s, nil
	}
	if err != nil {
		return nil, err
	}
	if raw, err := box.open(data); err == nil {
		defer clear(raw)
		if err := json.Unmarshal(raw, &s.peers); err != nil {
			return nil, err
		}
	}
	return s, nil
}

func (s *accountlessStore) put(id string, peer accountlessPeer) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.closed {
		return net.ErrClosed
	}
	next := maps.Clone(s.peers)
	if peer.Addr == "" {
		delete(next, id)
	} else {
		peer.Phone.Online = false
		next[id] = peer
	}
	data, err := json.Marshal(next)
	if err != nil {
		return err
	}
	defer clear(data)
	if err := writeFileAtomic(s.file, s.box.seal(data), 0o600); err != nil {
		return err
	}
	s.peers = next
	if client := s.clients[id]; client != nil {
		delete(s.clients, id)
		delete(s.pathMisses, id)
		s.hub.setTailcatPath(id, "")
		_ = client.Close()
	}
	return nil
}

func (s *accountlessStore) client(id string) (*accountlessClient, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	peer, ok := s.peers[id]
	if !ok || s.closed {
		return nil, errors.New("unknown accountless device")
	}
	client := s.clients[id]
	if client == nil {
		client = &accountlessClient{Client: &tailcat.Client{
			Server: peer.Addr,
			Key:    peer.Key,
			Logf: tailcatDiagLogger(func(line string) {
				log.Printf("tailcat diag: %s", line)
			}),
		}}
		s.clients[id] = client
		delete(s.misses, id)
		delete(s.pathMisses, id)
	}
	return client, nil
}

func (s *accountlessStore) resetClients(stop bool) {
	s.mu.Lock()
	if stop {
		s.closed = true
	}
	clients := s.clients
	s.clients = make(map[string]*accountlessClient)
	clear(s.misses)
	clear(s.pathMisses)
	for id := range clients {
		s.hub.setTailcatPath(id, "")
	}
	s.mu.Unlock()
	for _, client := range clients {
		_ = client.Close()
	}
}

func (s *accountlessStore) dial(ctx context.Context, id string, port uint16) (net.Conn, error) {
	client, err := s.client(id)
	if err != nil {
		return nil, err
	}
	// Reannounce the peer after an idle period in case the phone restarted or rebound after sleep.
	pinged := false
	var pingMs int64
	if !client.recentlyReceived() && client.DERPRegion() != nil {
		pinged = true
		t0 := time.Now()
		_, err := client.Ping(ctx)
		pingMs = time.Since(t0).Milliseconds()
		if err != nil {
			log.Printf("tailcat dial ping failed region=%s pingMs=%d err=%v", regionCodeOf(client.DERPRegion()), pingMs, err)
			if ctx.Err() != context.Canceled {
				s.notePresence(id, client, false)
			}
			return nil, err
		}
	}
	tDial := time.Now()
	conn, err := client.DialTCPPort(ctx, port)
	dialMs := time.Since(tDial).Milliseconds()
	if err != nil && !pinged && ctx.Err() == nil && client.DERPRegion() != nil {
		// The phone may have locked/rebound within the recent-traffic window; re-handshake once without dropping live streams.
		pinged = true
		t0 := time.Now()
		_, pingErr := client.Ping(ctx)
		pingMs = time.Since(t0).Milliseconds()
		if pingErr == nil {
			tDial = time.Now()
			conn, err = client.DialTCPPort(ctx, port)
			dialMs = time.Since(tDial).Milliseconds()
		}
	}
	if err != nil {
		log.Printf("tailcat dial failed region=%s pingMs=%d dialMs=%d err=%v", regionCodeOf(client.DERPRegion()), pingMs, dialMs, err)
		// A cancelled or slow request must leave the phone's other streams running.
		if ctx.Err() != context.Canceled {
			s.notePresence(id, client, false)
		}
		return nil, err
	}
	if pinged || dialMs >= 500 {
		log.Printf("tailcat dial ok region=%s pingMs=%d dialMs=%d", regionCodeOf(client.DERPRegion()), pingMs, dialMs)
	}
	client.received()
	return &accountlessConn{Conn: conn, client: client}, nil
}

func (s *accountlessStore) dialPresence(ctx context.Context, id string, port uint16) (net.Conn, error) {
	client, err := s.client(id)
	if err != nil {
		return nil, err
	}
	conn, err := presenceDial(ctx, client, port)
	if err == nil {
		client.received()
	}
	if ctx.Err() != context.Canceled {
		s.notePresence(id, client, err == nil)
	}
	return conn, err
}

func presenceDial(ctx context.Context, client *accountlessClient, port uint16) (net.Conn, error) {
	// Until a connection has answered, relay setup still needs the full probe budget.
	if client.lastReceived.Load() == 0 {
		return client.DialTCPPort(ctx, port)
	}
	attempt, cancel := context.WithTimeout(ctx, 3*time.Second)
	conn, err := client.DialTCPPort(attempt, port)
	cancel()
	if err == nil || ctx.Err() != nil {
		return conn, err
	}
	// A restarted host needs a fresh handshake. Keep the shared client and any open streams.
	if _, err := client.Ping(ctx); err != nil {
		return nil, err
	}
	return client.DialTCPPort(ctx, port)
}

// notePresence counts failed presence checks per client and drops a client after presenceMissLimit in a row,
// so a phone that comes back is found again without the owner restarting the app.
func (s *accountlessStore) notePresence(id string, client *accountlessClient, ok bool) {
	s.mu.Lock()
	if s.clients[id] != client {
		s.mu.Unlock()
		return
	}
	// Control, video and HTTPS responses can still work when a separate online check times out.
	if ok || client.recentlyReceived() {
		delete(s.misses, id)
		s.mu.Unlock()
		return
	}
	s.misses[id]++
	if s.misses[id] < presenceMissLimit {
		s.mu.Unlock()
		return
	}
	delete(s.misses, id)
	delete(s.pathMisses, id)
	delete(s.clients, id)
	s.hub.setTailcatPath(id, "")
	s.mu.Unlock()
	_ = client.Close()
}

func (s *accountlessStore) probePath(ctx context.Context, id string) {
	s.mu.Lock()
	client := s.clients[id]
	s.mu.Unlock()
	if client == nil || client.DERPRegion() == nil {
		return
	}
	// A relay reply can arrive before the direct path answers during the same probe.
	// Publish one result so a live encoder doesn't switch quality twice.
	path := probeDirectPath(ctx, time.Second, client.DiscoPing)
	s.recordPathProbe(id, client, path)
}

func (s *accountlessStore) recordPathProbe(id string, client *accountlessClient, path string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.clients[id] != client {
		return
	}
	if path != "" {
		delete(s.pathMisses, id)
		s.hub.setTailcatPath(id, path)
		return
	}
	if s.pathMisses == nil {
		s.pathMisses = map[string]int{}
	}
	s.pathMisses[id]++
	if s.pathMisses[id] >= pathMissLimit {
		delete(s.pathMisses, id)
		s.hub.setTailcatPath(id, "")
	}
}

func (h *hub) setTailcatPath(id, path string) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if p, ok := h.accountless[id]; ok && p.TailcatPath != path {
		p.TailcatPath = path
		h.accountless[id] = p
		h.publishSnapshotLocked()
	}
}

func (s *accountlessStore) recentlyReceived(id string) bool {
	s.mu.Lock()
	client := s.clients[id]
	s.mu.Unlock()
	return client != nil && client.recentlyReceived()
}

var (
	tailcatDiagMatch  = regexp.MustCompile(`(?i)magicsock|disco|derp|stun|call-me-maybe|endpoint|direct|meow|portmap`)
	tailcatDiagRedact = regexp.MustCompile(`(nodekey:|discokey:)([0-9a-f]{12})[0-9a-f]+`)
	tailcatDiagIPv6   = regexp.MustCompile(`\[[0-9a-fA-F:]+\]:[0-9]+`)
	tailcatDiagIPv4   = regexp.MustCompile(`\b(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?\b`)
)

func tailcatDiagLogger(sink func(string)) func(string, ...any) {
	var mu sync.Mutex
	windowStart := time.Now()
	count := 0
	return func(format string, args ...any) {
		msg := fmt.Sprintf(format, args...)
		if strings.Contains(msg, "NetworkMap:") || !tailcatDiagMatch.MatchString(msg) {
			return
		}
		mu.Lock()
		now := time.Now()
		if now.Sub(windowStart) >= time.Minute {
			windowStart = now
			count = 0
		}
		if count >= 40 {
			mu.Unlock()
			return
		}
		count++
		mu.Unlock()
		msg = tailcatDiagRedact.ReplaceAllString(msg, "${1}${2}…")
		msg = tailcatDiagIPv6.ReplaceAllString(msg, "<v6>")
		msg = tailcatDiagIPv4.ReplaceAllString(msg, "<v4>")
		if len(msg) > 220 {
			msg = msg[:220]
		}
		sink(msg)
	}
}

func (h *hub) rememberAccountless(p phone) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if p.Route == "" {
		delete(h.accountless, p.IP)
	} else {
		h.accountless[p.IP] = p
	}
	h.publishSnapshotLocked()
}
