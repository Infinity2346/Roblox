package main

// DNS-based AdBlock, ported from MRTT 2.5.1 Rust client (adblock.rs + tun.rs).
// Pure Go: the same code builds into the Android libclient.so (cgo) and the
// Linux server/cascade binaries (CGO_ENABLED=0).

import (
	"encoding/binary"
	"fmt"
	"os"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

type adRules struct {
	exact  map[string]struct{}
	suffix map[string]struct{}
	allow  map[string]struct{}
}

func newAdRules() adRules {
	return adRules{
		exact:  make(map[string]struct{}),
		suffix: make(map[string]struct{}),
		allow:  make(map[string]struct{}),
	}
}

func adSuffixIn(set map[string]struct{}, domain string) bool {
	for {
		if _, ok := set[domain]; ok {
			return true
		}
		i := strings.IndexByte(domain, '.')
		if i < 0 {
			return false
		}
		domain = domain[i+1:]
	}
}

func parseAdRules(text string) adRules {
	rules := newAdRules()
	for _, raw := range strings.Split(text, "\n") {
		line := strings.TrimSpace(strings.TrimSuffix(raw, "\r"))
		if line == "" {
			continue
		}
		switch {
		case strings.HasPrefix(line, "@@"):
			rules.allow[strings.ToLower(line[2:])] = struct{}{}
		case strings.HasPrefix(line, "+."):
			rules.suffix[strings.ToLower(line[2:])] = struct{}{}
		default:
			rules.exact[strings.ToLower(line)] = struct{}{}
		}
	}
	return rules
}

func (r adRules) matches(domain string) bool {
	if len(r.allow) > 0 && adSuffixIn(r.allow, domain) {
		return false
	}
	if _, ok := r.exact[domain]; ok {
		return true
	}
	return adSuffixIn(r.suffix, domain)
}

// AdFilter reloads rules whenever the active list file is atomically replaced.
type AdFilter struct {
	path   string
	perApp bool

	mu       sync.Mutex
	modTime  time.Time
	hasStamp bool
	rules    adRules
}

// adFilter is enabled by MRTT_ADBLOCK (path to the merged rule file).
// MRTT_ADBLOCK_UID turns on per-app decisions via DNS_OWNER commands.
var adFilter *AdFilter

func init() {
	if path := os.Getenv("MRTT_ADBLOCK"); path != "" {
		adFilter = &AdFilter{path: path, perApp: os.Getenv("MRTT_ADBLOCK_UID") != ""}
	}
}

func NewAdFilter(path string, perApp bool) *AdFilter {
	return &AdFilter{path: path, perApp: perApp}
}

func (f *AdFilter) refresh() bool {
	info, err := os.Stat(f.path)
	if err != nil {
		return false
	}
	mod := info.ModTime()
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.hasStamp && f.modTime.Equal(mod) {
		return true
	}
	data, err := os.ReadFile(f.path)
	if err != nil {
		return false
	}
	f.rules = parseAdRules(string(data))
	f.modTime = mod
	f.hasStamp = true
	return true
}

// IsDNS recognizes the IPv4/UDP query packets emitted by apps into the TUN.
func IsDNS(p []byte) bool {
	if len(p) < 45 ||
		p[0] != 0x45 || p[9] != 17 ||
		p[6]&0x3f != 0 || p[7] != 0 ||
		p[22] != 0 || p[23] != 53 ||
		p[30]&0xf8 != 0 ||
		p[32] != 0 || p[33] != 1 {
		return false
	}
	ipLen := int(binary.BigEndian.Uint16(p[2:4]))
	udpLen := int(binary.BigEndian.Uint16(p[24:26]))
	return ipLen == len(p) && udpLen == len(p)-20
}

// BlockedEnd returns the end offset of the DNS question when the name matches.
func (f *AdFilter) BlockedEnd(p []byte) (int, bool) {
	if !f.refresh() || !IsDNS(p) {
		return 0, false
	}
	offset := 40
	var domain strings.Builder
	for {
		if offset >= len(p) {
			return 0, false
		}
		size := int(p[offset])
		offset++
		if size == 0 {
			break
		}
		if size > 63 || offset+size >= 295 || offset+size > len(p) {
			return 0, false
		}
		label := p[offset : offset+size]
		for _, b := range label {
			if b < 0x20 || b > 0x7e || b == '.' {
				return 0, false
			}
		}
		if domain.Len() > 0 {
			domain.WriteByte('.')
		}
		domain.Write(label)
		offset += size
	}
	end := offset + 4
	if end > len(p) || p[offset+2] != 0 || p[offset+3] != 1 {
		return 0, false
	}
	name := strings.ToLower(domain.String())
	f.mu.Lock()
	blocked := f.rules.matches(name)
	f.mu.Unlock()
	if !blocked {
		return 0, false
	}
	return end, true
}

// Reply turns a matched query into a NXDOMAIN response in place.
func (f *AdFilter) Reply(p []byte) (int, bool) {
	end, ok := f.BlockedEnd(p)
	if !ok {
		return 0, false
	}
	p[30] = 0x80 | (p[30] & 1)
	p[31] = 0x83
	for i := 34; i < 40; i++ {
		p[i] = 0
	}
	for i := 0; i < 8; i++ {
		p[12+i], p[20+i] = p[20+i], p[12+i]
	}
	for i := 0; i < 4; i++ {
		p[20+i], p[24+i] = p[24+i], p[20+i]
	}
	binary.BigEndian.PutUint16(p[24:26], uint16(end-20))
	for i := 26; i < 28; i++ {
		p[i] = 0
	}
	binary.BigEndian.PutUint16(p[2:4], uint16(end))
	for i := 10; i < 12; i++ {
		p[i] = 0
	}
	sum := ipChecksum(p[:20])
	binary.BigEndian.PutUint16(p[10:12], sum)
	return end, true
}

func ipChecksum(header []byte) uint16 {
	var sum uint32
	for i := 0; i+1 < len(header); i += 2 {
		sum += uint32(binary.BigEndian.Uint16(header[i : i+2]))
	}
	for sum > 0xffff {
		sum = (sum & 0xffff) + (sum >> 16)
	}
	return ^uint16(sum)
}

// Per-app decisions: Kotlin resolves the owning UID and answers on stdin.
var (
	ownerNextID  uint64 = 1
	ownerMu      sync.Mutex
	ownerPending = make(map[uint64]chan bool)
)

func adblockAnswerOwner(line string) {
	parts := strings.Split(strings.TrimSpace(line), "|")
	if len(parts) < 2 {
		return
	}
	id, err := strconv.ParseUint(strings.TrimSpace(parts[0]), 10, 64)
	if err != nil {
		return
	}
	ownerMu.Lock()
	ch := ownerPending[id]
	delete(ownerPending, id)
	ownerMu.Unlock()
	if ch != nil {
		select {
		case ch <- strings.TrimSpace(parts[1]) == "1":
		default:
		}
	}
}

func (f *AdFilter) ownerWantsFilter(p []byte) bool {
	id := atomic.AddUint64(&ownerNextID, 1)
	ch := make(chan bool, 1)
	ownerMu.Lock()
	ownerPending[id] = ch
	ownerMu.Unlock()
	fmt.Printf("DNS_OWNER|%d|%d.%d.%d.%d|%d|%d.%d.%d.%d|%d\n",
		id, p[12], p[13], p[14], p[15],
		binary.BigEndian.Uint16(p[20:22]),
		p[16], p[17], p[18], p[19],
		binary.BigEndian.Uint16(p[22:24]))
	select {
	case wants := <-ch:
		return wants
	case <-time.After(150 * time.Millisecond):
		return true
	}
}
