// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package core

import (
	"context"
	"net/netip"
	"net/url"
	"slices"
	"time"
)

func (ps *proxySet) endpoint(address string) string {
	addr, err := netip.ParseAddr(address)
	if err != nil {
		return ""
	}
	ps.mu.Lock()
	p := ps.byIP[addr]
	ps.mu.Unlock()
	if p == nil {
		return ""
	}
	p.mu.Lock()
	defer p.mu.Unlock()
	return p.target.Hostname()
}

const (
	routeProbeBatchSize  = 12
	routeProbeTimeout    = 4000 * time.Millisecond
	routeFallbackTimeout = 6000 * time.Millisecond
	routeConfirmDelay    = 400 * time.Millisecond
	routeConfirmTimeout  = 2000 * time.Millisecond
	routeRequestTimeout  = routeProbeTimeout + routeFallbackTimeout + routeConfirmDelay + routeConfirmTimeout + 500*time.Millisecond
)

func (ps *proxySet) reroute(ctx context.Context, address string) (string, bool) {
	anchor, err := netip.ParseAddr(address)
	if err != nil || ps.hub == nil {
		return "", false
	}
	expected := ps.pinFor(address)
	ps.mu.Lock()
	p := ps.byIP[anchor]
	ps.mu.Unlock()
	if p == nil || expected == "" || !p.routeMu.TryLock() {
		return "", false
	}
	defer p.routeMu.Unlock()
	p.mu.Lock()
	previous := p.target
	current := previous.Hostname()
	p.mu.Unlock()
	p.mu.Lock()
	active := p.active > 0
	p.mu.Unlock()
	target := ps.findRouteWithMode(ctx, anchor, current, expected, false, active)
	if target == nil {
		if alt := ps.findPinnedFallback(ctx, anchor, current, expected, active); alt != nil {
			target = alt
		} else if accountlessPrefix.Contains(anchor) {
			_, target, _ = phoneTarget(address)
		}
	}
	if ctx.Err() != nil || target == nil {
		return "", false
	}
	// Discovery and presence probes can flicker while the control socket is
	// still serving traffic. Confirm a LAN change independently, but let a
	// disconnected viewer use the first available route immediately.
	if active && current != target.Hostname() {
		oldAddr, _ := netip.ParseAddr(current)
		newAddr, _ := netip.ParseAddr(target.Hostname())
		leavingLAN := ps.hub.localRoute(oldAddr)
		if leavingLAN || ps.hub.localRoute(newAddr) {
			select {
			case <-ctx.Done():
				return "", false
			case <-time.After(routeConfirmDelay):
			}
			check := target.Hostname()
			if leavingLAN {
				check = current
			}
			probe, cancel := context.WithTimeout(ctx, routeConfirmTimeout)
			pin, err := ps.probeKey(probe, check)
			cancel()
			if ctx.Err() != nil {
				return "", false
			}
			// Stay on LAN if it recovered. Only promote a new LAN path
			// if the same phone answered both times.
			reachable := err == nil && pin == expected
			if (leavingLAN && reachable) || (!leavingLAN && !reachable) {
				return current, false
			}
		}
	}
	return ps.setRoute(anchor, p, previous, target)
}

func (ps *proxySet) lastUsedAt(ip string) time.Time {
	ps.mu.Lock()
	defer ps.mu.Unlock()
	return ps.lastUsed[ip]
}

func (ps *proxySet) candidatePresenceOnline(ip string, now time.Time) bool {
	if ps.hub == nil {
		return false
	}
	ps.hub.mu.Lock()
	defer ps.hub.mu.Unlock()
	return now.Before(ps.hub.presence[ip])
}

func (ps *proxySet) compareRouteRecency(a, b string, now time.Time) int {
	aOnline, bOnline := ps.candidatePresenceOnline(a, now), ps.candidatePresenceOnline(b, now)
	if aOnline != bOnline {
		if aOnline {
			return -1
		}
		return 1
	}
	aUsed, bUsed := ps.lastUsedAt(a), ps.lastUsedAt(b)
	if !aUsed.Equal(bUsed) {
		if aUsed.After(bUsed) {
			return -1
		}
		return 1
	}
	if a < b {
		return -1
	}
	if a > b {
		return 1
	}
	return 0
}

// When findRoute finds no reachable candidate, probe all other pinned endpoints carrying the exact
// same verified key (LAN, virtual LAN, Tailscale, Tailcat). When findRoute skipped current (a Tailcat-
// anchored non-LAN route), probe current alongside alternates so a healthy session is never displaced.
func (ps *proxySet) findPinnedFallback(ctx context.Context, anchor netip.Addr, current, expected string, active bool) *url.URL {
	var alternates []string
	currentAddr := mustParseAddr(current)
	currentSkipped := accountlessPrefix.Contains(anchor) && !ps.hub.localRoute(currentAddr)
	hasCurrent := false
	for _, entry := range ps.allPins() {
		if entry.Pin != expected {
			continue
		}
		if entry.IP == current {
			hasCurrent = currentSkipped
			continue
		}
		if _, err := netip.ParseAddr(entry.IP); err != nil {
			continue
		}
		alternates = append(alternates, entry.IP)
	}
	// Preserve Tailcat's direct anchor fallback without an extra probe when leaving LAN,
	// but always re-probe a Tailscale/non-Tailcat anchor because reroute does not fall back to it blindly.
	if len(alternates) == 0 || (accountlessPrefix.Contains(anchor) && len(alternates) == 1 && alternates[0] == anchor.String() && ps.hub.localRoute(currentAddr)) {
		return nil
	}
	now := time.Now()
	fallbackOrder := func(ip string) int {
		addr := mustParseAddr(ip)
		online := ps.candidatePresenceOnline(ip, now)
		if ps.hub.localRoute(addr) {
			if online {
				return 0
			}
			return 3
		}
		if online {
			return 1
		}
		return 2
	}
	slices.SortStableFunc(alternates, func(a, b string) int {
		if oa, ob := fallbackOrder(a), fallbackOrder(b); oa != ob {
			return oa - ob
		}
		return ps.compareRouteRecency(a, b, now)
	})
	candidates := make([]string, 0, len(alternates)+1)
	if hasCurrent {
		candidates = append(candidates, current)
	}
	candidates = append(candidates, alternates...)

	ctx, cancel := context.WithTimeout(ctx, routeFallbackTimeout)
	defer cancel()
	targets := make([]*url.URL, 0, len(candidates))
	targetRanks := make([]int, 0, len(candidates))
	for _, ip := range candidates {
		_, target, err := phoneTarget(ip)
		if err != nil {
			continue
		}
		targetRanks = append(targetRanks, len(targets))
		targets = append(targets, target)
	}
	currentIdx := -1
	if hasCurrent && len(targets) > 0 {
		currentIdx = 0
	}
	return ps.probeCandidates(ctx, targets, targetRanks, currentIdx, active && hasCurrent, func(pctx context.Context, ip string) bool {
		pin, err := ps.probeKey(pctx, ip)
		return err == nil && pin == expected
	})
}

func (ps *proxySet) probeCandidates(
	ctx context.Context,
	targets []*url.URL,
	targetRanks []int,
	currentIdx int,
	holdActiveCurrent bool,
	probe func(context.Context, string) bool,
) *url.URL {
	n := len(targets)
	if n == 0 {
		return nil
	}
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()
	type probeResult struct {
		index int
		ok    bool
	}
	// Buffer up to the concurrency cap so returning early never blocks an in-flight probe.
	results := make(chan probeResult, min(n, routeProbeBatchSize))
	done := make([]bool, n)
	next := 0
	inFlight := 0
	remaining := n
	bestOK := -1
	var grace <-chan time.Time
	var graceTimer *time.Timer
	defer func() {
		if graceTimer != nil {
			graceTimer.Stop()
		}
	}()
	launchNext := func() {
		for inFlight < routeProbeBatchSize && next < n && ctx.Err() == nil {
			i := next
			next++
			inFlight++
			ip := targets[i].Hostname()
			go func(idx int, ip string) {
				results <- probeResult{index: idx, ok: probe(ctx, ip)}
			}(i, ip)
		}
	}
	launchNext()
	for remaining > 0 {
		// Check whether every candidate with a better route rank than bestOK has already finished.
		if bestOK >= 0 {
			higherPending := false
			for i := range targets {
				if !done[i] && targetRanks[i] < targetRanks[bestOK] {
					higherPending = true
					break
				}
			}
			if !higherPending {
				return targets[bestOK]
			}
			// Keep an active session on its current healthy endpoint instead of prematurely jumping to a faster
			// fallback route (e.g. Tailscale -> Tailcat). Higher-ranked routes such as LAN still promote normally.
			if !(holdActiveCurrent && currentIdx >= 0 && targetRanks[bestOK] > targetRanks[currentIdx]) && graceTimer == nil {
				graceTimer = time.NewTimer(400 * time.Millisecond)
				grace = graceTimer.C
			}
		}
		if inFlight == 0 {
			break
		}
		select {
		case <-ctx.Done():
			if bestOK >= 0 {
				return targets[bestOK]
			}
			return nil
		case <-grace:
			if bestOK >= 0 {
				return targets[bestOK]
			}
		case r := <-results:
			inFlight--
			remaining--
			done[r.index] = true
			if r.ok && (bestOK < 0 || targetRanks[r.index] < targetRanks[bestOK]) {
				bestOK = r.index
			}
			launchNext()
		}
	}
	if bestOK >= 0 {
		return targets[bestOK]
	}
	return nil
}

func mustParseAddr(s string) netip.Addr {
	addr, _ := netip.ParseAddr(s)
	return addr
}

// A viewer is opened only after a reachable endpoint has proved the phone's identity.
func (ps *proxySet) findRoute(ctx context.Context, anchor netip.Addr, current, expected string, connecting bool) *url.URL {
	return ps.findRouteWithMode(ctx, anchor, current, expected, connecting, false)
}

func (ps *proxySet) findRouteWithMode(ctx context.Context, anchor netip.Addr, current, expected string, connecting, active bool) *url.URL {
	var cancel context.CancelFunc
	if connecting {
		ctx, cancel = context.WithCancel(ctx)
	} else {
		// Bound reroute discovery so unresponsive LAN candidates never exhaust findPinnedFallback's budget.
		ctx, cancel = context.WithTimeout(ctx, routeProbeTimeout)
	}
	defer cancel()
	pins := make(map[string]string)
	for _, entry := range ps.allPins() {
		pins[entry.IP] = entry.Pin
	}

	ps.hub.mu.Lock()
	phones := ps.hub.phonesLocked()
	ps.hub.mu.Unlock()
	now := time.Now()
	for ip, pin := range pins {
		if pin != expected || slices.ContainsFunc(phones, func(p phone) bool { return p.IP == ip }) {
			continue
		}
		addr, err := netip.ParseAddr(ip)
		if err != nil {
			continue
		}
		if connecting {
			// A paired address can answer before LAN discovery or before Tailscale publishes a peer list.
			p := phone{IP: ip}
			if ps.hub.localRoute(addr) {
				p.Route = "lan"
			} else if accountlessPrefix.Contains(addr) {
				p.Route = "accountless"
			}
			phones = append(phones, p)
			continue
		}
		// Private and virtual LAN pairings (RFC1918 ZeroTier/EasyTier/WireGuard and 100.64.0.0/10 VPNs)
		// are not advertised over mDNS; keep recently confirmed local pairings eligible during recovery.
		if ps.hub.localRoute(addr) {
			ps.hub.mu.Lock()
			online := now.Before(ps.hub.presence[ip])
			ps.hub.mu.Unlock()
			if online {
				phones = append(phones, phone{IP: ip, Route: "lan", Online: true})
			}
		}
	}
	// Discovery can expire while a session over the same Wi-Fi still works.
	// Probe the current LAN address before switching away from it.
	if addr, err := netip.ParseAddr(current); !connecting && err == nil {
		if ps.hub.localRoute(addr) &&
			!slices.ContainsFunc(phones, func(p phone) bool { return p.IP == current && p.Online && p.Route == "lan" }) {
			phones = append(phones, phone{IP: current, Online: true, Route: "lan"})
		} else if active && !accountlessPrefix.Contains(addr) && pins[current] == expected &&
			!slices.ContainsFunc(phones, func(p phone) bool { return p.IP == current }) {
			// A peer list can briefly drop an active Tailscale phone while traffic still flows.
			// Keep the verified current endpoint eligible so it is actually probed before switching away.
			phones = append(phones, phone{IP: current, Online: true})
		}
	}
	// Reserve the bounded probe budget for current, recently online, and paired remote addresses
	// before offline historical LAN IPs and unpinned LAN discovery, so accumulated DHCP history
	// or busy networks cannot crowd out a working route to this device.
	probeOrder := func(p phone) int {
		if p.IP == current {
			return 0
		}
		if pins[p.IP] == expected {
			if p.Route == "lan" {
				if p.Online {
					return 1
				}
				return 4
			}
			if p.Online {
				return 2
			}
			return 3
		}
		if p.Route == "lan" {
			return 5
		}
		return 6
	}
	// Among verified candidates that actually answer, still prefer LAN over remote routes and keep current.
	routeRank := func(p phone) int {
		if p.Route == "lan" {
			if p.IP == current {
				return 0
			}
			if pins[p.IP] == expected {
				return 1
			}
			return 2
		}
		if p.IP == current {
			return 3
		}
		if pins[p.IP] == expected {
			return 4
		}
		return 5
	}
	var token string
	if connecting && ps.tokens != nil {
		token = ps.tokens.get(expected)
	}
	eligible := make([]phone, 0, len(phones))
	for _, phone := range phones {
		keepActiveCurrent := active && phone.IP == current && pins[phone.IP] == expected
		if !phone.Online && phone.Route != "accountless" && !keepActiveCurrent && (!connecting || pins[phone.IP] != expected) {
			continue
		}
		if !connecting && accountlessPrefix.Contains(anchor) && phone.Route != "lan" {
			continue
		}
		if known := pins[phone.IP]; known != "" && known != expected {
			continue
		}
		if _, _, err := phoneTarget(phone.IP); err != nil {
			continue
		}
		eligible = append(eligible, phone)
	}
	slices.SortStableFunc(eligible, func(a, b phone) int {
		if oa, ob := probeOrder(a), probeOrder(b); oa != ob {
			return oa - ob
		}
		return ps.compareRouteRecency(a.IP, b.IP, now)
	})
	targets := make([]*url.URL, 0, len(eligible))
	targetRanks := make([]int, 0, len(eligible))
	currentIdx := -1
	for _, p := range eligible {
		_, target, err := phoneTarget(p.IP)
		if err != nil {
			continue
		}
		if p.IP == current {
			currentIdx = len(targets)
		}
		targets = append(targets, target)
		targetRanks = append(targetRanks, routeRank(p))
	}
	return ps.probeCandidates(ctx, targets, targetRanks, currentIdx, active && !connecting, func(rctx context.Context, ip string) bool {
		// Allow dialLan's 3s wake window to finish for a locked phone on Wi-Fi; any faster route still wins after the 400ms grace period.
		timeout := routeProbeTimeout
		if connecting {
			timeout = max(presenceTimeout(ip), 8*time.Second)
		}
		pctx, pcancel := context.WithTimeout(rctx, timeout)
		defer pcancel()
		if token != "" {
			answer := ps.awaitPresence(pctx, ip, expected, token)
			if answer == presenceConfirmed && ctx.Err() == nil && ps.pinFor(ip) == expected && ps.tokens.get(expected) == token {
				ps.hub.markPresent(ip)
			}
			// A host with the right key can also answer that it needs to pair again.
			return answer == presenceConfirmed || answer == presenceUnpaired
		}
		pin, err := ps.probeKey(pctx, ip)
		return err == nil && pin == expected
	})
}

func (ps *proxySet) setRoute(anchor netip.Addr, p *proxy, previous, target *url.URL) (string, bool) {
	ps.mu.Lock()
	if ps.byIP[anchor] != p {
		ps.mu.Unlock()
		return "", false
	}
	p.mu.Lock()
	// A fresh connection can select a route while a background probe waits.
	if previous != nil && p.target != previous {
		p.mu.Unlock()
		ps.mu.Unlock()
		return "", false
	}
	changed := p.target.Host != target.Host
	p.target = target
	if ps.lastUsed == nil {
		ps.lastUsed = map[string]time.Time{}
	}
	ps.lastUsed[target.Hostname()] = time.Now()
	p.mu.Unlock()
	ps.mu.Unlock()
	if changed {
		p.transport.CloseIdleConnections()
	}
	return target.Hostname(), changed
}
