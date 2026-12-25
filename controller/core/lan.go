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
	"net/netip"
	"net/url"
	"slices"
	"strings"
	"sync"
	"time"

	"github.com/tailscale/tailcat"
	"golang.org/x/net/dns/dnsmessage"
	"golang.org/x/net/ipv4"
	"tailscale.com/net/netmon"
	"tailscale.com/net/tsaddr"
	"tailscale.com/types/key"
)

const lanService = "_ddremote._tcp.local."
const lanLease = 15 * time.Second

var mdnsGroup = &net.UDPAddr{IP: net.IPv4(224, 0, 0, 251), Port: 5353}

type lanNetwork struct {
	iface  *net.Interface
	prefix netip.Prefix
}

func lanAddress(addr netip.Addr) bool {
	return addr.Is4() && addr.IsPrivate() && addr.Zone() == ""
}

func virtualAddress(addr netip.Addr) bool {
	return tsaddr.IsTailscaleIPv4(addr) && addr != tsaddr.TailscaleServiceIP()
}

func (h *hub) localRoute(addr netip.Addr) bool {
	if h == nil || !virtualAddress(addr) {
		return lanAddress(addr)
	}
	_, ok := h.virtualLAN.Load(addr)
	return ok
}

// During pairing the chosen channel takes precedence over any previous binding.
func (ps *proxySet) pairDial(channel string) func(context.Context, string, string) (net.Conn, error) {
	if ps.dialFn != nil {
		return ps.dialFn
	}
	if channel == "lan" {
		return dialLan
	}
	if channel == "tailscale" && ps.server != nil {
		return ps.server.Dial
	}
	return ps.dial
}

func lanNetworks() []lanNetwork {
	var networks []lanNetwork
	netmon.ForeachInterfaceAddress(func(iface netmon.Interface, prefix netip.Prefix) {
		flags := iface.Flags
		if len(networks) < 12 && flags&net.FlagUp != 0 && flags&net.FlagMulticast != 0 &&
			flags&(net.FlagLoopback|net.FlagPointToPoint) == 0 && lanAddress(prefix.Addr()) &&
			prefix.Bits() >= 1 && prefix.Bits() <= 30 {
			networks = append(networks, lanNetwork{iface.Interface, prefix})
		}
	})
	return networks
}

func (n lanNetwork) contains(peer netip.Addr) bool {
	if !lanAddress(peer) || peer == n.prefix.Addr() || !n.prefix.Contains(peer) {
		return false
	}
	host := peer.As4()
	mask := net.CIDRMask(n.prefix.Bits(), 32)
	var bits, all byte
	for i := range host {
		bits |= host[i] &^ mask[i]
		all |= ^host[i] &^ mask[i]
	}
	return bits != 0 && all != 0
}

func onLAN(addr netip.Addr) bool {
	return slices.ContainsFunc(lanNetworks(), func(n lanNetwork) bool { return n.contains(addr) })
}

func dialLan(ctx context.Context, _, address string) (net.Conn, error) {
	endpoint, err := netip.ParseAddrPort(address)
	if err != nil || endpoint.Port() != 47820 || (!lanAddress(endpoint.Addr()) && !virtualAddress(endpoint.Addr())) {
		return nil, errors.New("invalid local endpoint")
	}
	for _, n := range lanNetworks() {
		if n.contains(endpoint.Addr()) {
			dialer := net.Dialer{LocalAddr: &net.TCPAddr{IP: n.prefix.Addr().AsSlice()}, Timeout: 3 * time.Second}
			conn, err := dialer.DialContext(ctx, "tcp4", address)
			if err == nil {
				return conn, nil
			}
			if ctx.Err() != nil {
				return nil, ctx.Err()
			}
		}
	}
	// Routed private subnets and virtual LANs (e.g. ZeroTier, EasyTier, WireGuard) are not on the
	// broadcast-domain interface list above; dial via the OS routing table while still requiring a
	// private IPv4 address and the owner-verified TLS public key.
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}
	dialer := net.Dialer{Timeout: 3 * time.Second}
	return dialer.DialContext(ctx, "tcp4", address)
}

// The answer identifies only a candidate endpoint. The sending address is used, never an address
// supplied in a record; all HTTP traffic still requires the owner-verified TLS public key.
func lanAnswer(packet []byte) (string, bool) {
	var msg dnsmessage.Message
	if msg.Unpack(packet) != nil || !msg.Response || msg.RCode != dnsmessage.RCodeSuccess {
		return "", false
	}
	records := append(msg.Answers, msg.Additionals...)
	for _, rr := range records {
		ptr, ok := rr.Body.(*dnsmessage.PTRResource)
		if !ok || !strings.EqualFold(rr.Header.Name.String(), lanService) || rr.Header.TTL == 0 {
			continue
		}
		instance := ptr.PTR.String()
		if !strings.HasSuffix(strings.ToLower(instance), "."+lanService) {
			continue
		}
		for _, details := range records {
			srv, ok := details.Body.(*dnsmessage.SRVResource)
			if ok && details.Header.TTL > 0 && strings.EqualFold(details.Header.Name.String(), instance) && srv.Port == 47820 {
				return strings.ToValidUTF8(instance[:len(instance)-len(lanService)-1], ""), true
			}
		}
	}
	return "", false
}

func browseLan(ctx context.Context, network lanNetwork, report func(phone)) {
	socket, err := net.ListenUDP("udp4", &net.UDPAddr{IP: network.prefix.Addr().AsSlice()})
	if err != nil {
		return
	}
	defer socket.Close()
	stop := context.AfterFunc(ctx, func() { _ = socket.Close() })
	defer stop()
	conn := ipv4.NewPacketConn(socket)
	if conn.SetMulticastInterface(network.iface) != nil || conn.SetMulticastTTL(1) != nil {
		return
	}
	message := dnsmessage.Message{Questions: []dnsmessage.Question{{
		Name: dnsmessage.MustNewName(lanService), Type: dnsmessage.TypePTR, Class: dnsmessage.ClassINET,
	}}}
	query, err := message.Pack()
	if err != nil {
		return
	}
	_ = socket.SetDeadline(time.Now().Add(2 * time.Second))
	if _, err = socket.WriteToUDP(query, mdnsGroup); err != nil {
		return
	}
	var buf [1500]byte
	for i := 0; i < 96; i++ {
		size, source, err := socket.ReadFromUDPAddrPort(buf[:])
		if err != nil {
			return
		}
		if source.Port() != 5353 || !network.contains(source.Addr().Unmap()) {
			continue
		}
		if label, ok := lanAnswer(buf[:size]); ok {
			report(phone{Name: label, IP: source.Addr().Unmap().String(), Online: true, Route: "lan"})
		}
	}
}

func discoverLan(ctx context.Context, h *hub) {
	for ctx.Err() == nil {
		var probes sync.WaitGroup
		seen := make(map[string]phone)
		var mu sync.Mutex
		for _, network := range lanNetworks() {
			probes.Go(func() {
				browseLan(ctx, network, func(p phone) {
					mu.Lock()
					if len(seen) < 32 {
						seen[p.IP] = p
					}
					mu.Unlock()
				})
			})
		}
		probes.Wait()
		if ctx.Err() != nil {
			return
		}
		h.refreshLAN(seen)
		sleepCtx(ctx, 2500*time.Millisecond)
	}
}

type lanInvite struct {
	ip, pin, code string
	channel       string
	manual        bool
	localOnly     bool
}

func parseLANInvite(payload string) (lanInvite, error) {
	return parseDeviceInvite(payload, "lan")
}

func parseDeviceInvite(payload, channel string) (lanInvite, error) {
	if len(payload) > 256 {
		return lanInvite{}, errors.New("invalid local pairing invitation")
	}
	u, err := url.Parse(payload)
	if err != nil || u.Scheme != "ddremote" || u.Host != channel || u.User != nil || u.Path != "" || u.Fragment != "" {
		return lanInvite{}, errors.New("invalid local pairing invitation")
	}
	query, err := url.ParseQuery(u.RawQuery)
	if err != nil || len(query) != 4 || len(query["v"]) != 1 || len(query["ip"]) != 1 ||
		len(query["key"]) != 1 || len(query["code"]) != 1 || query.Get("v") != "1" {
		return lanInvite{}, errors.New("invalid local pairing invitation")
	}
	addr, err := netip.ParseAddr(query.Get("ip"))
	pin, code := query.Get("key"), query.Get("code")
	if err != nil || !pairingEndpoint(addr, channel) || !isValidSha256Hex(pin) || pin != strings.ToLower(pin) || !validPairingCode(code) {
		return lanInvite{}, errors.New("invalid local pairing invitation")
	}
	return lanInvite{ip: addr.String(), pin: pin, code: code, channel: channel}, nil
}

func pairingEndpoint(addr netip.Addr, channel string) bool {
	return (channel == "tailscale" && tsaddr.IsTailscaleIP(addr)) || (channel == "lan" && (lanAddress(addr) || virtualAddress(addr)))
}

func validPairingCode(code string) bool {
	return len(code) == 6 && strings.Trim(code, "0123456789") == ""
}

var errLANKeyMismatch = errors.New("local device verification code differs")

// Pair only after the Wi-Fi peer proves possession of the owner's verified key.
func (ps *proxySet) pairInvite(ctx context.Context, invite lanInvite, device Device) (phone, error) {
	var private key.NodePrivate
	var controllerKey string
	if ps.accountless != nil && !invite.localOnly {
		private = key.NewNode()
		controllerKey = private.Public().String()
	}
	_, target, err := phoneTarget(invite.ip)
	if err != nil {
		return phone{}, err
	}
	target.Path = "/api/pair"
	via := "qr"
	if invite.manual {
		via = "code"
	}
	body, err := json.Marshal(map[string]any{
		"code": invite.code, "via": via, "expectedKey": invite.pin, "device": device,
		"accountlessKey": controllerKey,
	})
	if err != nil {
		return phone{}, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, target.String(), bytes.NewReader(body))
	if err != nil {
		return phone{}, err
	}
	req.Header.Set("Content-Type", "application/json")
	transport := &http.Transport{
		DialContext: ps.pairDial(invite.channel),
		TLSClientConfig: &tls.Config{
			MinVersion:         tls.VersionTLS12,
			InsecureSkipVerify: true, // Verify the owner's pinned key independently of DNS and CA names.
			VerifyPeerCertificate: func(raw [][]byte, _ [][]*x509.Certificate) error {
				if len(raw) != 0 {
					cert, err := x509.ParseCertificate(raw[0])
					if err == nil {
						hash := sha256.Sum256(cert.RawSubjectPublicKeyInfo)
						if subtle.ConstantTimeCompare([]byte(hex.EncodeToString(hash[:])), []byte(invite.pin)) == 1 {
							return nil
						}
					}
				}
				return errLANKeyMismatch
			},
		},
	}
	defer transport.CloseIdleConnections()
	res, err := transport.RoundTrip(req)
	if err != nil {
		return phone{}, err
	}
	defer res.Body.Close()
	defer clear(body)
	if res.StatusCode != http.StatusOK {
		return phone{}, errors.New("local pairing was refused")
	}
	var paired struct{ Token, PhoneName, PhoneModel, AccountlessConnection string }
	if json.NewDecoder(io.LimitReader(res.Body, 2048)).Decode(&paired) != nil ||
		len(paired.Token) < 32 || len(paired.Token) > 128 {
		return phone{}, errors.New("invalid local pairing response")
	}
	p := phone{Name: "DD-Remote", IP: invite.ip, Online: true, Route: "lan",
		DisplayName: strings.TrimSpace(paired.PhoneName), Model: strings.TrimSpace(paired.PhoneModel)}
	if addr, err := netip.ParseAddr(invite.ip); err == nil && tsaddr.IsTailscaleIP(addr) && invite.channel != "lan" {
		p.Route = ""
	}
	// The host includes cross-network access only when its owner enabled it and it was ready at pairing time.
	if controllerKey != "" && paired.AccountlessConnection != "" {
		address := tailcat.Addr(paired.AccountlessConnection)
		info, err := tailcat.ParseAddr(address)
		if err == nil && len(info.Region) > 0 && !info.PresharedKey.IsZero() {
			p.IP, p.Route = accountlessID(invite.pin).String(), "accountless"
			if err := ps.accountless.put(p.IP, accountlessPeer{Phone: p, Addr: address, Key: private}); err != nil {
				return phone{}, err
			}
		}
	}
	if addr, _ := netip.ParseAddr(invite.ip); ps.pinFor(invite.ip) != invite.pin || virtualAddress(addr) && ps.hub.localRoute(addr) != (invite.channel == "lan") {
		if err := ps.bindPin(invite.ip, invite.pin, false, invite.channel); err != nil {
			return phone{}, err
		}
	}
	if err := ps.writeToken(invite.ip, invite.pin, paired.Token); err != nil {
		return phone{}, err
	}
	if p.Route == "accountless" {
		if err := ps.resetPin(p.IP, invite.pin, false); err != nil {
			return phone{}, err
		}
		ps.hub.rememberLAN(phone{Name: p.Name, IP: invite.ip, Online: true, Route: "lan", DisplayName: p.DisplayName, Model: p.Model})
	}
	return p, nil
}

type lanDevice struct {
	phone
	expires time.Time
}

func (h *hub) hasDiscoveredLAN(ip string) bool {
	h.mu.Lock()
	defer h.mu.Unlock()
	entry, ok := h.lan[ip]
	return ok && time.Now().Before(entry.expires)
}

func (h *hub) hasPairingDevice(addr netip.Addr, channel string) bool {
	if channel == "tailscale" {
		return h.hasPhone(addr.String())
	}
	return onLAN(addr) && h.hasDiscoveredLAN(addr.String())
}

func (h *hub) refreshLAN(seen map[string]phone) {
	h.mu.Lock()
	defer h.mu.Unlock()
	now := time.Now()
	changed := h.expireLANLocked(now)
	for ip, p := range seen {
		prev, existed := h.lan[ip]
		if len(h.lan) < 64 || existed {
			if !existed || prev.phone != p {
				changed = true
			}
			h.lan[ip] = lanDevice{phone: p, expires: now.Add(lanLease)}
		}
	}
	if changed {
		h.publishSnapshotLocked()
		h.wakePresence()
	}
}

func (h *hub) rememberLAN(p phone) {
	h.refreshLAN(map[string]phone{p.IP: p})
}

func (h *hub) expireLANLocked(now time.Time) bool {
	changed := false
	for ip, entry := range h.lan {
		if !now.Before(entry.expires) {
			delete(h.lan, ip)
			changed = true
		}
	}
	return changed
}

// Discovery records supply candidate routes. The shell snapshot applies confirmed presence separately.
func (h *hub) phonesLocked() []phone {
	result := slices.Clone(h.phones)
	for _, p := range h.accountless {
		result = append(result, p)
	}
	now := time.Now()
	for _, entry := range h.lan {
		if now.Before(entry.expires) {
			result = append(result, entry.phone)
		}
	}
	slices.SortFunc(result, func(a, b phone) int { return strings.Compare(a.IP, b.IP) })
	return result
}

func (ps *proxySet) adoptKnownLANKey(ip, key string) bool {
	addr, err := netip.ParseAddr(ip)
	if err != nil || !lanAddress(addr) {
		return false
	}
	for _, entry := range ps.allPins() {
		old, err := netip.ParseAddr(entry.IP)
		if err == nil && lanAddress(old) && entry.Pin == key {
			return ps.resetPin(ip, key, false) == nil
		}
	}
	return false
}
