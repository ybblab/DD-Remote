// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package main

import (
	"context"
	"math/rand"
	"net"
	"slices"
	"sync"
	"time"

	"github.com/tailscale/tailcat"
	"tailscale.com/net/netcheck"
	"tailscale.com/net/netmon"
	"tailscale.com/net/netns"
	"tailscale.com/tailcfg"
	"tailscale.com/types/key"
	"tailscale.com/types/logger"
)

const (
	invitePort         = "47821"
	inviteFetchTimeout = 10 * time.Second
	inviteProbeTimeout = 8 * time.Second
	inviteStartTimeout = 10 * time.Second
	maxInviteRelays    = 2
)

type rankedRegion struct {
	id  tailcfg.DERPRegionID
	rtt time.Duration // 0 if unknown (netcheck fallback)
}

func usableRegion(r *tailcfg.DERPRegion) bool {
	if r == nil || r.RegionID <= 0 || r.Avoid {
		return false
	}
	for _, n := range r.Nodes {
		if n != nil && !n.STUNOnly {
			return true
		}
	}
	return false
}

// pickBestRegions selects up to maxInviteRelays distinct usable DERP regions.
// When netcheck returned positive RTT measurements, it picks the lowest-latency
// regions; otherwise it falls back to preferred (if usable) plus a random usable
// backup so a single blocked region cannot stall invitation creation.
func pickBestRegions(dm *tailcfg.DERPMap, latencies map[tailcfg.DERPRegionID]time.Duration, preferred tailcfg.DERPRegionID) []rankedRegion {
	if dm == nil || len(dm.Regions) == 0 {
		return nil
	}
	var measured []rankedRegion
	for rid, d := range latencies {
		if d > 0 && usableRegion(dm.Regions[rid]) {
			measured = append(measured, rankedRegion{id: rid, rtt: d})
		}
	}
	if len(measured) > 0 {
		slices.SortFunc(measured, func(a, b rankedRegion) int {
			if a.rtt != b.rtt {
				if a.rtt < b.rtt {
					return -1
				}
				return 1
			}
			if a.id < b.id {
				return -1
			}
			if a.id > b.id {
				return 1
			}
			return 0
		})
		if len(measured) > maxInviteRelays {
			measured = measured[:maxInviteRelays]
		}
		return measured
	}
	var usable []tailcfg.DERPRegionID
	for rid, r := range dm.Regions {
		if usableRegion(r) {
			usable = append(usable, rid)
		}
	}
	if len(usable) == 0 {
		return nil
	}
	var out []rankedRegion
	if usableRegion(dm.Regions[preferred]) {
		out = append(out, rankedRegion{id: preferred})
		usable = slices.DeleteFunc(usable, func(id tailcfg.DERPRegionID) bool { return id == preferred })
	}
	rand.Shuffle(len(usable), func(i, j int) { usable[i], usable[j] = usable[j], usable[i] })
	for _, rid := range usable {
		if len(out) >= maxInviteRelays {
			break
		}
		out = append(out, rankedRegion{id: rid})
	}
	return out
}

func probeRegions(ctx context.Context, dm *tailcfg.DERPMap) (map[tailcfg.DERPRegionID]time.Duration, tailcfg.DERPRegionID, error) {
	// Disable netns so SO_BINDTODEVICE does not break loopback or VPN-routed UDP probes.
	netns.SetEnabled(false)
	nc := &netcheck.Client{
		NetMon: netmon.NewStatic(),
		Logf:   logger.Discard,
	}
	probeCtx, cancel := context.WithTimeout(ctx, inviteProbeTimeout)
	defer cancel()
	if err := nc.Standalone(probeCtx, ":0"); err != nil {
		return nil, 0, err
	}
	report, err := nc.GetReport(probeCtx, dm, &netcheck.GetReportOpts{})
	if err != nil {
		return nil, 0, err
	}
	return report.RegionLatency, report.PreferredDERP, nil
}

func startInviteServer(
	ctx context.Context,
	priv key.NodePrivate,
	psk tailcat.PresharedKey,
	region *tailcfg.DERPRegion,
	allow func(key.NodePublic) bool,
) (*tailcat.Server, net.Listener, error) {
	startup, cancel := context.WithTimeout(ctx, inviteStartTimeout)
	defer cancel()
	server := &tailcat.Server{
		Key:          priv,
		PresharedKey: psk,
		Region:       region,
		AllowClient:  allow,
		Logf:         func(string, ...any) {},
	}
	if err := server.StartContext(startup); err != nil {
		return nil, nil, err
	}
	listener, err := server.Listen(ctx, "tcp", ":"+invitePort)
	if err != nil {
		_ = server.Close()
		return nil, nil, err
	}
	return server, listener, nil
}

func emitInviteStage(id, stage string) {
	emit(map[string]any{"type": "invite_stage", "id": id, "stage": stage})
}

func emitInviteError(id, reason string, metrics map[string]any) {
	ev := map[string]any{"type": "invite_error", "id": id, "reason": reason}
	if len(metrics) > 0 {
		ev["metrics"] = metrics
	}
	emit(ev)
}

func servePairingInvite(ctx context.Context, target, id string, cache *derpMapCache) {
	started := time.Now()
	metrics := map[string]any{}

	derpCached := cache.isFresh(tailcat.DefaultDERPMapURL)
	metrics["derpCached"] = derpCached
	emitInviteStage(id, "fetching_relays")

	fetchStart := time.Now()
	fetchCtx, stopFetch := context.WithTimeout(ctx, inviteFetchTimeout)
	var fetchOpts []any
	fetchOpts = append(fetchOpts, tailcat.ExpandForServer)
	if cache != nil {
		fetchOpts = append(fetchOpts, cache)
	}
	relays, err := tailcat.FetchDERPMap(fetchCtx, fetchOpts...)
	stopFetch()
	metrics["derpMs"] = time.Since(fetchStart).Milliseconds()
	if err != nil {
		if ctx.Err() == nil {
			metrics["totalMs"] = time.Since(started).Milliseconds()
			emitInviteError(id, "derp_fetch_failed", metrics)
		}
		return
	}

	emitInviteStage(id, "selecting_relay")
	probeStart := time.Now()
	latencies, preferred, _ := probeRegions(ctx, relays)
	metrics["netcheckMs"] = time.Since(probeStart).Milliseconds()
	metrics["regionsChecked"] = len(latencies)
	if ctx.Err() != nil {
		return
	}
	picked := pickBestRegions(relays, latencies, preferred)
	if len(picked) == 0 {
		metrics["totalMs"] = time.Since(started).Milliseconds()
		emitInviteError(id, "no_relays", metrics)
		return
	}

	// Bound bootstrap state before the first authenticated TCP connection locks this invite to one peer.
	var mu sync.Mutex
	var invited key.NodePublic
	candidates := make(map[key.NodePublic]bool)
	allowClient := func(peer key.NodePublic) bool {
		mu.Lock()
		defer mu.Unlock()
		if ctx.Err() != nil {
			return false
		}
		if !invited.IsZero() {
			return invited == peer
		}
		if candidates[peer] || len(candidates) < 16 {
			candidates[peer] = true
			return true
		}
		return false
	}

	priv := key.NewNode()
	psk := tailcat.NewPresharedKey()
	emitInviteStage(id, "starting_relay")
	startBegin := time.Now()

	var primary rankedRegion
	var primaryServer *tailcat.Server
	var primaryListener net.Listener
	var primaryIndex int
	for i, cand := range picked {
		srv, ln, err := startInviteServer(ctx, priv, psk, relays.Regions[cand.id], allowClient)
		if err == nil {
			primary, primaryServer, primaryListener, primaryIndex = cand, srv, ln, i
			break
		}
	}
	if primaryServer == nil {
		if ctx.Err() == nil {
			metrics["serverStartMs"] = time.Since(startBegin).Milliseconds()
			metrics["totalMs"] = time.Since(started).Milliseconds()
			emitInviteError(id, "server_start_failed", metrics)
		}
		return
	}
	defer primaryServer.Close()
	defer primaryListener.Close()
	stopPrimary := context.AfterFunc(ctx, func() { _ = primaryListener.Close() })
	defer stopPrimary()

	var backup rankedRegion
	var backupServer *tailcat.Server
	var backupListener net.Listener
	if primaryIndex == 0 && len(picked) > 1 {
		cand := picked[1]
		srv, ln, err := startInviteServer(ctx, priv, psk, relays.Regions[cand.id], allowClient)
		if err != nil {
			emit(map[string]any{"type": "invite_alt_error", "id": id, "regionId": cand.id, "reason": "server_start_failed"})
		} else {
			backup, backupServer, backupListener = cand, srv, ln
			defer backupServer.Close()
			defer backupListener.Close()
			stopBackup := context.AfterFunc(ctx, func() { _ = backupListener.Close() })
			defer stopBackup()
		}
	}
	metrics["serverStartMs"] = time.Since(startBegin).Milliseconds()

	addr, err := tailcat.ParseAddr(primaryServer.TailcatAddr())
	if err != nil || addr.PresharedKey.IsZero() {
		metrics["totalMs"] = time.Since(started).Milliseconds()
		emitInviteError(id, "address_error", metrics)
		return
	}
	// The controller resolves region IDs using the official map, never a relay URL supplied by a QR code.
	addr.Region, addr.RegionID = nil, primary.id
	if ctx.Err() != nil {
		return
	}

	readyAt := time.Now()
	metrics["totalMs"] = readyAt.Sub(started).Milliseconds()
	metrics["regionId"] = primary.id
	metrics["regionCode"] = relays.Regions[primary.id].RegionCode
	if primary.rtt > 0 {
		metrics["primaryRttMs"] = primary.rtt.Milliseconds()
	}
	ready := map[string]any{"type": "invite_ready", "id": id, "connection": string(addr.Addr()), "metrics": metrics}
	if backupServer != nil {
		metrics["altRegionId"] = backup.id
		metrics["altRegionCode"] = relays.Regions[backup.id].RegionCode
		if backup.rtt > 0 {
			metrics["altRttMs"] = backup.rtt.Milliseconds()
		}
		ready["altRegion"] = backup.id
	}
	emit(ready)

	slots := make(chan struct{}, 4)
	accept := func(ln net.Listener, srv *tailcat.Server, regionID tailcfg.DERPRegionID, isBackup bool) {
		regionCode := relays.Regions[regionID].RegionCode
		for {
			conn, err := ln.Accept()
			if err != nil {
				return
			}
			ra := conn.RemoteAddr()
			if ra == nil {
				conn.Close()
				continue
			}
			peer, ok := srv.PeerKey(ra)
			firstPeer := false
			mu.Lock()
			if ok && invited.IsZero() {
				invited = peer
				firstPeer = true
			}
			ok = ok && peer == invited
			mu.Unlock()
			if !ok {
				conn.Close()
				continue
			}
			if firstPeer {
				emit(map[string]any{
					"type":         "invite_peer",
					"id":           id,
					"regionId":     regionID,
					"regionCode":   regionCode,
					"isBackup":     isBackup,
					"sinceReadyMs": time.Since(readyAt).Milliseconds(),
				})
			}
			select {
			case slots <- struct{}{}:
				go func(c net.Conn) {
					defer func() { <-slots }()
					defer c.Close()
					stop := context.AfterFunc(ctx, func() { _ = c.Close() })
					defer stop()
					_ = c.SetDeadline(time.Now().Add(20 * time.Second))
					// The all-zero address signals a pairing-only bridge. The peer key comes
					// from the temporary WireGuard connection, never the client's HTTP body.
					header := append(make([]byte, 16), id+peer.String()...)
					forwardBridge(c, target, header)
				}(conn)
			default:
				conn.Close()
			}
		}
	}
	if backupServer != nil {
		go accept(backupListener, backupServer, backup.id, true)
	}
	accept(primaryListener, primaryServer, primary.id, false)
}
