// SPDX-License-Identifier: GPL-3.0-only
//go:build linux || android

package main

import (
	"os/exec"
	"syscall"
)

// setChildDeathSignal stops a helper process together with the client.
func setChildDeathSignal(cmd *exec.Cmd) {
	cmd.SysProcAttr = &syscall.SysProcAttr{Pdeathsig: syscall.SIGKILL}
}
