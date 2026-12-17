//go:build !linux || android

package main

import (
	"context"
	"errors"
)

func runCascade(context.Context, string, string, string, string, string, string) error {
	return errors.New("cascade exit clients run on Linux VPS hosts")
}
