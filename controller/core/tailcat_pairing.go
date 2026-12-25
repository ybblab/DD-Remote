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
	"io"
	"net"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"time"

	"github.com/tailscale/tailcat"
	"tailscale.com/types/key"
)

const tailcatInvitePort = 47821

type tailcatInvitation struct {
	address tailcat.Addr
	pin     string
	id      string
}

func parseTailcatInvitation(payload string) (tailcatInvitation, error) {
	var invalid = errors.New("invalid Tailcat invitation")
	if len(payload) > 2400 {
		return tailcatInvitation{}, invalid
	}
	u, err := url.Parse(strings.TrimSpace(payload))
	if err != nil || u.Scheme != "ddremote" || u.Host != "tailcat" || u.User != nil || u.Path != "" || u.Fragment != "" {
		return tailcatInvitation{}, invalid
	}
	q, err := url.ParseQuery(u.RawQuery)
	if err != nil || len(q) != 4 || len(q["v"]) != 1 || len(q["addr"]) != 1 || len(q["pin"]) != 1 || len(q["id"]) != 1 || q.Get("v") != "1" {
		return tailcatInvitation{}, invalid
	}
	pin, id := q.Get("pin"), q.Get("id")
	idBytes, err := hex.DecodeString(id)
	if !isValidSha256Hex(pin) || pin != strings.ToLower(pin) ||
		err != nil || len(idBytes) != 16 || id != strings.ToLower(id) {
		return tailcatInvitation{}, invalid
	}
	address := tailcat.Addr(q.Get("addr"))
	info, err := tailcat.ParseAddr(address)
	if err != nil || info.ServerPublic.IsZero() || info.ServerDiscoPublic.IsZero() || info.PresharedKey.IsZero() ||
		info.RegionID <= 0 || len(info.Region) != 0 {
		return tailcatInvitation{}, invalid
	}
	return tailcatInvitation{address: address, pin: pin, id: id}, nil
}

func tailcatVerification(invite tailcatInvitation, peer, nonce string) string {
	digest := sha256.Sum256([]byte("ddremote-tailcat-pair-v1\n" + invite.id + "\n" + invite.pin + "\n" + peer + "\n" + nonce))
	code := strings.ToUpper(hex.EncodeToString(digest[:6]))
	return code[:4] + "-" + code[4:8] + "-" + code[8:]
}

type tailcatPairingState struct {
	ID           string `json:"id"`
	State        string `json:"state"`
	Verification string `json:"verification,omitempty"`
	Phone        *phone `json:"phone,omitempty"`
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
		return p.state
	}
	return tailcatPairingState{State: "expired"}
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
	state := tailcatPairingState{ID: randomHex(16), State: "connecting", Verification: tailcatVerification(invite, identity.Public().String(), nonce)}
	ctx, cancel := context.WithDeadline(context.Background(), a.deadline)
	p.cancel, p.state = cancel, state
	go func() {
		defer cancel()
		ps.pollTailcatInvite(ctx, state.ID, invite, identity, nonce, device, via)
	}()
	return state
}

type tailcatPairingReply struct {
	State, Token, Connection, PhoneName, PhoneModel string
}

func (ps *proxySet) pollTailcatInvite(ctx context.Context, job string, invite tailcatInvitation, identity key.NodePrivate, nonce string, device Device, via string) {
	p := &ps.tailcatPairing
	body, err := json.Marshal(map[string]any{"nonce": nonce, "device": device, "via": via})
	if err != nil {
		p.update(job, "failed", nil)
		return
	}
	for ctx.Err() == nil {
		if ps.runTailcatPoll(ctx, job, invite, identity, body) {
			return
		}
		// Drop stale relay sockets after repeated transport failures, preserving the
		// identity already admitted by the Android listener.
		sleepCtx(ctx, 1500*time.Millisecond)
	}
	p.update(job, "expired", nil)
}

// Returns false when the transport needs a fresh handshake.
func (ps *proxySet) runTailcatPoll(ctx context.Context, job string, invite tailcatInvitation, identity key.NodePrivate, body []byte) bool {
	p := &ps.tailcatPairing
	client := &tailcat.Client{Server: invite.address, Key: identity, Logf: func(string, ...any) {}}
	defer client.Close()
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
		// net/http detaches dial contexts from request cancellation. Bound the
		// map fetch, relay handshake and TCP dial to this invitation as well.
		DialContext: func(dialCtx context.Context, _, _ string) (net.Conn, error) {
			attempt, cancel := context.WithTimeout(ctx, 16*time.Second)
			defer cancel()
			stop := context.AfterFunc(dialCtx, cancel)
			defer stop()
			return client.DialTCPPort(attempt, tailcatInvitePort)
		},
	}
	defer transport.CloseIdleConnections()
	httpClient := &http.Client{Transport: transport, Timeout: 20 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error {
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
			p.update(job, "mismatch", nil)
			return true
		}
		if err != nil {
			failures++
			p.mu.Lock()
			if p.state.ID == job && p.state.State == "connecting" {
				p.state.State = "retrying"
			}
			p.mu.Unlock()
			if failures >= 2 || errors.Is(err, context.DeadlineExceeded) {
				return false
			}
		} else {
			var reply tailcatPairingReply
			decodeErr := json.NewDecoder(io.LimitReader(res.Body, 4096)).Decode(&reply)
			res.Body.Close()
			switch {
			case res.StatusCode == http.StatusForbidden:
				failures = 0
				p.update(job, "expired", nil)
				return true
			case res.StatusCode == http.StatusOK && decodeErr == nil && reply.State == "paired":
				failures = 0
				p.mu.Lock()
				if p.state.ID == job && ctx.Err() == nil {
					phone, err := ps.saveTailcatPairing(invite.pin, identity, reply)
					if err != nil {
						p.state.State = "failed"
					} else {
						p.clearAttempt()
						p.state.State, p.state.Phone = "paired", &phone
					}
				}
				p.mu.Unlock()
				return true
			case res.StatusCode == http.StatusOK && decodeErr == nil && reply.State == "waiting":
				failures = 0
				p.update(job, "waiting", nil)
			default:
				failures++
				p.mu.Lock()
				if p.state.ID == job && p.state.State == "connecting" {
					p.state.State = "retrying"
				}
				p.mu.Unlock()
				if failures >= 2 {
					return false
				}
			}
		}
		sleepCtx(ctx, 1500*time.Millisecond)
	}
	return false
}

func (p *tailcatPairing) update(id, status string, phone *phone) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.state.ID == id {
		p.state.State, p.state.Phone = status, phone
	}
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
