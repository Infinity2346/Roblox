package main

import (
	"net/netip"
	"testing"
)

func TestNativeOnlyInstanceUsesOwnRawTUN(t *testing.T) {
	name, addr, cidr, subnet := rawIfaceName, rawServerAddr, rawServerCIDR, rawSubnet
	previousDB := db
	t.Cleanup(func() { rawIfaceName, rawServerAddr, rawServerCIDR, rawSubnet, db = name, addr, cidr, subnet, previousDB })
	if err := configureRawNetwork("mrtt2", "10.66.68.1/24"); err != nil {
		t.Fatal(err)
	}
	if rawIfaceName != "mrtt2" || rawServerCIDR != "10.66.68.1/24" {
		t.Fatalf("raw TUN not configured: %s %s", rawIfaceName, rawServerCIDR)
	}
	db = &Database{Devices: map[string]*ClientDevice{"a": {RawIP: "10.66.68.2"}}}
	if ip := getNextRawIP(); ip != "10.66.68.3" {
		t.Fatalf("next raw IP %q is outside the instance pool", ip)
	}
	if isRawClientIP("10.77.66.5") || !isRawClientIP("10.66.68.200") {
		t.Fatal("raw client check ignores --tun-addr")
	}
	for _, bad := range []string{"10.66.68.0/24", "10.66.68.1/25", "fd00::1/64"} {
		if configureRawNetwork("", bad) == nil {
			t.Fatalf("accepted %s", bad)
		}
	}
	if !rawSubnet.Contains(netip.MustParseAddr("10.66.68.254")) {
		t.Fatal("subnet not updated")
	}
}
