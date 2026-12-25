// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package core

import (
	"bytes"
	"context"
	"crypto/sha256"
	"crypto/subtle"
	"crypto/tls"
	"crypto/x509"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/tailscale/tailcat"
	"tailscale.com/tailcfg"
	"tailscale.com/types/key"
)

const (
	tailcatInvitePort         = 47821
	tailcatFetchTimeout       = 10 * time.Second
	tailcatDialTimeout        = 12 * time.Second
	tailcatRedialTimeout      = 8 * time.Second
	tailcatHTTPTimeout        = 10 * time.Second
	tailcatAltDialDelay       = 350 * time.Millisecond
	tailcatUnreachableTimeout = 45 * time.Second
	tailcatMinAttempts        = 2
	tailcatPollWaitInterval   = 1500 * time.Millisecond
)

var errInvalidTailcatInvitation = errors.New("invalid Tailcat invitation")

type tailcatInvitation struct {
	address   tailcat.Addr
	pin       string
	id        string
	regionID  tailcfg.DERPRegionID
	altRegion tailcfg.DERPRegionID
}

func parseTailcatRegionID(raw string) (tailcfg.DERPRegionID, bool) {
	if len(raw) == 0 || len(raw) > 9 || raw[0] < '1' || raw[0] > '9' {
		return 0, false
	}
	for i := 1; i < len(raw); i++ {
		if raw[i] < '0' || raw[i] > '9' {
			return 0, false
		}
	}
	n, err := strconv.ParseInt(raw, 10, 64)
	if err != nil || n <= 0 {
		return 0, false
	}
	return tailcfg.DERPRegionID(n), true
}

func parseTailcatInvitation(payload string) (tailcatInvitation, error) {
	if len(payload) > 2400 {
		return tailcatInvitation{}, errInvalidTailcatInvitation
	}
	u, err := url.Parse(strings.TrimSpace(payload))
	if err != nil || u.Scheme != "ddremote" || u.Host != "tailcat" || u.User != nil || u.Path != "" || u.Fragment != "" {
		return tailcatInvitation{}, errInvalidTailcatInvitation
	}
	q, err := url.ParseQuery(u.RawQuery)
	if err != nil || (len(q) != 4 && len(q) != 5) ||
		len(q["v"]) != 1 || len(q["addr"]) != 1 || len(q["pin"]) != 1 || len(q["id"]) != 1 || q.Get("v") != "1" {
		return tailcatInvitation{}, errInvalidTailcatInvitation
	}
	pin, id := q.Get("pin"), q.Get("id")
	idBytes, err := hex.DecodeString(id)
	if !isValidSha256Hex(pin) || pin != strings.ToLower(pin) ||
		err != nil || len(idBytes) != 16 || id != strings.ToLower(id) {
		return tailcatInvitation{}, errInvalidTailcatInvitation
	}
	address := tailcat.Addr(q.Get("addr"))
	info, err := tailcat.ParseAddr(address)
	if err != nil || info.ServerPublic.IsZero() || info.ServerDiscoPublic.IsZero() || info.PresharedKey.IsZero() ||
		info.RegionID <= 0 || len(info.Region) != 0 {
		return tailcatInvitation{}, errInvalidTailcatInvitation
	}
	var altRegion tailcfg.DERPRegionID
	if len(q) == 5 {
		if len(q["alt"]) != 1 {
			return tailcatInvitation{}, errInvalidTailcatInvitation
		}
		parsed, ok := parseTailcatRegionID(q.Get("alt"))
		if !ok || parsed == info.RegionID {
			return tailcatInvitation{}, errInvalidTailcatInvitation
		}
		altRegion = parsed
	}
	return tailcatInvitation{
		address:   address,
		pin:       pin,
		id:        id,
		regionID:  info.RegionID,
		altRegion: altRegion,
	}, nil
}

func tailcatVerification(invite tailcatInvitation, peer, nonce string) string {
	digest := sha256.Sum256([]byte("ddremote-tailcat-pair-v1\n" + invite.id + "\n" + invite.pin + "\n" + peer + "\n" + nonce))
	code := strings.ToUpper(hex.EncodeToString(digest[:6]))
	return code[:4] + "-" + code[4:8] + "-" + code[8:]
}

type tailcatPairingStats struct {
	RegionID    tailcfg.DERPRegionID `json:"regionId,omitempty"`
	RegionCode  string               `json:"regionCode,omitempty"`
	UsedBackup  bool                 `json:"usedBackup,omitempty"`
	DERPMapMs   int64                `json:"derpMapMs,omitempty"`
	DERPCached  bool                 `json:"derpCached,omitempty"`
	HandshakeMs int64                `json:"handshakeMs,omitempty"`
	TCPDialMs   int64                `json:"tcpDialMs,omitempty"`
	TotalMs     int64                `json:"totalMs,omitempty"`
	Attempts    int                  `json:"attempts,omitempty"`
}

type tailcatPairingState struct {
	ID           string               `json:"id"`
	State        string               `json:"state"`
	Verification string               `json:"verification,omitempty"`
	Phone        *phone               `json:"phone,omitempty"`
	Stats        *tailcatPairingStats `json:"stats,omitempty"`
}

func (s tailcatPairingState) clone() tailcatPairingState {
	if s.Stats != nil {
		cp := *s.Stats
		s.Stats = &cp
	}
	return s
}

// The host binds an invitation to the first TCP peer, even before TLS or HTTP succeeds.
// Retrying the same QR/link must keep that peer and the approval nonce.
type tailcatAttempt struct {
	invite   tailcatInvitation
	identity key.NodePrivate
	nonce    string
	deadline time.Time
}

type tailcatPairing struct {
	attempt *tailcatAttempt
	expiry  *time.Timer
	mu      sync.Mutex
	cancel  context.CancelFunc
	state   tailcatPairingState
	warming bool
}

// Caller holds mu.
func (p *tailcatPairing) clearAttempt() {
	if p.expiry != nil {
		p.expiry.Stop()
		p.expiry = nil
	}
	p.attempt = nil
}

func (p *tailcatPairing) stop(id string) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if id == "" {
		p.clearAttempt()
	}
	if (id == "" || id == p.state.ID) && p.cancel != nil {
		p.cancel()
		p.cancel = nil
		p.state = tailcatPairingState{}
	}
}

func (p *tailcatPairing) status(id string) tailcatPairingState {
	p.mu.Lock()
	defer p.mu.Unlock()
	if id != "" && id == p.state.ID {
		return p.state.clone()
	}
	return tailcatPairingState{State: "expired"}
}

func (p *tailcatPairing) setState(id, status string, stats *tailcatPairingStats) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.state.ID != id {
		return
	}
	p.state.State = status
	if stats != nil {
		cp := *stats
		p.state.Stats = &cp
	}
}

func (p *tailcatPairing) advanceConnecting(id, status string, stats *tailcatPairingStats) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.state.ID != id {
		return
	}
	if stats != nil {
		cp := *stats
		p.state.Stats = &cp
	}
	// Once waiting for approval, keep the verification code visible during transient reconnects.
	if p.state.State == "waiting" || p.state.State == "paired" {
		return
	}
	p.state.State = status
}

func (p *tailcatPairing) update(id, status string, phone *phone) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.state.ID == id {
		p.state.State, p.state.Phone = status, phone
	}
}

func (ps *proxySet) warmTailcatDERP() {
	if ps.derpCache == nil || ps.derpCache.isFresh(tailcat.DefaultDERPMapURL) {
		return
	}
	p := &ps.tailcatPairing
	p.mu.Lock()
	if p.warming {
		p.mu.Unlock()
		return
	}
	p.warming = true
	p.mu.Unlock()
	base := ps.bgCtx
	if base == nil {
		base = context.Background()
	}
	go func() {
		defer func() {
			p.mu.Lock()
			p.warming = false
			p.mu.Unlock()
		}()
		ctx, cancel := context.WithTimeout(base, tailcatFetchTimeout)
		defer cancel()
		_, _ = tailcat.FetchDERPMap(ctx, ps.derpCache)
	}()
}

func (ps *proxySet) startTailcatPairing(invite tailcatInvitation, device Device, via string) tailcatPairingState {
	p := &ps.tailcatPairing
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.cancel != nil {
		p.cancel()
	}
	a := p.attempt
	if a == nil || a.invite != invite || !time.Now().Before(a.deadline) {
		p.clearAttempt()
		a = &tailcatAttempt{invite: invite, identity: key.NewNode(), nonce: randomHex(16), deadline: time.Now().Add(3 * time.Minute)}
		p.attempt = a
		p.expiry = time.AfterFunc(time.Until(a.deadline), func() {
			p.mu.Lock()
			defer p.mu.Unlock()
			if p.attempt == a {
				p.clearAttempt()
			}
		})
	}
	identity, nonce := a.identity, a.nonce
	state := tailcatPairingState{
		ID:           randomHex(16),
		State:        "fetching_relays",
		Verification: tailcatVerification(invite, identity.Public().String(), nonce),
		Stats:        &tailcatPairingStats{},
	}
	ctx, cancel := context.WithDeadline(context.Background(), a.deadline)
	p.cancel, p.state = cancel, state
	go func() {
		defer cancel()
		ps.pollTailcatInvite(ctx, state.ID, invite, identity, nonce, device, via)
	}()
	return state.clone()
}

type tailcatPairingReply struct {
	State, Token, Connection, PhoneName, PhoneModel string
}

type tailcatCandidate struct {
	regionID   tailcfg.DERPRegionID
	regionCode string
	addr       tailcat.Addr
	isBackup   bool
}

type derpFetchMeta struct {
	ms     int64
	cached bool
}

type derpFetchFunc func(ctx context.Context, opts ...any) (*tailcfg.DERPMap, error)

func regionCodeOf(r *tailcfg.DERPRegion) string {
	if r == nil {
		return ""
	}
	if r.RegionCode != "" {
		return r.RegionCode
	}
	return fmt.Sprint(r.RegionID)
}

func hasRelayNode(r *tailcfg.DERPRegion) bool {
	if r == nil {
		return false
	}
	for _, n := range r.Nodes {
		if n != nil && !n.STUNOnly {
			return true
		}
	}
	return false
}

func buildInviteCandidates(info tailcat.ConnInfo, invite tailcatInvitation, dm *tailcfg.DERPMap) []tailcatCandidate {
	if dm == nil || len(dm.Regions) == 0 {
		return nil
	}
	appendRegion := func(out []tailcatCandidate, rid tailcfg.DERPRegionID, isBackup bool) []tailcatCandidate {
		r := dm.Regions[rid]
		if !hasRelayNode(r) {
			return out
		}
		ci := info
		ci.RegionID = 0
		ci.Region = []*tailcfg.DERPRegion{r}
		return append(out, tailcatCandidate{
			regionID:   rid,
			regionCode: regionCodeOf(r),
			addr:       ci.Addr(),
			isBackup:   isBackup,
		})
	}
	var out []tailcatCandidate
	out = appendRegion(out, invite.regionID, false)
	if invite.altRegion > 0 && invite.altRegion != invite.regionID {
		out = appendRegion(out, invite.altRegion, true)
	}
	return out
}

func resolveInviteCandidates(ctx context.Context, invite tailcatInvitation, cache *derpMapCache, fetch derpFetchFunc) ([]tailcatCandidate, derpFetchMeta, error) {
	info, err := tailcat.ParseAddr(invite.address)
	if err != nil {
		return nil, derpFetchMeta{}, fmt.Errorf("%w: %v", errInvalidTailcatInvitation, err)
	}
	if fetch == nil {
		fetch = tailcat.FetchDERPMap
	}
	cached := cache.isFresh(tailcat.DefaultDERPMapURL)
	start := time.Now()
	fetchCtx, cancel := context.WithTimeout(ctx, tailcatFetchTimeout)
	var opts []any
	if cache != nil {
		opts = append(opts, cache)
	}
	dm, err := fetch(fetchCtx, opts...)
	cancel()
	if err != nil {
		return nil, derpFetchMeta{ms: time.Since(start).Milliseconds(), cached: cached}, err
	}
	candidates := buildInviteCandidates(info, invite, dm)
	primaryFound := len(candidates) > 0 && candidates[0].regionID == invite.regionID
	// If the cached map lacks the requested primary region (e.g. Tailscale updated regions), refresh once.
	if !primaryFound && cached {
		cached = false
		refreshCtx, stopRefresh := context.WithTimeout(ctx, tailcatFetchTimeout)
		freshDM, refreshErr := fetch(refreshCtx, freshDERPMapCache{inner: cache})
		stopRefresh()
		if refreshErr != nil {
			if len(candidates) == 0 {
				return nil, derpFetchMeta{ms: time.Since(start).Milliseconds(), cached: false}, refreshErr
			}
		} else if refreshed := buildInviteCandidates(info, invite, freshDM); len(refreshed) > 0 {
			candidates = refreshed
		}
	}
	meta := derpFetchMeta{ms: time.Since(start).Milliseconds(), cached: cached}
	if len(candidates) == 0 {
		return nil, meta, errors.New("invitation relay region unavailable in DERP map")
	}
	return candidates, meta, nil
}

func orderCandidates(candidates []tailcatCandidate, preferred tailcfg.DERPRegionID) []tailcatCandidate {
	if preferred == 0 || len(candidates) < 2 || candidates[0].regionID == preferred {
		return candidates
	}
	for i := 1; i < len(candidates); i++ {
		if candidates[i].regionID == preferred {
			ordered := make([]tailcatCandidate, len(candidates))
			ordered[0] = candidates[i]
			copy(ordered[1:], candidates[:i])
			copy(ordered[1+i:], candidates[i+1:])
			return ordered
		}
	}
	return candidates
}

type tailcatRaceResult struct {
	client      *tailcat.Client
	conn        net.Conn
	regionID    tailcfg.DERPRegionID
	regionCode  string
	isBackup    bool
	handshakeMs int64
	tcpDialMs   int64
}

func raceTailcatCandidates(
	ctx context.Context,
	candidates []tailcatCandidate,
	identity key.NodePrivate,
	onHandshake func(regionID tailcfg.DERPRegionID, regionCode string, isBackup bool, handshakeMs int64),
) (*tailcatRaceResult, error) {
	if len(candidates) == 0 {
		return nil, errors.New("no relay candidates")
	}
	raceCtx, cancelRace := context.WithCancel(ctx)
	defer cancelRace()

	type attemptOutcome struct {
		res *tailcatRaceResult
		err error
	}
	results := make(chan attemptOutcome, len(candidates))
	startCandidate := func(c tailcatCandidate) {
		go func() {
			client := &tailcat.Client{Server: c.addr, Key: identity, Logf: func(string, ...any) {}}
			candCtx, stopCand := context.WithTimeout(raceCtx, tailcatDialTimeout)
			defer stopCand()
			pingStart := time.Now()
			if _, err := client.Ping(candCtx); err != nil {
				_ = client.Close()
				results <- attemptOutcome{err: err}
				return
			}
			handshakeMs := time.Since(pingStart).Milliseconds()
			if raceCtx.Err() == nil && onHandshake != nil {
				onHandshake(c.regionID, c.regionCode, c.isBackup, handshakeMs)
			}
			dialStart := time.Now()
			conn, err := client.DialTCPPort(candCtx, tailcatInvitePort)
			if err != nil {
				_ = client.Close()
				results <- attemptOutcome{err: err}
				return
			}
			results <- attemptOutcome{res: &tailcatRaceResult{
				client:      client,
				conn:        conn,
				regionID:    c.regionID,
				regionCode:  c.regionCode,
				isBackup:    c.isBackup,
				handshakeMs: handshakeMs,
				tcpDialMs:   time.Since(dialStart).Milliseconds(),
			}}
		}()
	}

	started := 1
	startCandidate(candidates[0])
	received := 0
	var lastErr error
	var timer *time.Timer
	var timerCh <-chan time.Time
	if len(candidates) > 1 {
		timer = time.NewTimer(tailcatAltDialDelay)
		defer timer.Stop()
		timerCh = timer.C
	}
	for {
		select {
		case out := <-results:
			received++
			if out.err == nil && out.res != nil {
				remaining := started - received
				if remaining > 0 {
					go func() {
						for range remaining {
							late := <-results
							if late.res != nil {
								_ = late.res.conn.Close()
								_ = late.res.client.Close()
							}
						}
					}()
				}
				return out.res, nil
			}
			lastErr = out.err
			// Start the backup region immediately if the first candidate failed before the stagger elapsed.
			if started < len(candidates) {
				if timer != nil {
					timer.Stop()
					timerCh = nil
				}
				startCandidate(candidates[started])
				started++
				continue
			}
			if received == started {
				if lastErr == nil {
					lastErr = context.DeadlineExceeded
				}
				return nil, lastErr
			}
		case <-timerCh:
			timerCh = nil
			if started < len(candidates) {
				startCandidate(candidates[started])
				started++
			}
		case <-ctx.Done():
			remaining := started - received
			if remaining > 0 {
				go func() {
					for range remaining {
						late := <-results
						if late.res != nil {
							_ = late.res.conn.Close()
							_ = late.res.client.Close()
						}
					}
				}()
			}
			return nil, ctx.Err()
		}
	}
}

func retryBackoff(consecutiveFailures int) time.Duration {
	switch {
	case consecutiveFailures <= 1:
		return 750 * time.Millisecond
	case consecutiveFailures == 2:
		return 1500 * time.Millisecond
	default:
		return 2000 * time.Millisecond
	}
}

func shouldStopUnreachable(attempts int, unreachableSince time.Time, now time.Time) bool {
	return attempts >= tailcatMinAttempts && !unreachableSince.IsZero() && now.Sub(unreachableSince) >= tailcatUnreachableTimeout
}

func logTailcatPairing(outcome string, stats tailcatPairingStats) {
	log.Printf(
		"tailcat pairing %s region=%d(%s) backup=%t derpMs=%d cached=%t handshakeMs=%d tcpMs=%d totalMs=%d attempts=%d",
		outcome, stats.RegionID, stats.RegionCode, stats.UsedBackup,
		stats.DERPMapMs, stats.DERPCached, stats.HandshakeMs, stats.TCPDialMs, stats.TotalMs, stats.Attempts,
	)
}

func (ps *proxySet) pollTailcatInvite(ctx context.Context, job string, invite tailcatInvitation, identity key.NodePrivate, nonce string, device Device, via string) {
	p := &ps.tailcatPairing
	started := time.Now()
	body, err := json.Marshal(map[string]any{"nonce": nonce, "device": device, "via": via})
	if err != nil {
		p.update(job, "failed", nil)
		return
	}
	stats := tailcatPairingStats{}
	var candidates []tailcatCandidate
	var preferredRegion tailcfg.DERPRegionID
	unreachableSince := started
	consecutiveFailures := 0

	for ctx.Err() == nil {
		if len(candidates) == 0 {
			p.advanceConnecting(job, "fetching_relays", &stats)
			resolved, meta, err := resolveInviteCandidates(ctx, invite, ps.derpCache, nil)
			stats.DERPMapMs = meta.ms
			stats.DERPCached = meta.cached
			if err != nil {
				if errors.Is(err, errInvalidTailcatInvitation) {
					stats.TotalMs = time.Since(started).Milliseconds()
					p.setState(job, "expired", &stats)
					logTailcatPairing("invalid", stats)
					return
				}
				if ctx.Err() != nil {
					break
				}
				stats.Attempts++
				consecutiveFailures++
				stats.TotalMs = time.Since(started).Milliseconds()
				if shouldStopUnreachable(stats.Attempts, unreachableSince, time.Now()) {
					p.setState(job, "unreachable", &stats)
					logTailcatPairing("unreachable", stats)
					return
				}
				p.advanceConnecting(job, "retrying", &stats)
				sleepCtx(ctx, retryBackoff(consecutiveFailures))
				continue
			}
			candidates = resolved
			stats.RegionID = resolved[0].regionID
			stats.RegionCode = resolved[0].regionCode
		}

		stats.Attempts++
		ordered := orderCandidates(candidates, preferredRegion)
		p.advanceConnecting(job, "connecting_relay", &stats)
		winner, err := raceTailcatCandidates(ctx, ordered, identity, func(regionID tailcfg.DERPRegionID, regionCode string, isBackup bool, handshakeMs int64) {
			next := stats
			next.RegionID, next.RegionCode, next.UsedBackup, next.HandshakeMs = regionID, regionCode, isBackup, handshakeMs
			next.TotalMs = time.Since(started).Milliseconds()
			p.advanceConnecting(job, "securing", &next)
		})
		if err != nil {
			if ctx.Err() != nil {
				break
			}
			consecutiveFailures++
			stats.TotalMs = time.Since(started).Milliseconds()
			if shouldStopUnreachable(stats.Attempts, unreachableSince, time.Now()) {
				p.setState(job, "unreachable", &stats)
				logTailcatPairing("unreachable", stats)
				return
			}
			p.advanceConnecting(job, "retrying", &stats)
			sleepCtx(ctx, retryBackoff(consecutiveFailures))
			continue
		}

		preferredRegion = winner.regionID
		stats.RegionID = winner.regionID
		stats.RegionCode = winner.regionCode
		stats.UsedBackup = winner.isBackup
		stats.HandshakeMs = winner.handshakeMs
		stats.TCPDialMs = winner.tcpDialMs
		stats.TotalMs = time.Since(started).Milliseconds()
		p.advanceConnecting(job, "securing", &stats)

		done, reached := ps.runTailcatPoll(ctx, job, invite, identity, body, winner, &stats, started)
		if done {
			return
		}
		if reached {
			unreachableSince = time.Now()
			consecutiveFailures = 0
		} else {
			consecutiveFailures++
		}
		stats.TotalMs = time.Since(started).Milliseconds()
		if shouldStopUnreachable(stats.Attempts, unreachableSince, time.Now()) {
			p.setState(job, "unreachable", &stats)
			logTailcatPairing("unreachable", stats)
			return
		}
		p.advanceConnecting(job, "retrying", &stats)
		// Drop stale relay sockets after repeated transport failures, preserving the
		// identity already admitted by the Android listener.
		sleepCtx(ctx, retryBackoff(consecutiveFailures))
	}
	stats.TotalMs = time.Since(started).Milliseconds()
	p.setState(job, "expired", &stats)
	logTailcatPairing("expired", stats)
}

// runTailcatPoll sends pairing polls over an already-connected Tailcat client and initial TCP connection.
// It reports whether pairing reached a terminal state and whether the host answered any HTTP request.
func (ps *proxySet) runTailcatPoll(
	ctx context.Context,
	job string,
	invite tailcatInvitation,
	identity key.NodePrivate,
	body []byte,
	winner *tailcatRaceResult,
	stats *tailcatPairingStats,
	started time.Time,
) (done bool, reached bool) {
	p := &ps.tailcatPairing
	defer winner.client.Close()

	var connMu sync.Mutex
	initialConn := winner.conn
	defer func() {
		connMu.Lock()
		c := initialConn
		initialConn = nil
		connMu.Unlock()
		if c != nil {
			_ = c.Close()
		}
	}()

	transport := &http.Transport{
		TLSClientConfig: &tls.Config{
			MinVersion: tls.VersionTLS12,
			// The full fingerprint is part of the temporary invitation, independently of the relay and DNS.
			InsecureSkipVerify: true,
			VerifyPeerCertificate: func(raw [][]byte, _ [][]*x509.Certificate) error {
				if len(raw) != 0 {
					cert, err := x509.ParseCertificate(raw[0])
					if err == nil {
						digest := sha256.Sum256(cert.RawSubjectPublicKeyInfo)
						if subtle.ConstantTimeCompare([]byte(invite.pin), []byte(hex.EncodeToString(digest[:]))) == 1 {
							return nil
						}
					}
				}
				return errLANKeyMismatch
			},
		},
		// net/http detaches dial contexts from request cancellation. Bound subsequent
		// TCP dials to this invitation as well.
		DialContext: func(dialCtx context.Context, _, _ string) (net.Conn, error) {
			connMu.Lock()
			c := initialConn
			initialConn = nil
			connMu.Unlock()
			if c != nil {
				return c, nil
			}
			attempt, cancel := context.WithTimeout(ctx, tailcatRedialTimeout)
			defer cancel()
			stop := context.AfterFunc(dialCtx, cancel)
			defer stop()
			return winner.client.DialTCPPort(attempt, tailcatInvitePort)
		},
	}
	defer transport.CloseIdleConnections()
	httpClient := &http.Client{Transport: transport, Timeout: tailcatHTTPTimeout, CheckRedirect: func(*http.Request, []*http.Request) error {
		return http.ErrUseLastResponse
	}}
	failures := 0
	for ctx.Err() == nil {
		req, err := http.NewRequestWithContext(ctx, http.MethodPost, "https://pairing.invalid/api/tailcat/pair", bytes.NewReader(body))
		if err != nil {
			break
		}
		req.Header.Set("Content-Type", "application/json")
		res, err := httpClient.Do(req)
		if errors.Is(err, errLANKeyMismatch) {
			stats.TotalMs = time.Since(started).Milliseconds()
			p.setState(job, "mismatch", stats)
			logTailcatPairing("mismatch", *stats)
			return true, true
		}
		if err != nil {
			failures++
			stats.TotalMs = time.Since(started).Milliseconds()
			p.advanceConnecting(job, "retrying", stats)
			if failures >= 2 || errors.Is(err, context.DeadlineExceeded) {
				return false, reached
			}
		} else {
			var reply tailcatPairingReply
			decodeErr := json.NewDecoder(io.LimitReader(res.Body, 4096)).Decode(&reply)
			res.Body.Close()
			switch {
			case res.StatusCode == http.StatusForbidden:
				stats.TotalMs = time.Since(started).Milliseconds()
				p.setState(job, "expired", stats)
				logTailcatPairing("rejected", *stats)
				return true, true
			case res.StatusCode == http.StatusOK && decodeErr == nil && reply.State == "paired":
				reached = true
				stats.TotalMs = time.Since(started).Milliseconds()
				p.mu.Lock()
				if p.state.ID == job && ctx.Err() == nil {
					phone, err := ps.saveTailcatPairing(invite.pin, identity, reply)
					if err != nil {
						p.state.State = "failed"
					} else {
						p.clearAttempt()
						p.state.State, p.state.Phone = "paired", &phone
					}
					cp := *stats
					p.state.Stats = &cp
				}
				p.mu.Unlock()
				logTailcatPairing("paired", *stats)
				return true, true
			case res.StatusCode == http.StatusOK && decodeErr == nil && reply.State == "waiting":
				reached = true
				failures = 0
				stats.TotalMs = time.Since(started).Milliseconds()
				p.setState(job, "waiting", stats)
			default:
				failures++
				stats.TotalMs = time.Since(started).Milliseconds()
				p.advanceConnecting(job, "retrying", stats)
				if failures >= 2 {
					return false, reached
				}
			}
		}
		sleepCtx(ctx, tailcatPollWaitInterval)
	}
	return false, reached
}

func (ps *proxySet) saveTailcatPairing(pin string, identity key.NodePrivate, reply tailcatPairingReply) (phone, error) {
	address := tailcat.Addr(reply.Connection)
	info, err := tailcat.ParseAddr(address)
	if err != nil || info.ServerPublic.IsZero() || info.ServerDiscoPublic.IsZero() || info.PresharedKey.IsZero() || len(info.Region) == 0 || len(reply.Token) < 32 || len(reply.Token) > 128 {
		return phone{}, errors.New("invalid pairing receipt")
	}
	p := phone{
		Name: "DD-Remote", IP: accountlessID(pin).String(), Route: "accountless", Online: true,
		DisplayName: strings.TrimSpace(reply.PhoneName), Model: strings.TrimSpace(reply.PhoneModel),
	}
	if err := ps.accountless.put(p.IP, accountlessPeer{Phone: p, Addr: address, Key: identity}); err != nil {
		return phone{}, err
	}
	if err := ps.resetPin(p.IP, pin, false); err != nil {
		return phone{}, err
	}
	if err := ps.writeToken(p.IP, pin, reply.Token); err != nil {
		return phone{}, err
	}
	ps.hub.rememberAccountless(p)
	ps.hub.markPresent(p.IP)
	return p, nil
}
