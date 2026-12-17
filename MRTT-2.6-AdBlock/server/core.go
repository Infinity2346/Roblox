package main

const (
	// Пакет несёт только RTP-obfs (12 байт
	// заголовок + 16 байт AEAD tag + до 60 байт padding в video-режиме) и TURN
	// ChannelData/Send Indication framing (4-24 байта). Даже в худшем случае
	// (video-режим, максимальный padding) итоговый размер на проводе — около
	// 1420 байт с MTU=1300, что укладывается в стандартный Ethernet MTU 1500
	// без фрагментации.
	rawMTU = 1300
)

// Raw-IP роутер MRTT: единственный TUN сервера, --iface/--tun-addr задают его
// (панель, issue #4).
var (
	rawIfaceName  = "mrttraw0"
	rawServerAddr = "10.77.66.1"
	rawServerCIDR = rawServerAddr + "/16"
)

var dns = "8.8.8.8"

var (
	noNAT bool
)
