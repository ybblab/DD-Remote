// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package main

import (
	"context"
	"net"
	"sync"
	"time"

	"github.com/tailscale/tailcat"
	"tailscale.com/types/key"
)

const invitePort = "47821"

func servePairingInvite(ctx context.Context, target, id string) {
	startup, cancel := context.WithTimeout(ctx, 25*time.Second)
	defer cancel()
	relays, err := tailcat.FetchDERPMap(startup)
	if err != nil {
		emit(map[string]any{"type": "invite_error", "id": id})
		return
	}
	regionID, err := tailcat.PickBestRegion(startup, relays)
	if err != nil || relays.Regions[regionID] == nil {
		emit(map[string]any{"type": "invite_error", "id": id})
		return
	}
	// Bound bootstrap state before the first authenticated TCP connection picks the only peer.
	var mu sync.Mutex
	var invited key.NodePublic
	candidates := make(map[key.NodePublic]bool)
	server := &tailcat.Server{
		Region: relays.Regions[regionID],
		Logf:   func(string, ...any) {},
		AllowClient: func(peer key.NodePublic) bool {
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
		},
	}
	if err := server.StartContext(startup); err != nil {
		emit(map[string]any{"type": "invite_error", "id": id})
		return
	}
	defer server.Close()
	listener, err := server.Listen(ctx, "tcp", ":"+invitePort)
	if err != nil {
		emit(map[string]any{"type": "invite_error", "id": id})
		return
	}
	defer listener.Close()
	stop := context.AfterFunc(ctx, func() { _ = listener.Close() })
	defer stop()
	addr, err := tailcat.ParseAddr(server.TailcatAddr())
	if err != nil || addr.PresharedKey.IsZero() {
		emit(map[string]any{"type": "invite_error", "id": id})
		return
	}
	// The controller resolves the region using the official map, never a relay URL supplied by a QR code.
	addr.Region, addr.RegionID = nil, regionID
	if ctx.Err() != nil {
		return
	}
	emit(map[string]any{"type": "invite_ready", "id": id, "connection": string(addr.Addr())})

	slots := make(chan struct{}, 4)
	for {
		conn, err := listener.Accept()
		if err != nil {
			return
		}
		ra := conn.RemoteAddr()
		if ra == nil {
			conn.Close()
			continue
		}
		peer, ok := server.PeerKey(ra)
		mu.Lock()
		if ok && invited.IsZero() {
			invited = peer
		}
		ok = ok && peer == invited
		mu.Unlock()
		if !ok {
			conn.Close()
			continue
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
