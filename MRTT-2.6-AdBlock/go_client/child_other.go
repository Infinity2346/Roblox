// SPDX-License-Identifier: GPL-3.0-only
//go:build !linux && !android

package main

import "os/exec"

func setChildDeathSignal(*exec.Cmd) {}
