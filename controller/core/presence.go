// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package core

import (
	"context"
	"crypto/tls"
	"crypto/x509"
	"errors"
	"net"
	"net/http"
	"net/netip"
	"strconv"
	"sync"
	"time"

	"tailscale.com/net/tsaddr"
)

const presenceLease = 15 * time.Second
const tailcatPresenceLease = 30 * time.Second
const presenceInterval = 5 * time.Second
const presenceRefreshWait = 10 * time.Second

func presenceLeaseFor(ip string) time.Duration {
	addr, _ := netip.ParseAddr(ip)
	if accountlessPrefix.Contains(addr) {
		// Exceeds presenceTimeout(14s) + presenceInterval(5s) so a consistently slow Tailcat device stays online.
		return tailcatPresenceLease
	}
	return presenceLease
}

type presenceResult uint8

const (
	presenceUnconfirmed presenceResult = iota
	presenceConfirmed
	presenceRejected
	presenceUnpaired
)

var errPresenceKey = errors.New("presence host key did not match")

// markPresent counts a phone as online now, as one that just answered pairing, without waiting for the next round.
func (h *hub) markPresent(ip string) {
	h.mu.Lock()
	defer h.mu.Unlock()
	h.markPresentLocked(ip, time.Now())
}

func (h *hub) markPresentLocked(ip string, now time.Time) {
	wasOnline := now.Before(h.presence[ip])
	h.presence[ip] = now.Add(presenceLeaseFor(ip))
	if !wasOnline {
		h.publishSnapshotLocked()
	}
}

// clearPresence drops cached online leases immediately (e.g. when the owner forgets a device).
func (h *hub) clearPresence(ips ...string) {
	h.mu.Lock()
	defer h.mu.Unlock()
	h.presenceGeneration++
	changed := false
	for _, ip := range ips {
		if h.presenceChecking[ip] {
			delete(h.presenceChecking, ip)
			changed = true
		}
		delete(h.presenceChecked, ip)
		if _, ok := h.presence[ip]; ok {
			delete(h.presence, ip)
			changed = true
		}
	}
	if changed {
		h.publishSnapshotLocked()
	}
	h.wakePresence()
}

func (h *hub) wakePresence() {
	select {
	case h.presenceWake <- struct{}{}:
	default:
	}
}

func (h *hub) watchPresence(ctx context.Context, targets func() []string, check func(context.Context, string) presenceResult) {
	type probeDone struct {
		ip     string
		gen    uint64
		result presenceResult
	}
	done := make(chan probeDone, 64)
	inFlight := make(map[string]bool)
	nextDue := make(map[string]time.Time)
	pendingRefresh := make(map[string]bool)
	var refresh chan struct{}
	var wg sync.WaitGroup
	defer wg.Wait()

	launch := func(ip string, gen uint64) {
		inFlight[ip] = true
		wg.Add(1)
		go func() {
			defer wg.Done()
			probe, cancel := context.WithTimeout(ctx, presenceTimeout(ip))
			defer cancel()
			result := check(probe, ip)
			select {
			case done <- probeDone{ip: ip, gen: gen, result: result}:
			case <-ctx.Done():
			}
		}()
	}

	for ctx.Err() == nil {
		addresses := targets()
		active := make(map[string]bool, len(addresses))
		for _, ip := range addresses {
			active[ip] = true
		}

		h.mu.Lock()
		now := time.Now()
		generation := h.presenceGeneration
		changed := h.expireLANLocked(now)
		for ip, until := range h.presence {
			if !now.Before(until) {
				delete(h.presence, ip)
				changed = true
			}
		}
		for _, ip := range addresses {
			if inFlight[ip] {
				continue
			}
			due, hasDue := nextDue[ip]
			force := refresh != nil && pendingRefresh[ip]
			if force || !h.presenceChecked[ip] || !hasDue || !now.Before(due) {
				if force || !h.presenceChecked[ip] {
					h.presenceChecking[ip] = true
					changed = true
				}
				launch(ip, generation)
			}
		}
		if changed {
			h.publishSnapshotLocked()
		}
		// Compute the earliest next wakeup across per-device probe schedules and active lease expirations.
		nextWake := now.Add(presenceInterval)
		for ip := range active {
			if !inFlight[ip] {
				if due, ok := nextDue[ip]; ok && due.Before(nextWake) {
					nextWake = due
				}
			}
		}
		for _, until := range h.presence {
			if until.Before(nextWake) {
				nextWake = until
			}
		}
		h.mu.Unlock()

		for ip := range nextDue {
			if !active[ip] && !inFlight[ip] {
				delete(nextDue, ip)
			}
		}
		for ip := range pendingRefresh {
			if !active[ip] && !inFlight[ip] {
				delete(pendingRefresh, ip)
			}
		}
		if refresh != nil && len(pendingRefresh) == 0 {
			close(refresh)
			refresh = nil
		}

		wait := max(time.Until(nextWake), 0)
		timer := time.NewTimer(wait)
		select {
		case req := <-h.presenceChecks:
			if refresh != nil {
				close(refresh)
			}
			refresh = req
			clear(pendingRefresh)
			for _, ip := range targets() {
				pendingRefresh[ip] = true
			}
		case <-h.presenceWake:
		case ev := <-done:
			delete(inFlight, ev.ip)
			delete(pendingRefresh, ev.ip)
			nextDue[ev.ip] = time.Now().Add(presenceInterval)
			h.mu.Lock()
			checking := h.presenceChecking[ev.ip]
			delete(h.presenceChecking, ev.ip)
			if h.presenceGeneration != ev.gen || ctx.Err() != nil {
				if checking {
					h.publishSnapshotLocked()
				}
				h.mu.Unlock()
				continue
			}
			h.presenceChecked[ev.ip] = true
			// Publish each answer as it arrives. A timeout keeps the last confirmed lease; an identity
			// or authorization rejection invalidates it immediately.
			switch ev.result {
			case presenceConfirmed:
				now := time.Now()
				checking = checking || !now.Before(h.presence[ev.ip])
				h.presence[ev.ip] = now.Add(presenceLeaseFor(ev.ip))
			case presenceRejected, presenceUnpaired:
				if _, ok := h.presence[ev.ip]; ok {
					delete(h.presence, ev.ip)
					checking = true
				}
			}
			if checking {
				h.publishSnapshotLocked()
			}
			h.mu.Unlock()
		case <-timer.C:
		case <-ctx.Done():
		}
		timer.Stop()
	}
}

func presenceTimeout(ip string) time.Duration {
	addr, _ := netip.ParseAddr(ip)
	if accountlessPrefix.Contains(addr) {
		// Covers a 3s fast dial, Tailcat's 10s meow Ping, and TCP/TLS overhead on weak links.
		return 14 * time.Second
	}
	return 6 * time.Second
}

func (h *hub) refreshPresence(ctx context.Context) bool {
	done := make(chan struct{})
	select {
	case h.presenceChecks <- done:
	case <-ctx.Done():
		return false
	}
	select {
	case <-done:
		return true
	case <-ctx.Done():
		return false
	}
}

func (ps *proxySet) presenceTargets() []string {
	ps.mu.Lock()
	pins := ps.pinsLocked()
	ps.mu.Unlock()
	ps.hub.mu.Lock()
	phones := ps.hub.phonesLocked()
	tailnet := ps.hub.state["state"]
	ps.hub.mu.Unlock()
	active := make(map[string]bool, len(phones))
	for _, p := range phones {
		active[p.IP] = true
	}
	targets := make([]string, 0, len(pins))
	for ip, pin := range pins {
		addr, _ := netip.ParseAddr(ip)
		// A paired LAN address can answer before discovery. manual virtual LAN pairings use the system route.
		if ps.tokens != nil && ps.tokens.get(pin) == "" {
			continue
		}
		if active[ip] || ps.hub.localRoute(addr) || (tsaddr.IsTailscaleIP(addr) && (tailnet == "starting" || tailnet == "running")) {
			targets = append(targets, ip)
		}
	}
	return targets
}

func (ps *proxySet) tailcatSessionRecentlyActive(ip string) bool {
	addr, err := netip.ParseAddr(ip)
	if err != nil || !accountlessPrefix.Contains(addr) || ps.accountless == nil {
		return false
	}
	ps.mu.Lock()
	p := ps.byIP[addr]
	ps.mu.Unlock()
	if p == nil {
		return false
	}
	p.mu.Lock()
	active := p.active > 0
	p.mu.Unlock()
	return active && ps.accountless.recentlyReceived(ip)
}

// Ask only previously paired hosts. The response carries no device metadata and renews no remote session.
func (ps *proxySet) checkPresence(ctx context.Context, ip string) presenceResult {
	pin := ps.pinFor(ip)
	token := ps.tokens.get(pin)
	if token == "" {
		return presenceUnpaired
	}
	// Avoid opening a fresh TLS handshake every 5s over a relayed Tailcat tunnel while an active session receives traffic.
	if ps.tailcatSessionRecentlyActive(ip) {
		return presenceConfirmed
	}
	result := ps.awaitPresence(ctx, ip, pin, token)
	if ps.pinFor(ip) != pin || ps.tokens.get(pin) != token {
		return presenceUnconfirmed
	}
	return result
}

// An unavailable route can fail immediately while the phone or the local network is still waking up.
// Retry transient errors within the caller's deadline. An authorization or key failure is conclusive.
func (ps *proxySet) awaitPresence(ctx context.Context, ip, pin, token string) presenceResult {
	for ctx.Err() == nil {
		if result := ps.probePresence(ctx, ip, pin, token); result != presenceUnconfirmed {
			return result
		}
		sleepCtx(ctx, 750*time.Millisecond)
	}
	return presenceUnconfirmed
}

func (ps *proxySet) probePresence(ctx context.Context, ip, pin, token string) presenceResult {
	addr, target, err := phoneTarget(ip)
	if err != nil {
		return presenceRejected
	}
	target.Path = "/api/presence"
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, target.String(), nil)
	if err != nil {
		return presenceRejected
	}
	req.Header.Set("Authorization", "Bearer "+token)
	transport := &http.Transport{
		DialContext: func(dialCtx context.Context, network, address string) (net.Conn, error) {
			if ps.dialFn == nil && ps.accountless != nil && accountlessPrefix.Contains(addr) {
				port, _ := strconv.ParseUint(target.Port(), 10, 16)
				// The transport may detach a dial from its request. Keep presence retries within this probe's budget.
				return ps.accountless.dialPresence(ctx, ip, uint16(port))
			}
			return ps.dial(dialCtx, network, address)
		},
		TLSClientConfig: &tls.Config{
			MinVersion: tls.VersionTLS12, InsecureSkipVerify: true,
			VerifyPeerCertificate: func(raw [][]byte, _ [][]*x509.Certificate) error {
				if err := verifyPhoneKey(pin, raw); err != nil {
					return errPresenceKey
				}
				return nil
			},
		},
		DisableKeepAlives: true,
	}
	res, err := transport.RoundTrip(req)
	if err != nil {
		if errors.Is(err, errPresenceKey) {
			return presenceRejected
		}
		return presenceUnconfirmed
	}
	defer res.Body.Close()
	if res.StatusCode == http.StatusUnauthorized || res.StatusCode == http.StatusForbidden {
		return presenceUnpaired
	}
	if res.StatusCode == http.StatusNoContent {
		return presenceConfirmed
	}
	return presenceUnconfirmed
}
