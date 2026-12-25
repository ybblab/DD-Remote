// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package main

import (
	"bufio"
	"bytes"
	"context"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"sync"
	"time"

	"github.com/tailscale/tailcat"
	"tailscale.com/ipn"
	"tailscale.com/types/key"
)

func runAccountless(scanner *bufio.Scanner, dir, target, port, initialInterface string, stateKey []byte) error {
	store, err := openSealedStore(filepath.Join(dir, "accountless-state.sealed"), stateKey)
	if err != nil {
		return err
	}
	var identity tailcat.PrivateKey
	saved, err := store.ReadState("identity")
	if errors.Is(err, ipn.ErrStateNotExist) {
		identity = *tailcat.NewPrivateKey()
	} else if err != nil || json.Unmarshal(saved, &identity) != nil {
		return errors.New("invalid accountless identity")
	}
	clear(saved)
	derpCache := openDERPMapCache(filepath.Join(dir, "derpmap-cache.json"))
	var allowed tailcat.KeySet
	server := &tailcat.Server{
		Key: identity.Private, PresharedKey: identity.Public.PresharedKey,
		AllowClient: allowed.Contains, Logf: tailcatDiagLogger(func(line string) {
			emit(map[string]any{"type": "diag", "msg": line})
		}),
		DERPMapCache: derpCache,
	}
	if len(identity.Public.Region) > 0 {
		server.Region = identity.Public.Region[0]
	}
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	watchParentExit(cancel)
	path := filepath.Join(dir, "interfaces.json")
	initial, _ := os.ReadFile(path)
	ready := make(chan struct{})
	go func() {
		defer cancel()
		stopInvite := func() {}
		defer func() { stopInvite() }()
		keys := map[key.NodePublic]bool{}
		for scanner.Scan() {
			var cmd struct {
				Cmd, DefaultInterface string
				Invite                string
				Keys                  []key.NodePublic
				Rebind                bool
			}
			if json.Unmarshal(scanner.Bytes(), &cmd) != nil {
				continue
			}
			switch cmd.Cmd {
			case "invite":
				if id, err := hex.DecodeString(cmd.Invite); err == nil && len(id) == 16 {
					stopInvite()
					inviteCtx, stop := context.WithTimeout(ctx, 3*time.Minute)
					stopInvite = stop
					go servePairingInvite(inviteCtx, target, cmd.Invite, derpCache)
				}
			case "cancel_invite":
				stopInvite()
			case "allow":
				next := make(map[key.NodePublic]bool, len(cmd.Keys))
				for _, peer := range cmd.Keys {
					next[peer] = true
					allowed.Add(peer)
				}
				for peer := range keys {
					if !next[peer] {
						allowed.Remove(peer)
						// The listener can be starting. Leave session teardown to the phone's
						// revocation listener until Start has finished.
						select {
						case <-ready:
							server.DisconnectClient(peer)
						default:
						}
					}
				}
				keys = next
			case "network":
				current, err := os.ReadFile(path)
				if reason := accountlessRebindReason(cmd.Rebind, cmd.DefaultInterface, initialInterface, initial, current, err); reason != "" {
					// Android's Go network monitor may miss a route change or leave DERP/UDP sockets half-open
					// after Doze or background network blocking. Restart with the same identity to refresh them.
					emit(map[string]any{"type": "rebind", "reason": reason})
					return
				}
			}
		}
	}()
	startup, stopStartup := context.WithTimeout(ctx, 15*time.Second)
	defer stopStartup()
	if err := server.StartContext(startup); err != nil {
		return err
	}
	defer server.Close()
	defer cancel()
	close(ready)
	if len(identity.Public.Region) > 0 {
		go warmDERPMap(ctx, derpCache)
	}
	address := server.TailcatAddr()
	info, err := tailcat.ParseAddr(address)
	if err != nil {
		return err
	}
	if len(identity.Public.Region) == 0 {
		identity.Public = info
		data, err := json.Marshal(identity)
		if err != nil {
			return err
		}
		err = store.WriteState("identity", data)
		clear(data)
		if err != nil {
			return err
		}
	}
	listener, err := server.Listen(ctx, "tcp", ":"+port)
	if err != nil {
		return err
	}
	defer listener.Close()
	go func() { <-ctx.Done(); listener.Close() }()
	emit(map[string]any{"type": "up", "connection": string(address)})
	slots := make(chan struct{}, 64)
	for {
		conn, err := listener.Accept()
		if err != nil {
			if ctx.Err() != nil {
				return nil
			}
			return err
		}
		ra := conn.RemoteAddr()
		if ra == nil {
			conn.Close()
			continue
		}
		peer, ok := server.PeerKey(ra)
		if !ok || !allowed.Contains(peer) {
			conn.Close()
			continue
		}
		select {
		case slots <- struct{}{}:
			go func(c net.Conn) {
				defer func() { <-slots }()
				defer c.Close()
				forwardConnection(c, target)
			}(conn)
		default:
			conn.Close()
		}
	}
}

// shouldRebindAccountless reports whether a "network" command should restart the Tailcat helper.
// An empty default route during a handoff waits for the next active interface; an explicit rebind
// (e.g. leaving Doze or background network unblock) refreshes stale DERP/UDP sockets even if the IP stayed the same.
func shouldRebindAccountless(rebind bool, defaultInterface, initialInterface string, before, after []byte, readErr error) bool {
	return accountlessRebindReason(rebind, defaultInterface, initialInterface, before, after, readErr) != ""
}

func accountlessRebindReason(rebind bool, defaultInterface, initialInterface string, before, after []byte, readErr error) string {
	if defaultInterface == "" {
		return ""
	}
	if defaultInterface != initialInterface || (readErr == nil && routeChanged(before, after, initialInterface)) {
		return "network_changed"
	}
	if rebind {
		return "refresh"
	}
	return ""
}

// routeChanged says whether the default interface's own addresses differ between two interfaces.json snapshots.
// Other interfaces come and go (VPN tools, a second SIM, rotating IPv6 privacy addresses) without touching the
// path this phone is reached on; restarting for them would drop every session for nothing.
func routeChanged(before, after []byte, name string) bool {
	addrs := func(data []byte) ([]string, bool) {
		var entries []ifaceEntry
		if json.Unmarshal(data, &entries) != nil {
			return nil, false
		}
		for _, e := range entries {
			if e.Name == name {
				var list []string
				for _, a := range e.Addrs {
					p, err := netip.ParsePrefix(strings.TrimSpace(a))
					if err != nil || !p.Addr().IsGlobalUnicast() {
						continue
					}
					if p.Addr().Is4() {
						list = append(list, p.Addr().String())
					} else if network, err := p.Addr().Prefix(64); err == nil {
						// Privacy addresses rotate within the same /64; a new network brings a new prefix.
						list = append(list, network.String())
					}
				}
				slices.Sort(list)
				return append(slices.Compact(list), fmt.Sprint(e.Up)), true
			}
		}
		return nil, true
	}
	a, okA := addrs(before)
	b, okB := addrs(after)
	if !okA || !okB {
		return !bytes.Equal(before, after)
	}
	return !slices.Equal(a, b)
}

var (
	diagMatch  = regexp.MustCompile(`(?i)magicsock|disco|derp|stun|call-me-maybe|endpoint|direct|meow|portmap`)
	diagRedact = regexp.MustCompile(`(nodekey:|discokey:)([0-9a-f]{12})[0-9a-f]+`)
	diagIPv6   = regexp.MustCompile(`\[[0-9a-fA-F:]+\]:[0-9]+`)
	diagIPv4   = regexp.MustCompile(`\b(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?\b`)
)

// tailcatDiagLogger forwards only rate-limited P2P/relay diagnostic lines with keys and IP addresses redacted.
func tailcatDiagLogger(sink func(string)) func(string, ...any) {
	var mu sync.Mutex
	windowStart := time.Now()
	count := 0
	return func(format string, args ...any) {
		msg := fmt.Sprintf(format, args...)
		if strings.Contains(msg, "NetworkMap:") || !diagMatch.MatchString(msg) {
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
		msg = diagRedact.ReplaceAllString(msg, "${1}${2}…")
		msg = diagIPv6.ReplaceAllString(msg, "<v6>")
		msg = diagIPv4.ReplaceAllString(msg, "<v4>")
		if len(msg) > 220 {
			msg = msg[:220]
		}
		sink(msg)
	}
}
