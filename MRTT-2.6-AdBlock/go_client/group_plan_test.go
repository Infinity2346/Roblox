package main

import (
	"reflect"
	"testing"
)

func TestTenVKCallsGetWorkersEvenWithLowConfiguredCount(t *testing.T) {
	hashes := ParseHashes("one,two,three,four,five,six,seven,eight,nine,ten,extra,one")
	if len(hashes) != 10 || hashes[9] != "ten" {
		t.Fatalf("unexpected hash selection: %v", hashes)
	}
	groups := workerGroupSizes(3, len(hashes), 10)
	if !reflect.DeepEqual(groups, []int{1, 1, 1, 1, 1, 1, 1, 1, 1, 1}) {
		t.Fatalf("expected one worker per call: %v", groups)
	}
}
